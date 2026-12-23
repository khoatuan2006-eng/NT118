package com.example.notecraft.data

import com.example.notecraft.data.auth.AuthRepository
import com.example.notecraft.data.remote.AgentDecision
import com.example.notecraft.data.remote.AgentOutput
import com.example.notecraft.data.remote.AgentRun
import com.example.notecraft.data.remote.AgentRunRequest
import com.example.notecraft.data.remote.AgentStep
import com.example.notecraft.data.remote.AgentWait
import com.example.notecraft.data.remote.AiException
import com.example.notecraft.data.remote.ServerClient
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

/** Sự kiện của một lần chạy agent, theo thứ tự: Started, các Step, rồi Finished. */
sealed interface AgentEvent {
    data class Started(val runId: String) : AgentEvent
    data class Step(val step: AgentStep) : AgentEvent
    /** Máy chủ đang chờ AI rồi tự làm tiếp, không phải lỗi. */
    data class Waiting(val wait: AgentWait) : AgentEvent
    /** [run] có trạng thái cuối và kết quả gợi ý (nếu agent tạo được). */
    data class Finished(val run: AgentRun) : AgentEvent
}

/**
 * Agent chạy trên máy chủ (cần mạng và đăng nhập). App giao việc, theo dõi tiến độ qua SSE,
 * rồi người dùng chấp nhận hoặc bỏ qua kết quả. Agent không tự sửa ghi chú.
 */
class AgentRepository(
    private val auth: AuthRepository,
    private val client: ServerClient,
    private val shares: ShareRepository,
) {
    private val gson = Gson()

    /** Giao việc cho agent ([agent]: hoc-tap | kiem-tra) trên một ghi chú. Ghi chú chưa lên máy chủ thì đồng bộ trước. */
    fun run(agent: String, noteId: String, request: String): Flow<AgentEvent> = flow {
        requireAccount()
        shares.ensureUploaded(noteId)
        val session = client.connect()
        val run = session.data { api, token ->
            api.startAgent(token, AgentRunRequest(agent, request, listOf(noteId)))
        }
        emit(AgentEvent.Started(run.id))
        follow(session, run.id)
    }.flowOn(Dispatchers.IO)

    /**
     * Đọc luồng SSE đến khi run kết thúc. Mất kết nối giữa chừng thì nối lại: run vẫn chạy trên máy chủ và luồng
     * phát lại cả các bước cũ, nên chỉ phát bước chưa thấy. [reopen]: xem lại kết quả ở đâu nếu mất mạng quá lâu.
     */
    private suspend fun kotlinx.coroutines.flow.FlowCollector<AgentEvent>.follow(
        session: ServerClient.Session,
        runId: String,
        reopen: String = "khi bạn mở lại ghi chú",
    ) {
        var seen = 0
        var attempt = 0
        while (true) {
            try {
                session.data { api, token -> api.agentEvents(token, runId) }.use { body ->
                    val source = body.source()
                    var event: String? = null
                    while (coroutineContext.isActive) {
                        val line = source.readUtf8Line() ?: break
                        if (line.startsWith("event:")) event = line.substringAfter(':').trim()
                        if (!line.startsWith("data:")) continue
                        val data = line.substringAfter(':')
                        when (event) {
                            "step" -> {
                                val step = gson.fromJson(data, AgentStep::class.java)
                                attempt = 0
                                if (step.seq > seen) { seen = step.seq; emit(AgentEvent.Step(step)) }
                            }
                            "wait" -> emit(AgentEvent.Waiting(gson.fromJson(data, AgentWait::class.java)))
                            "end" -> break
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: java.io.IOException) {
                // Đứt giữa luồng: hỏi trạng thái rồi nối lại bên dưới.
            } catch (e: AiException) {
                if (!e.retryable()) throw e
            }
            val run = try {
                session.data { api, token -> api.agentRun(token, runId) }
            } catch (e: AiException) {
                if (!e.retryable()) throw e
                null
            }
            if (run != null && run.status != "running") return emit(AgentEvent.Finished(run))
            val wait = RECONNECT_SECONDS.getOrNull(attempt++)
                ?: throw AiException("Mất kết nối khi theo dõi agent. Agent vẫn làm tiếp, kết quả sẽ hiện $reopen.")
            kotlinx.coroutines.delay(wait * 1000L)
        }
    }

    /** Mất mạng hoặc máy chủ đang khởi động lại thì thử lại được; máy chủ từ chối (4xx) thì không. */
    private fun AiException.retryable(): Boolean = when (val c = cause) {
        is retrofit2.HttpException -> c.code() >= 500
        is javax.net.ssl.SSLException -> false
        else -> c is java.io.IOException
    }

    /** Lần chạy gần nhất còn dở trên máy chủ mà khớp [match] (app bị đóng giữa chừng), null nếu không có. */
    suspend fun running(match: (AgentRun) -> Boolean): AgentRun? {
        if (auth.uid.isEmpty()) return null
        return client.connect().data { api, token -> api.agentRuns(token, 5) }.runs
            .firstOrNull { it.status == "running" && match(it) }
    }

    /** Theo dõi tiếp một lần chạy có sẵn. */
    fun resume(runId: String, reopen: String = "khi bạn mở lại ghi chú"): Flow<AgentEvent> = flow {
        requireAccount()
        emit(AgentEvent.Started(runId))
        follow(client.connect(), runId, reopen)
    }.flowOn(Dispatchers.IO)

    /** Yêu cầu mở cho điều phối viên: tự tìm ghi chú, chia việc cho các agent con. */
    fun ask(request: String, skillSlug: String? = null, skillPrompt: String? = null): Flow<AgentEvent> = flow {
        requireAccount()
        val session = client.connect()
        val run = session.data { api, token ->
            api.startAgent(
                token,
                AgentRunRequest("dieu-phoi", request, emptyList(), skillSlug = skillSlug, skillPrompt = skillPrompt),
            )
        }
        emit(AgentEvent.Started(run.id))
        follow(session, run.id, REOPEN_ASK)
    }.flowOn(Dispatchers.IO)

    /** Lấy danh sách mẫu @Skill hệ thống do Web Admin cấu hình. */
    suspend fun skills(): List<com.example.notecraft.data.remote.SystemSkillDto> {
        if (auth.uid.isEmpty()) return emptyList()
        return client.connect().data { api, token -> api.agentSkills(token) }.skills
    }

    /** Gọi thư ký tổng hợp toàn bộ thẻ trong một buổi học / cuộc họp (tong-hop-buoi). */
    fun runSession(
        sessionId: String,
        request: String = "Tổng hợp buổi này thành bản chốt chuẩn và kiểm tra mâu thuẫn giữa các thẻ.",
        skillSlug: String? = null,
        skillPrompt: String? = null,
    ): Flow<AgentEvent> = flow {
        requireAccount()
        val session = client.connect()
        val run = session.data { api, token ->
            api.startAgent(
                token,
                AgentRunRequest("tong-hop-buoi", request, emptyList(), sessionId, skillSlug, skillPrompt),
            )
        }
        emit(AgentEvent.Started(run.id))
        follow(session, run.id)
    }.flowOn(Dispatchers.IO)

    /** Kết quả gần nhất của điều phối viên còn chờ duyệt (khi mở lại bảng hỏi agent). */
    suspend fun pendingAsk(): AgentOutput? {
        if (auth.uid.isEmpty()) return null
        return client.connect().data { api, token -> api.agentOutputs(token, null) }.outputs.firstOrNull { it.agent == "dieu-phoi" }
    }

    /** Kết quả gợi ý chưa xử lý của ghi chú này (để hiện thẻ khi mở lại ghi chú). */
    suspend fun suggestions(noteId: String): List<AgentOutput> {
        if (auth.uid.isEmpty()) return emptyList()
        return client.connect().data { api, token -> api.agentOutputs(token, noteId) }.outputs
    }

    /** [approvedIds]: những đề xuất người dùng đã chọn (để người được giao việc thấy đúng việc đã duyệt). */
    suspend fun decide(outputId: String, accepted: Boolean, approvedIds: List<String>? = null, owner: String = auth.uid): AgentOutput {
        requireAccount()
        val status = if (accepted) "accepted" else "dismissed"
        return client.connect(owner).data { api, token -> api.decideAgentOutput(token, outputId, AgentDecision(status, approvedIds)) }
    }

    /** Việc được giao cho mình trong ghi chú này. Chưa đăng nhập thì rỗng. */
    suspend fun assigned(noteId: String): List<com.example.notecraft.data.remote.AssignedTask> {
        if (auth.uid.isEmpty()) return emptyList()
        return client.connect().data { api, token -> api.agentAssigned(token, noteId) }.tasks
    }

    private fun requireAccount() {
        if (auth.uid.isEmpty()) throw AiException("Hãy đăng nhập để dùng agent.")
    }

    companion object {
        const val REOPEN_ASK = "khi bạn mở lại \"Hỏi agent\""
        /** Khoảng nghỉ giữa các lần nối lại, tổng khoảng hai phút. */
        private val RECONNECT_SECONDS = listOf(1, 2, 4, 8, 15, 15, 15, 30, 30)
    }
}
