package com.example.notecraft.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.os.SystemClock
import org.json.JSONArray
import org.opencv.android.OpenCVLoader
import org.opencv.core.Mat
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.exp

/**
 * Nhận dạng công thức: ảnh chuẩn 96x512 → encoder (1 lần) → decoder lặp từng token (giải mã greedy),
 * giống greedy_decode() trong notebook 02_train_hmer.
 *
 * Cần trong app/src/main/assets/: encoder.tflite, decoder.tflite, vocab.json (tạo bởi ô 13 của notebook).
 * KHÔNG gọi trên main thread.
 */
class FormulaRecognizer(context: Context, numThreads: Int = 4) : Closeable {

    companion object {
        const val PAD = 0; const val SOS = 1; const val EOS = 2; const val UNK = 3

        private fun loadModel(context: Context, name: String): MappedByteBuffer =
            context.assets.openFd(name).use { fd ->
                FileInputStream(fd.fileDescriptor).channel.use { ch ->
                    ch.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                }
            }
    }

    data class Result(
        val latex: String,              // đã hậu xử lý (sin → \sin), dùng để hiển thị và chèn
        val rawLatex: String,           // đúng như model sinh ra (dùng khi đo CER)
        val tokens: List<String>,       // từng token model sinh ra
        val confidences: List<Float>,   // xác suất (softmax) của từng token, 0..1
        val millis: Long,
        val warning: String? = null,
    ) {
        /** Các token có xác suất thấp hơn ngưỡng: chỗ người dùng nên kiểm tra lại. */
        fun uncertain(threshold: Float = LOW_CONFIDENCE): List<String> =
            tokens.filterIndexed { i, _ -> confidences[i] < threshold }

        companion object { const val LOW_CONFIDENCE = 0.6f }
    }

    private val encoder: Interpreter
    private val decoder: Interpreter
    private val vocab: List<String>
    private val tDec: Int
    private val vocabSize: Int
    private val tokIdx: Int
    private val memIdx: Int
    private val memBuf: ByteBuffer
    private val tokBuf: ByteBuffer
    private val logitsBuf: ByteBuffer

    init {
        val opts = { Interpreter.Options().setNumThreads(numThreads) }
        encoder = Interpreter(loadModel(context, "encoder.tflite"), opts())
        decoder = Interpreter(loadModel(context, "decoder.tflite"), opts())

        // Ép batch = 1 phòng khi model được xuất với batch động (None)
        encoder.resizeInput(0, intArrayOf(1, FormulaPreprocessor.IMG_H, FormulaPreprocessor.IMG_W, 1))
        encoder.allocateTensors()
        val memShape = encoder.getOutputTensor(0).shape()          // [1, 192, 256]

        // Input nào là tokens (int32), input nào là memory (float32)
        tokIdx = if (decoder.getInputTensor(0).dataType() == DataType.INT32) 0 else 1
        memIdx = 1 - tokIdx
        tDec = decoder.getInputTensor(tokIdx).shape().last()      // 101
        decoder.resizeInput(memIdx, memShape)
        decoder.resizeInput(tokIdx, intArrayOf(1, tDec))
        decoder.allocateTensors()
        vocabSize = decoder.getOutputTensor(0).shape().last()     // 258

        vocab = context.assets.open("vocab.json").bufferedReader(Charsets.UTF_8).use { r ->
            val arr = JSONArray(r.readText()); List(arr.length()) { arr.getString(it) }
        }
        check(vocab.size == vocabSize) { "vocab.json có ${vocab.size} token nhưng model có $vocabSize đầu ra" }

        memBuf = ByteBuffer.allocateDirect(4 * memShape.fold(1) { a, b -> a * b }).order(ByteOrder.nativeOrder())
        tokBuf = ByteBuffer.allocateDirect(4 * tDec).order(ByteOrder.nativeOrder())
        logitsBuf = ByteBuffer.allocateDirect(4 * tDec * vocabSize).order(ByteOrder.nativeOrder())
    }

    fun describe(): String =
        "encoder in ${encoder.getInputTensor(0).shape().contentToString()} → out ${encoder.getOutputTensor(0).shape().contentToString()} | " +
        "decoder mem ${decoder.getInputTensor(memIdx).shape().contentToString()} tok ${decoder.getInputTensor(tokIdx).shape().contentToString()} " +
        "→ ${decoder.getOutputTensor(0).shape().contentToString()} | vocab ${vocab.size}"

    fun recognizeStrokes(strokes: List<List<PointF>>): Pair<Result, Bitmap?> {
        if (strokes.none { it.isNotEmpty() }) return Result("", "", emptyList(), emptyList(), 0, "Chưa có nét vẽ nào") to null
        val raw = FormulaPreprocessor.renderInk(strokes)
        val norm = FormulaPreprocessor.normalize(raw); raw.release()
        return recognizeWithPreview(norm)
    }

    fun recognizeBitmap(bitmap: Bitmap): Pair<Result, Bitmap?> = recognizeWithPreview(FormulaPreprocessor.normalize(bitmap))

    /** Trả về kết quả và ảnh 96x512 mà model thực sự nhận (để hiển thị/gỡ lỗi). */
    private fun recognizeWithPreview(norm: FormulaPreprocessor.Normalized): Pair<Result, Bitmap?> {
        if (norm.isEmpty) {
            norm.image.release()
            return Result("", "", emptyList(), emptyList(), 0, "Không tìm thấy nét chữ trong ảnh") to null
        }
        val preview = FormulaPreprocessor.toBitmap(norm.image)
        val res = recognizeNormalized(norm.image)
        norm.image.release()
        val warn = if (norm.isTooLong)
            "Công thức rất dài (rộng gấp ${"%.0f".format(norm.aspectRatio)} lần chiều cao), kết quả có thể kém. Hãy nhận dạng từng phần."
        else null
        return res.copy(warning = warn) to preview
    }

    /** Nhận ảnh ĐÃ chuẩn hóa 96x512 (CV_8UC1). */
    @Synchronized
    fun recognizeNormalized(image: Mat): Result {
        val t0 = SystemClock.elapsedRealtime()
        val input = FormulaPreprocessor.toInputBuffer(image)
        memBuf.rewind()
        encoder.run(input, memBuf)

        val toks = IntArray(tDec)
        toks[0] = SOS
        val ids = ArrayList<Int>(); val probs = ArrayList<Float>()
        val inputs = arrayOfNulls<Any>(2)
        for (t in 0 until tDec - 1) {
            tokBuf.rewind(); for (v in toks) tokBuf.putInt(v); tokBuf.rewind()
            memBuf.rewind(); logitsBuf.rewind()
            inputs[memIdx] = memBuf; inputs[tokIdx] = tokBuf
            decoder.runForMultipleInputsOutputs(inputs, mapOf(0 to logitsBuf))

            // argmax + xác suất softmax của token được chọn: p = 1 / Σ exp(l_j - l_max)
            val base = t * vocabSize
            var best = 0; var bestVal = Float.NEGATIVE_INFINITY
            for (j in 0 until vocabSize) {
                val v = logitsBuf.getFloat((base + j) * 4)
                if (v > bestVal) { bestVal = v; best = j }
            }
            if (best == EOS || best == PAD) break
            var sum = 0.0
            for (j in 0 until vocabSize) sum += exp((logitsBuf.getFloat((base + j) * 4) - bestVal).toDouble())
            toks[t + 1] = best
            ids.add(best); probs.add((1.0 / sum).toFloat())
        }

        val tokens = ids.map { vocab[it] }
        val raw = tokens.joinToString("")
        return Result(LatexPostProcess.apply(raw), raw, tokens, probs, SystemClock.elapsedRealtime() - t0)
    }

    override fun close() { encoder.close(); decoder.close() }
}

/** Nạp model một lần cho cả app (nạp mất thời gian, giữ đến khi app tắt). */
object FormulaEngine {
    @Volatile private var instance: FormulaRecognizer? = null

    fun get(context: Context): FormulaRecognizer =
        instance ?: synchronized(this) {
            instance ?: run {
                check(OpenCVLoader.initLocal()) { "Không nạp được OpenCV" }
                FormulaRecognizer(context.applicationContext).also { instance = it }
            }
        }
}

/**
 * Hậu xử lý để hiển thị đẹp. MathWriting chuẩn hóa nhãn nên model viết "sin" thay vì "\sin".
 */
object LatexPostProcess {
    private val FUNCS = listOf("arcsin", "arccos", "arctan", "sinh", "cosh", "tanh",
        "sin", "cos", "tan", "cot", "sec", "csc", "log", "ln", "lim", "exp", "max", "min", "det")
    private val RE = Regex("(?<![\\\\A-Za-z])(${FUNCS.joinToString("|")})(?![A-Za-z])")

    fun apply(latex: String): String = RE.replace(latex) { "\\" + it.groupValues[1] + " " }.trimEnd()

    /** Gỡ ``` / $$ mà Gemini đôi khi thêm vào câu trả lời, lấy dòng LaTeX đầu tiên. */
    fun cleanGeminiLatex(reply: String): String {
        var s = reply.trim()
        Regex("```(?:latex|tex)?\\s*([\\s\\S]*?)```").find(s)?.let { s = it.groupValues[1].trim() }
        s = s.removePrefix("$$").removeSuffix("$$").removePrefix("$").removeSuffix("$").trim()
        return s.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: ""
    }
}
