package com.example.notecraft.data

import com.example.notecraft.data.auth.AuthRepository
import com.example.notecraft.data.remote.AgentDecision
import com.example.notecraft.data.remote.AgentOutput
import com.example.notecraft.data.remote.AgentRun
import com.example.notecraft.data.remote.AgentRunRequest
import com.example.notecraft.data.remote.AgentStep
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

    /** Đọc luồng SSE đến sự kiện "end"; mất kết nối giữa chừng thì hỏi lại trạng thái run. */
    private suspend fun kotlinx.coroutines.flow.FlowCollector<AgentEvent>.follow(session: ServerClient.Session, runId: String) {
        try {
            val body = session.data { api, token -> api.agentEvents(token, runId) }
            body.use {
                val source = it.source()
                var event: String? = null
                while (coroutineContext.isActive) {
                    val line = source.readUtf8Line() ?: break
                    when {
                        line.startsWith("event:") -> event = line.substringAfter(':').trim()
                        line.startsWith("data:") && event == "step" ->
                            emit(AgentEvent.Step(gson.fromJson(line.substringAfter(':'), AgentStep::class.java)))
                        line.startsWith("data:") && event == "end" -> break
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: java.io.IOException) {
            // Run vẫn chạy tiếp trên máy chủ: bỏ qua, đọc trạng thái bên dưới.
        }
        val run = session.data { api, token -> api.agentRun(token, runId) }
        if (run.status == "running") {
            throw AiException("Mất kết nối khi theo dõi agent. Kết quả sẽ hiện khi bạn mở lại ghi chú.")
        }
        emit(AgentEvent.Finished(run))
    }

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
        follow(session, run.id)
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
}
