package com.example.notecraft.ai

import android.app.Application
import android.graphics.Bitmap
import android.graphics.PointF
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.notecraft.NoteCraftApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val suggestion: String? = null,                  // bản Gemini đề xuất sửa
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
                        latex = res.latex, suggestion = null, explanation = null,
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

    fun onLatexChange(value: String) = _state.update { it.copy(latex = value) }

    fun clearResult() {
        recognizeJob?.cancel(); autoJob?.cancel()
        _state.update { it.copy(recognizing = false, result = null, modelView = null, latex = "", suggestion = null, explanation = null) }
    }

    /** Gemini kiểm tra chuỗi LaTeX, ưu tiên các token mô hình không chắc chắn. */
    fun checkWithGemini() {
        val latex = _state.value.latex.trim()
        if (latex.isEmpty()) return
        val uncertain = _state.value.result?.uncertain().orEmpty()
        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            _state.update { it.copy(checking = true, suggestion = null) }
            try {
                val fixed = LatexPostProcess.cleanGeminiLatex(ai.check(latex, uncertain))
                _state.update {
                    it.copy(
                        checking = false,
                        suggestion = fixed.takeIf { s -> s.isNotEmpty() && s != latex },
                        message = if (fixed == latex) "AI không thấy lỗi cần sửa." else null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(checking = false, message = e.message ?: "Không gọi được Gemini") }
            }
        }
    }

    fun acceptSuggestion() = _state.update { it.copy(latex = it.suggestion ?: it.latex, suggestion = null) }
    fun dismissSuggestion() = _state.update { it.copy(suggestion = null) }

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
