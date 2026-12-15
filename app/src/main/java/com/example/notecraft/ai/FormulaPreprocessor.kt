package com.example.notecraft.ai

import android.graphics.Bitmap
import android.graphics.PointF
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Bản Kotlin của normalize_formula_image() và render_ink() trong notebook 01.
 * MỌI hằng số và bước xử lý phải giống hệt Python, nếu không model sẽ nhận ảnh "lạ" và đoán sai
 * mà không báo lỗi gì. Muốn đổi gì ở đây thì phải đổi cả trong Python rồi train lại.
 */
object FormulaPreprocessor {
    const val IMG_H = 96
    const val IMG_W = 512
    const val MARGIN = 4
    const val RENDER_SCALE = 4
    const val EVAL_THICKNESS = 1.8          // độ dày nét dùng cho valid/test (và cho chế độ vẽ tay)
    const val LONG_FORMULA_RATIO = 10.0     // rộng/cao > 10 → công thức quá dài, nên cắt từng phần

    /** Làm tròn giống _round() của Python: floor(x + 0.5). */
    private fun r(x: Double): Int = floor(x + 0.5).toInt()

    data class Normalized(
        val image: Mat,           // CV_8UC1, IMG_H x IMG_W, nền trắng 255, nét đen
        val aspectRatio: Double,  // rộng/cao của vùng công thức trước khi thu nhỏ (0 nếu ảnh trống)
        val isEmpty: Boolean
    ) {
        val isTooLong: Boolean get() = aspectRatio > LONG_FORMULA_RATIO
    }

    /** Ảnh chụp (Bitmap ARGB) → ảnh chuẩn 96x512. Dùng cho chế độ camera. */
    fun normalize(bitmap: Bitmap): Normalized {
        val rgba = Mat()
        Utils.bitmapToMat(bitmap.copy(Bitmap.Config.ARGB_8888, false), rgba)
        val gray = Mat()
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
        rgba.release()
        return normalize(gray)
    }

    /** Ảnh xám CV_8UC1 (hoặc 3/4 kênh) → ảnh chuẩn 96x512. */
    fun normalize(input: Mat): Normalized {
        var gray = Mat()
        when (input.channels()) {
            1 -> input.copyTo(gray)
            3 -> Imgproc.cvtColor(input, gray, Imgproc.COLOR_BGR2GRAY)
            4 -> Imgproc.cvtColor(input, gray, Imgproc.COLOR_RGBA2GRAY)
            else -> error("Số kênh ảnh không hỗ trợ: ${input.channels()}")
        }
        var h = gray.rows(); var w = gray.cols()
        if (max(h, w) > 1600) {
            val f = 1600.0 / max(h, w)
            val small = Mat()
            Imgproc.resize(gray, small, Size(r(w * f).toDouble(), r(h * f).toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            gray.release(); gray = small
            h = gray.rows(); w = gray.cols()
        }

        // 1) làm phẳng nền (khử bóng, khử nền giấy không đều)
        val k = max(15, (min(h, w) / 8) or 1)
        val bg = Mat()
        Imgproc.dilate(gray, bg, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(k.toDouble(), k.toDouble())))
        val flat = Mat()
        Core.divide(gray, bg, flat, 255.0)
        Imgproc.GaussianBlur(flat, flat, Size(3.0, 3.0), 0.0)

        // 2) nhị phân hóa Otsu
        val bw = Mat()
        Imgproc.threshold(flat, bw, 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
        gray.release(); bg.release(); flat.release()

        // 3) xóa đốm nhiễu: thành phần liên thông có diện tích < max(4, 0.01% ảnh)
        val inv = Mat(); Core.bitwise_not(bw, inv)
        val labels = Mat(); val stats = Mat(); val cents = Mat()
        val n = Imgproc.connectedComponentsWithStats(inv, labels, stats, cents, 8, CvType.CV_32S)
        val minArea = max(4, (0.0001 * h * w).toInt())
        val small = BooleanArray(n)
        for (i in 1 until n) small[i] = stats.get(i, Imgproc.CC_STAT_AREA)[0] < minArea
        val px = ByteArray(h * w); bw.get(0, 0, px)
        if (small.any { it }) {
            val lab = IntArray(h * w); labels.get(0, 0, lab)
            for (i in px.indices) if (small[lab[i]]) px[i] = 255.toByte()
            bw.put(0, 0, px)
        }
        inv.release(); labels.release(); stats.release(); cents.release()

        // 4) cắt sát vùng có nét (pixel < 128)
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if ((px[row + x].toInt() and 0xFF) < 128) {
                    if (x < x0) x0 = x; if (x > x1) x1 = x
                    if (y < y0) y0 = y; if (y > y1) y1 = y
                }
            }
        }
        val out = Mat(IMG_H, IMG_W, CvType.CV_8UC1, Scalar(255.0))
        if (x1 < 0) { bw.release(); return Normalized(out, 0.0, true) }

        val crop = bw.submat(y0, y1 + 1, x0, x1 + 1)
        val ch = crop.rows(); val cw = crop.cols()

        // 5) thu/phóng giữ tỉ lệ, đặt giữa nền trắng 96x512 với lề MARGIN
        val s = min((IMG_H - 2 * MARGIN).toDouble() / ch, (IMG_W - 2 * MARGIN).toDouble() / cw)
        val nw = max(1, r(cw * s)); val nh = max(1, r(ch * s))
        val interp = if (s < 1) Imgproc.INTER_AREA else Imgproc.INTER_LINEAR
        val resized = Mat()
        Imgproc.resize(crop, resized, Size(nw.toDouble(), nh.toDouble()), 0.0, 0.0, interp)
        val oy = (IMG_H - nh) / 2; val ox = (IMG_W - nw) / 2
        resized.copyTo(out.submat(oy, oy + nh, ox, ox + nw))
        crop.release(); resized.release(); bw.release()
        return Normalized(out, cw.toDouble() / ch, false)
    }

    /**
     * Nét vẽ tay → ảnh xám, giống render_ink() lúc tạo dữ liệu. Sau đó vẫn phải gọi normalize().
     * Tọa độ là pixel màn hình; chỉ tỉ lệ giữa các điểm là quan trọng nên màn hình nào cũng được.
     */
    fun renderInk(strokes: List<List<PointF>>, thicknessPx: Double = EVAL_THICKNESS): Mat {
        val pts = strokes.filter { it.isNotEmpty() }
        require(pts.isNotEmpty()) { "Chưa có nét vẽ nào" }
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (st in pts) for (p in st) {
            minX = min(minX, p.x); minY = min(minY, p.y); maxX = max(maxX, p.x); maxY = max(maxY, p.y)
        }
        val w = max((maxX - minX).toDouble(), 1e-3)
        val h = max((maxY - minY).toDouble(), 1e-3)
        val s = min((IMG_H - 2 * MARGIN) / h, (IMG_W - 2 * MARGIN) / w) * RENDER_SCALE
        val t = max(1, r(thicknessPx * RENDER_SCALE))
        val pad = t + 2
        val cw = ceil(w * s).toInt() + 2 * pad
        val ch = ceil(h * s).toInt() + 2 * pad
        val img = Mat(ch, cw, CvType.CV_8UC1, Scalar(255.0))
        for (st in pts) {
            val p = st.map { Point(r((it.x - minX) * s + pad).toDouble(), r((it.y - minY) * s + pad).toDouble()) }
            if (p.size == 1 || p.all { it.x == p[0].x && it.y == p[0].y }) {
                Imgproc.circle(img, p[0], max(1, t / 2), Scalar(0.0), -1, Imgproc.LINE_AA)
            } else {
                Imgproc.polylines(img, listOf(MatOfPoint(*p.toTypedArray())), false, Scalar(0.0), t, Imgproc.LINE_AA)
            }
        }
        return img
    }

    /** Ảnh chuẩn (uint8) → tensor float32 [1, 96, 512, 1], giá trị pixel/255 (nền = 1, nét ≈ 0), giống lúc train. */
    fun toInputBuffer(norm: Mat): ByteBuffer {
        require(norm.rows() == IMG_H && norm.cols() == IMG_W && norm.type() == CvType.CV_8UC1)
        val px = ByteArray(IMG_H * IMG_W); norm.get(0, 0, px)
        val buf = ByteBuffer.allocateDirect(4 * IMG_H * IMG_W).order(ByteOrder.nativeOrder())
        for (b in px) buf.putFloat((b.toInt() and 0xFF) / 255f)
        buf.rewind()
        return buf
    }

    /** Để hiển thị ảnh đã chuẩn hóa (debug: xem model đang "nhìn" thấy gì). */
    fun toBitmap(norm: Mat): Bitmap {
        val bmp = Bitmap.createBitmap(norm.cols(), norm.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(norm, bmp)
        return bmp
    }
}
