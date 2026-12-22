package com.example.notecraft.data.remote

class AiRepository(private val client: ServerClient) {
    suspend fun discover() = client.discover()
    suspend fun health(url: String? = null) = client.health(url)

    private suspend fun authorized(request: suspend (AiApi, String?) -> String?): String =
        client.connect().send { api, token -> request(api, token) }.orEmptyReply()

    suspend fun chat(message: String, history: List<Turn>, note: NoteContext?): String =
        authorized { api, token -> api.chat(token, ChatRequest(message, history, note)).reply }

    suspend fun summarize(title: String, content: String): String =
        authorized { api, token -> api.summarize(token, SummarizeRequest(title, content)).summary }

    suspend fun explain(latex: String, context: String?): String =
        authorized { api, token -> api.explain(token, ExplainRequest(latex, context)).explanation }

    suspend fun check(request: CheckRequest): CheckResponse {
        val response = client.connect().send { api, token -> api.check(token, request.copy(uncertain = request.uncertain.take(60))) }
        if (response.corrected.isNullOrBlank()) throw AiException("Máy chủ trả về câu trả lời rỗng")
        return response
    }

    private fun String?.orEmptyReply(): String =
        if (isNullOrBlank()) throw AiException("Máy chủ trả về câu trả lời rỗng") else this
}
