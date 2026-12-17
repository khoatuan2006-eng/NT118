package com.example.notecraft.ai

import android.content.Context
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/**
 * Kiểm tra Android cho kết quả GIỐNG Python. Chép thư mục parity/ (tạo bởi ô Colab) vào assets/parity/.
 * Gọi ParityTest.run(context, recognizer) trên luồng nền rồi in ra Logcat hoặc TextView.
 * Đạt yêu cầu khi: (1) các mẫu khớp với dự đoán Python, (2) sai khác tiền xử lý rất nhỏ.
 * Ảnh mẫu nằm ở src/debug/assets/parity/ nên chỉ có trong bản debug; menu gọi tới cũng chỉ hiện ở bản debug.
 * Chạy lại mỗi khi huấn luyện lại mô hình hoặc đổi bước tiền xử lý.
 */
object ParityTest {

    private fun loadGray(context: Context, path: String): Mat {
        val bmp = context.assets.open(path).use { BitmapFactory.decodeStream(it) }
        val rgba = Mat(); Utils.bitmapToMat(bmp, rgba)
        val gray = Mat(); Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY); rgba.release()
        return gray
    }

    fun run(context: Context, rec: FormulaRecognizer): String {
        val sb = StringBuilder().appendLine(rec.describe())
        val items = JSONArray(context.assets.open("parity/parity.json").bufferedReader().readText())

        // 1) Model + giải mã: đưa thẳng ảnh đã chuẩn hóa vào, so với dự đoán TFLite của Python
        var same = 0
        for (i in 0 until items.length()) {
            val o = items.getJSONObject(i)
            val img = loadGray(context, "parity/" + o.getString("file"))
            val r = rec.recognizeNormalized(img); img.release()
            val py = o.getString("python")
            val ok = r.rawLatex == py; if (ok) same++
            sb.appendLine("${if (ok) "✓" else "✗"} ${o.getString("file")} (${r.millis} ms)")
            sb.appendLine("   android: ${r.rawLatex}")
            if (!ok) sb.appendLine("   python : $py")
        }
        sb.appendLine("Khớp với Python: $same/${items.length()}")

        // 2) Tiền xử lý: chuẩn hóa cùng một ảnh "chụp" giả, so pixel với kết quả Python
        val raw = loadGray(context, "parity/photo_raw.png")
        val mine = FormulaPreprocessor.normalize(raw).image; raw.release()
        val ref = loadGray(context, "parity/photo_norm_python.png")
        val diff = Mat(); Core.absdiff(mine, ref, diff)
        val mean = Core.mean(diff).`val`[0]
        val big = Mat(); Imgproc.threshold(diff, big, 64.0, 255.0, Imgproc.THRESH_BINARY)
        val nBig = Core.countNonZero(big)
        sb.appendLine("Tiền xử lý: sai khác trung bình %.2f/255, số pixel lệch > 64: %d / %d".format(mean, nBig, mine.total()))
        sb.appendLine(if (mean < 2.0 && nBig < 200) "→ Tiền xử lý khớp ✓" else "→ Tiền xử lý LỆCH, kiểm tra lại FormulaPreprocessor ✗")
        listOf(mine, ref, diff, big).forEach { it.release() }
        return sb.toString()
    }
}
