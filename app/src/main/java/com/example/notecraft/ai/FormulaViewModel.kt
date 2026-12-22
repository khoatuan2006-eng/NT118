package com.example.notecraft.ai

import android.app.Application
import android.graphics.Bitmap
import android.graphics.PointF
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.notecraft.NoteCraftApp
import com.example.notecraft.data.remote.CheckImage
import com.example.notecraft.data.remote.CheckRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

sealed interface EngineStatus {
    data object Loading : EngineStatus
    data object Ready : EngineStatus
    data class Failed(val message: String) : EngineStatus
}

data class FormulaUiState(
    val engine: EngineStatus = EngineStatus.Loading,
    val recognizing: Boolean = false,
    val result: FormulaRecognizer.Result? = null,   // kết quả lần nhận dạng gần nhất
    val modelView: Bitmap? = null,                   // ảnh 96x512 model thực sự nhận
    val latex: String = "",                          // chuỗi người dùng đang sửa, sẽ chèn vào ghi chú
    val checking: Boolean = false,
    val suggestion: String? = null,                  // bản Gemini đọc lại từ chữ viết (khác ô LaTeX)
    val check: FormulaCheck? = null,                 // kết quả kiểm tra ý nghĩa của lần gọi gần nhất
    val explaining: Boolean = false,
    val explanation: String? = null,
    val message: String? = null,                     // lỗi/thông báo ngắn hiện ở Snackbar
)

/**
 * Điều phối màn hình công thức: nạp model LiteRT, nhận dạng trên luồng nền,
 * và gọi Gemini (qua máy chủ của nhóm) để kiểm tra hoặc giải thích.
 */
class FormulaViewModel(app: Application) : AndroidViewModel(app) {

    private val ai = (app as NoteCraftApp).container.ai
    private val _state = MutableStateFlow(FormulaUiState())
    val state: StateFlow<FormulaUiState> = _state

    private var recognizeJob: Job? = null
    private var autoJob: Job? = null
    private var aiJob: Job? = null

    init {
        viewModelScope.launch {
            val status = withContext(Dispatchers.Default) {
                try { FormulaEngine.get(app); EngineStatus.Ready }
                catch (e: java.io.FileNotFoundException) {
                    EngineStatus.Failed("Thiếu file mô hình trong assets (encoder.tflite, decoder.tflite, vocab.json). Vẫn có thể gõ LaTeX.")
                } catch (e: Throwable) {
                    EngineStatus.Failed("Không nạp được mô hình: ${e.message}. Vẫn có thể gõ LaTeX.")
                }
            }
            _state.update { it.copy(engine = status) }
        }
    }

    private val recognizer get() = FormulaEngine.get(getApplication())

    /** Nhận dạng tự động sau khi người dùng ngừng viết một lúc. */
    fun scheduleAuto(points: () -> List<List<PointF>>) {
        autoJob?.cancel()
        autoJob = viewModelScope.launch {
            delay(900)
            recognizeStrokes(points())
        }
    }

    fun cancelAuto() { autoJob?.cancel() }

    fun recognizeStrokes(strokes: List<List<PointF>>) = launchRecognition { recognizer.recognizeStrokes(strokes) }

    fun recognizeBitmap(bitmap: Bitmap) = launchRecognition { recognizer.recognizeBitmap(bitmap) }

    private fun launchRecognition(block: () -> Pair<FormulaRecognizer.Result, Bitmap?>) {
        if (_state.value.engine != EngineStatus.Ready) return
        recognizeJob?.cancel()
        recognizeJob = viewModelScope.launch {
            _state.update { it.copy(recognizing = true) }
            try {
                val (res, view) = withContext(Dispatchers.Default) { block() }
                _state.update {
                    it.copy(
                        recognizing = false, result = res, modelView = view,
                        latex = res.latex, suggestion = null, check = null, explanation = null,
                        message = res.warning,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(recognizing = false, message = "Nhận dạng lỗi: ${e.message}") }
            }
        }
    }

    /** Người dùng gõ/sửa: kết quả kiểm tra cũ không còn ứng với công thức nữa. */
    fun onLatexChange(value: String) = _state.update {
        it.copy(latex = value, check = it.check?.takeIf { c -> c.formula == value.trim() })
    }

    fun clearResult() {
        recognizeJob?.cancel(); autoJob?.cancel()
        _state.update { it.copy(recognizing = false, result = null, modelView = null, latex = "", suggestion = null, check = null, explanation = null) }
    }

    /**
     * Kiểm tra bằng AI, hai bước: Gemini đọc lại chữ viết (so ảnh với LaTeX, nhìn kỹ các ký hiệu tô vàng)
     * rồi đánh giá ý nghĩa của đúng thứ người dùng đã viết; máy chủ thay số kiểm tra lại hằng đẳng thức.
     * [context] (tiêu đề ghi chú) giúp AI biết môn học và quy ước ký hiệu.
     */
    fun checkWithGemini(context: String? = null) {
        val current = _state.value
        val latex = current.latex.trim()
        if (latex.isEmpty()) return
        val res = current.result?.takeIf { it.tokens.isNotEmpty() }
        // Chuỗi đánh dấu chỉ đúng khi người dùng chưa sửa kết quả nhận dạng.
        val unedited = res != null && res.latex.trim() == latex
        val bitmap = current.modelView
        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            _state.update { it.copy(checking = true, suggestion = null, check = null) }
            try {
                val request = CheckRequest(
                    latex = latex,
                    uncertain = if (unedited) emptyList() else res?.uncertain().orEmpty(),
                    marked = if (unedited) FormulaCheck.marked(res!!.tokens, res.confidences, FormulaRecognizer.Result.LOW_CONFIDENCE) else null,
                    image = bitmap?.let { withContext(Dispatchers.Default) { encodeImage(it) } },
                    context = context?.trim()?.takeIf { it.isNotEmpty() }?.take(300),
                )
                val check = FormulaCheck.from(ai.check(request), latex)
                _state.update {
                    it.copy(
                        checking = false,
                        suggestion = check.formula.takeIf { f -> f != latex },
                        check = check,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(checking = false, message = e.message ?: "Không gọi được Gemini") }
            }
        }
    }

    /** Ảnh 96x512 mô hình đã nhận, PNG base64 (vài chục KB). Quá lớn thì không gửi ảnh. */
    private fun encodeImage(bitmap: Bitmap): CheckImage? {
        val bytes = ByteArrayOutputStream().use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) return null
            out.toByteArray()
        }
        val data = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return if (data.length <= 200_000) CheckImage("image/png", data) else null
    }

    fun acceptSuggestion() = _state.update { it.copy(latex = it.suggestion ?: it.latex, suggestion = null) }
    fun dismissSuggestion() = _state.update { it.copy(suggestion = null) }

    /** Thay bằng công thức đúng AI đề xuất; nhận xét cũ không còn áp dụng. */
    fun useCorrectFormula() = _state.update {
        val fixed = it.check?.correctFormula ?: return@update it
        it.copy(latex = fixed, suggestion = null, check = null)
    }
    fun dismissCheck() = _state.update { it.copy(check = null) }

    /** Giải thích công thức; [context] (tiêu đề ghi chú) giúp AI trả lời đúng môn học. */
    fun explain(context: String? = null) {
        val latex = _state.value.latex.trim()
        if (latex.isEmpty()) return
        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            _state.update { it.copy(explaining = true, explanation = null) }
            try {
                val text = ai.explain(latex, context)
                _state.update { it.copy(explaining = false, explanation = text) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(explaining = false, message = e.message ?: "Không gọi được Gemini") }
            }
        }
    }

    fun dismissExplanation() = _state.update { it.copy(explanation = null) }

    fun showMessage(text: String) = _state.update { it.copy(message = text) }
    fun messageShown() = _state.update { it.copy(message = null) }

    /** Chạy bài so khớp với Python (cần src/debug/assets/parity/). Chỉ để kiểm thử, chỉ gọi từ bản debug. */
    fun runParityTest(onReport: (String) -> Unit) {
        viewModelScope.launch {
            val report = withContext(Dispatchers.Default) {
                try { ParityTest.run(getApplication(), recognizer) }
                catch (e: Throwable) { "Không chạy được parity test: ${e.message}\n(cần bản debug có src/debug/assets/parity/ do ô 13 của notebook tạo ra)" }
            }
            onReport(report)
        }
    }
}
