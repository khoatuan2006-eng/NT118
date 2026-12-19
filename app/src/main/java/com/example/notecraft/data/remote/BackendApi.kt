package com.example.notecraft.data.remote

import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

/** API v1 của máy chủ NoteCraft (PostgreSQL). Xem các file server/src/routes/ (auth, sync). */
interface BackendApi : AiApi {
    @GET("api/ping")
    suspend fun ping(): HealthResponse

    // Đăng nhập
    @POST("api/v1/auth/google")
    suspend fun loginGoogle(@Body body: GoogleLogin): LoginResponse

    @POST("api/v1/auth/refresh")
    suspend fun refresh(@Body body: RefreshRequest): TokenResponse

    @POST("api/v1/auth/logout")
    suspend fun logout(@Header("Authorization") token: String, @Body body: LogoutRequest): Response<Unit>

    @GET("api/v1/users/me")
    suspend fun profile(@Header("Authorization") token: String): ServerUser

    @PATCH("api/v1/users/me")
    suspend fun rename(@Header("Authorization") token: String, @Body body: ProfileName): ServerUser

    // Đồng bộ
    @POST("api/v1/sync")
    suspend fun sync(@Header("Authorization") token: String, @Body body: SyncRequest): SyncResponse

    @GET("api/v1/photos/{name}")
    suspend fun photo(@Header("Authorization") token: String, @Path("name") name: String): Response<ResponseBody>

    @PUT("api/v1/photos/{name}")
    suspend fun upload(
        @Header("Authorization") token: String,
        @Path("name") name: String,
        @Body jpeg: RequestBody,
    ): UploadedPhoto

    // Chia sẻ ghi chú (xem server/src/routes/shares.routes.js)
    @GET("api/v1/notes/{id}/shares")
    suspend fun shares(@Header("Authorization") token: String, @Path("id") noteId: String): ShareList

    @PUT("api/v1/notes/{id}/shares")
    suspend fun share(
        @Header("Authorization") token: String,
        @Path("id") noteId: String,
        @Body body: ShareRequest,
    ): NoteShare

    /** [userUid] = "me": người nhận tự rời khỏi ghi chú. */
    @DELETE("api/v1/notes/{id}/shares/{uid}")
    suspend fun unshare(
        @Header("Authorization") token: String,
        @Path("id") noteId: String,
        @Path("uid") userUid: String,
    ): Response<Unit>

    @GET("api/v1/audio/{name}")
    suspend fun audio(@Header("Authorization") token: String, @Path("name") name: String): Response<ResponseBody>

    @PUT("api/v1/audio/{name}")
    suspend fun uploadAudio(
        @Header("Authorization") token: String,
        @Path("name") name: String,
        @Body audio: RequestBody,
    ): UploadedPhoto

    @DELETE("api/v1/audio/{name}")
    suspend fun deleteAudio(@Header("Authorization") token: String, @Path("name") name: String): Response<Unit>

    // Agent (xem server/src/routes/agent.routes.js)
    @POST("api/v1/agent/runs")
    suspend fun startAgent(@Header("Authorization") token: String, @Body body: AgentRunRequest): AgentRun

    @GET("api/v1/agent/runs/{id}")
    suspend fun agentRun(@Header("Authorization") token: String, @Path("id") runId: String): AgentRun

    /** Luồng SSE: "step" từng bước, "end" khi xong. Đọc dần, không nạp cả body vào bộ nhớ. */
    @Streaming
    @GET("api/v1/agent/runs/{id}/events")
    suspend fun agentEvents(@Header("Authorization") token: String, @Path("id") runId: String): ResponseBody

    @GET("api/v1/agent/outputs")
    suspend fun agentOutputs(@Header("Authorization") token: String, @Query("noteId") noteId: String?): AgentOutputList

    @PATCH("api/v1/agent/outputs/{id}")
    suspend fun decideAgentOutput(
        @Header("Authorization") token: String,
        @Path("id") outputId: String,
        @Body body: AgentDecision,
    ): AgentOutput

    @GET("api/v1/agent/assigned")
    suspend fun agentAssigned(@Header("Authorization") token: String, @Query("noteId") noteId: String): AssignedTaskList
}

data class AgentRunRequest(val agent: String, val request: String, val noteIds: List<String>)
/** status: running | done | incomplete | failed. Chỉ GET /runs/{id} mới có [steps] và [output]. */
data class AgentRun(
    val id: String, val agent: String, val status: String, val reason: String?,
    val steps: List<AgentStep>?, val output: AgentOutput?,
)
/** kind: model (lượt AI quyết định, [calls] = công cụ nó chọn) | tool (kết quả công cụ [tool]). */
data class AgentStep(val seq: Int, val kind: String, val calls: List<String>?, val tool: String?, val ok: Boolean?, val agent: String? = null)
data class AgentOutput(val id: String, val runId: String, val agent: String, val noteId: String?, val content: StudyResult, val status: String)
data class AgentOutputList(val outputs: List<AgentOutput>)
data class AgentDecision(val status: String, val approvedIds: List<String>? = null)
/** Việc người khác giao cho mình trong ghi chú được chia sẻ (qua agent thư ký, đã được duyệt). */
data class AssignedTask(val task: String, val due: String?, val assignedBy: String?)
data class AssignedTaskList(val tasks: List<AssignedTask>)

/**
 * Kết quả agent. Học tập: gaps, questions (level de | vua | kho).
 * Kiểm tra: issues (kind mau_thuan | sai | cu | trung_lap) và edits (đề xuất sửa, đã được máy chủ kiểm tra nguyên văn).
 */
data class StudyResult(
    val summary: String?,
    val gaps: List<StudyGap>? = null,
    val questions: List<StudyQuestion>? = null,
    val issues: List<CheckIssue>? = null,
    val edits: List<NoteEdit>? = null,
    val decisions: List<String>? = null,
    val actions: List<SecretaryAction>? = null,
    val tasks: List<TaskProposal>? = null,
    val reminders: List<ReminderProposal>? = null,
    val answer: String? = null,
    val unfinished: List<String>? = null,
    val parts: List<AgentPart>? = null,
)
/** Điều phối viên: mỗi phần việc đã giao cho một agent con. */
data class AgentPart(val agent: String, val objective: String, val status: String, val reason: String?)
/** Thư ký: việc rút ra từ ghi chú; tasks và reminders là đề xuất đã được máy chủ kiểm tra, chờ duyệt. */
data class SecretaryAction(val task: String, val owner: String?, val due: String?)
data class TaskProposal(val id: String, val noteId: String, val email: String, val name: String?, val task: String, val due: String?)
data class ReminderProposal(val id: String, val noteId: String, val at: String, val text: String)
data class CheckIssue(val kind: String, val detail: String, val noteIds: List<String>?)
data class NoteEdit(val id: String, val noteId: String, val find: String, val replace: String, val reason: String)
data class StudyGap(val topic: String, val reason: String)
data class StudyQuestion(val question: String, val answer: String, val level: String)

/** role: "view" (chỉ xem) hoặc "edit" (được sửa). */
data class ShareRequest(val email: String, val role: String)
data class NoteShare(val uid: String, val email: String?, val displayName: String?, val role: String)
data class ShareList(val shares: List<NoteShare>)

data class GoogleLogin(val idToken: String, val deviceName: String?)
data class RefreshRequest(val refreshToken: String)
data class LogoutRequest(val allDevices: Boolean = false)
data class ProfileName(val displayName: String)
data class UploadedPhoto(val name: String?)

data class TokenResponse(val accessToken: String, val accessExpiresAt: Long, val refreshToken: String)
data class LoginResponse(
    val accessToken: String, val accessExpiresAt: Long, val refreshToken: String,
    val user: ServerUser, val latestSyncSeq: Long?,
)

/** Hồ sơ trên máy chủ. Thời gian dạng ISO-8601. */
data class ServerUser(
    val uid: String,
    val email: String?,
    val displayName: String?,
    val photoUrl: String?,
    val createdAt: String?,
    val lastLoginAt: String?,
    val stats: UserStats?,
)
data class UserStats(val activeNotes: Int, val trashedNotes: Int, val folders: Int)

private fun iso(value: String?): Long? = value?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }

fun ServerUser.toAppUser() = com.example.notecraft.data.auth.AppUser(
    uid = uid, name = displayName, email = email, photoUrl = photoUrl,
    createdAt = iso(createdAt), lastLogin = iso(lastLoginAt),
)

/** Một thay đổi trên máy gửi lên. [data] là [NoteData] hoặc [FolderData]. */
data class SyncChange(
    val kind: String,
    val id: String,
    val baseVersion: Long,
    val deleted: Boolean,
    val purged: Boolean? = null,   // chỉ cho ghi chú; Gson bỏ trường null
    val data: Any,
)
data class NoteData(
    val title: String, val content: String, val folderId: String?, val pinned: Boolean,
    val reminderAt: Long?, val createdAt: Long, val updatedAt: Long,
)
data class FolderData(val name: String, val colorHex: String?, val createdAt: Long, val updatedAt: Long)

data class SyncRequest(val since: Long, val changes: List<SyncChange>, val limit: Int = 200)

/** status: applied | conflict (có copyId) | kept | gone | rejected (reason: NO_ACCESS, READ_ONLY…). */
data class SyncResult(
    val kind: String, val id: String, val status: String, val version: Long?, val copyId: String?,
    val reason: String? = null,
)

/** Bản ghi từ máy chủ: ghi chú (kind = "note") hoặc thư mục (kind = "folder"). */
data class Pulled(
    val kind: String,
    val id: String,
    val version: Long,
    val serverSeq: Long,
    val createdAt: Long?,
    val updatedAt: Long?,
    val deleted: Boolean?,
    // ghi chú
    val folderId: String?,
    val title: String?,
    val content: String?,
    val pinned: Boolean?,
    val reminderAt: Long?,
    val purged: Boolean?,
    val conflictOf: String?,
    /** owner | edit | view | none (không còn quyền xem ghi chú được chia sẻ). */
    val access: String? = null,
    val ownerName: String? = null,
    // thư mục
    val name: String?,
    val colorHex: String?,
)

data class SyncResponse(
    val results: List<SyncResult>,
    val pulled: List<Pulled>,
    val cursor: Long,
    val hasMore: Boolean,
    val serverTime: Long?,
)
