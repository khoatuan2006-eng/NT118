package com.example.notecraft.data.remote

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST

/** REST API của máy chủ Node.js (thư mục server/). Retrofit tự sinh code gọi HTTP. */
interface AiApi {
    @GET("api/health")
    suspend fun health(): HealthResponse

    @POST("api/chat")
    suspend fun chat(@Header("Authorization") authorization: String?, @Body body: ChatRequest): ChatResponse

    @POST("api/summarize")
    suspend fun summarize(@Header("Authorization") authorization: String?, @Body body: SummarizeRequest): SummarizeResponse

    @POST("api/explain")
    suspend fun explain(@Header("Authorization") authorization: String?, @Body body: ExplainRequest): ExplainResponse

    @POST("api/check")
    suspend fun check(@Header("Authorization") authorization: String?, @Body body: CheckRequest): CheckResponse
}

// Các trường để kiểu nullable vì Gson không kiểm tra null khi đọc JSON
data class HealthResponse(val ok: Boolean?, val name: String?, val gemini: Boolean?, val model: String?, val mock: Boolean?, val authRequired: Boolean?)

data class NoteContext(val title: String, val content: String)

/** Một lượt hội thoại trước đó. role = "user" hoặc "model" (theo quy ước của Gemini). */
data class Turn(val role: String, val text: String)

data class ChatRequest(val message: String, val history: List<Turn>, val note: NoteContext?)
data class ChatResponse(val reply: String?)

data class SummarizeRequest(val title: String, val content: String)
data class SummarizeResponse(val summary: String?)

data class ExplainRequest(val latex: String, val context: String?)
data class ExplainResponse(val explanation: String?)

/**
 * Kiểm tra công thức do mô hình nhận dạng đọc ra: Gemini đọc lại chữ viết (so với ảnh) rồi đánh giá ý nghĩa.
 * uncertain = các token mô hình không chắc; marked = LaTeX có đánh dấu ⟦ký hiệu|xác suất⟧ tại đúng vị trí;
 * image = ảnh mô hình đã nhận; context = tiêu đề ghi chú. Trường null không được gửi (Gson bỏ qua null).
 */
data class CheckRequest(
    val latex: String,
    val uncertain: List<String>,
    val marked: String? = null,
    val image: CheckImage? = null,
    val context: String? = null,
)
data class CheckImage(val mimeType: String, val data: String)

/** corrected = LaTeX đúng với chữ người dùng đã viết; meaning = correct | incorrect | unknown;
 *  kind = identity | formula | definition | equation | expression. */
data class CheckResponse(
    val corrected: String?,
    val recognitionChanges: List<String?>? = null,
    val kind: String? = null,
    val meaning: String? = null,
    val issues: List<FormulaIssue?>? = null,
    val correctFormula: String? = null,
    val numericCheck: NumericCheck? = null,
    val note: String? = null,                         // một hai câu: công thức nói gì, vì sao kết luận vậy
)
data class FormulaIssue(val part: String?, val problem: String?, val suggestion: String?)
data class NumericCheck(val holds: Boolean?, val detail: String?)

data class ErrorResponse(val error: String?, val code: String?)
