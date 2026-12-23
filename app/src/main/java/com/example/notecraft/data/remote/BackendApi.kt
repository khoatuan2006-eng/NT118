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

    @POST("api/v1/auth/email/start")
    suspend fun emailStart(@Body body: EmailStart): EmailStarted

    @POST("api/v1/auth/email/verify")
    suspend fun emailVerify(@Body body: EmailVerify): LoginResponse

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

    // Phòng học / Phòng họp (xem server/src/routes/spaces.routes.js)
    @GET("api/v1/spaces")
    suspend fun spaces(@Header("Authorization") token: String): SpaceListResponse

    @POST("api/v1/spaces")
    suspend fun createSpace(
        @Header("Authorization") token: String,
        @Body body: CreateSpaceRequest,
    ): SpaceSummary

    @POST("api/v1/spaces/preview-invite")
    suspend fun previewInvite(
        @Header("Authorization") token: String,
        @Body body: JoinSpaceRequest,
    ): InvitePreview

    @POST("api/v1/spaces/join")
    suspend fun joinSpace(
        @Header("Authorization") token: String,
        @Body body: JoinSpaceRequest,
    ): SpaceSummary

    @GET("api/v1/spaces/{id}")
    suspend fun spaceDetail(@Header("Authorization") token: String, @Path("id") spaceId: String): SpaceDetailResponse

    @PATCH("api/v1/spaces/{id}")
    suspend fun updateSpace(
        @Header("Authorization") token: String,
        @Path("id") spaceId: String,
        @Body body: UpdateSpaceRequest,
    ): SpaceSummary

    @DELETE("api/v1/spaces/{id}/members/{uid}")
    suspend fun removeSpaceMember(
        @Header("Authorization") token: String,
        @Path("id") spaceId: String,
        @Path("uid") userUid: String,
    ): Response<Unit>

    @GET("api/v1/space-folder-links")
    suspend fun spaceFolderLinks(@Header("Authorization") token: String): SpaceFolderLinksResponse

    @PUT("api/v1/spaces/{id}/folder")
    suspend fun setSpaceFolder(
        @Header("Authorization") token: String,
        @Path("id") spaceId: String,
        @Body body: SpaceFolderRequest,
    ): SpaceFolderLinkDto

    @POST("api/v1/spaces/{id}/sessions")
    suspend fun createSession(
        @Header("Authorization") token: String,
        @Path("id") spaceId: String,
        @Body body: CreateSessionRequest,
    ): SessionSummary

    @GET("api/v1/sessions/{id}")
    suspend fun sessionDetail(@Header("Authorization") token: String, @Path("id") sessionId: String): SessionDetailResponse

    @PATCH("api/v1/sessions/{id}")
    suspend fun updateSession(
        @Header("Authorization") token: String,
        @Path("id") sessionId: String,
        @Body body: UpdateSessionRequest,
    ): SpaceSessionDto

    @PATCH("api/v1/sessions/{id}/master")
    suspend fun updateSessionMaster(
        @Header("Authorization") token: String,
        @Path("id") sessionId: String,
        @Body body: UpdateMasterRequest,
    ): SpaceSessionDto

    @POST("api/v1/sessions/{id}/fork-master")
    suspend fun forkSessionMaster(@Header("Authorization") token: String, @Path("id") sessionId: String): ForkResponse

    @GET("api/v1/notebook-links")
    suspend fun noteRooms(@Header("Authorization") token: String): NoteRooms

    @GET("api/v1/notebook-links/{noteId}")
    suspend fun notebookLinks(@Header("Authorization") token: String, @Path("noteId") noteId: String): NotebookLinks

    @PUT("api/v1/sessions/{id}/notebook")
    suspend fun setNotebook(
        @Header("Authorization") token: String,
        @Path("id") sessionId: String,
        @Body body: NotebookRequest,
    ): NotebookResponse

    @DELETE("api/v1/posts/{id}")
    suspend fun deletePost(@Header("Authorization") token: String, @Path("id") postId: String): Response<Unit>

    @POST("api/v1/posts/{id}/fork")
    suspend fun forkPost(@Header("Authorization") token: String, @Path("id") postId: String): ForkResponse

    @GET("api/v1/posts/{id}/comments")
    suspend fun postComments(@Header("Authorization") token: String, @Path("id") postId: String): CommentListResponse

    @POST("api/v1/posts/{id}/comments")
    suspend fun createComment(
        @Header("Authorization") token: String,
        @Path("id") postId: String,
        @Body body: CreateCommentRequest,
    ): PostCommentDto

    @POST("api/v1/reports")
    suspend fun reportContent(
        @Header("Authorization") token: String,
        @Body body: CreateReportRequest,
    ): ReportResponse

    // Agent (xem server/src/routes/agent.routes.js)
    @POST("api/v1/agent/runs")
    suspend fun startAgent(@Header("Authorization") token: String, @Body body: AgentRunRequest): AgentRun

    /** Các lần chạy gần nhất (không kèm steps, output): để theo dõi tiếp lần đang chạy khi mở lại app. */
    @GET("api/v1/agent/runs")
    suspend fun agentRuns(@Header("Authorization") token: String, @Query("limit") limit: Int): AgentRunList

    @GET("api/v1/agent/runs/{id}")
    suspend fun agentRun(@Header("Authorization") token: String, @Path("id") runId: String): AgentRun

    /** Luồng SSE: "step" từng bước, "wait" khi máy chủ đang chờ AI, "end" khi xong. Đọc dần, không nạp cả body vào bộ nhớ. */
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

    @GET("api/v1/agent/skills")
    suspend fun agentSkills(@Header("Authorization") token: String): SystemSkillList
}

data class AgentRunRequest(
    val agent: String,
    val request: String,
    val noteIds: List<String>,
    val sessionId: String? = null,
    val skillSlug: String? = null,
    val skillPrompt: String? = null,
)
data class SystemSkillDto(
    val id: String,
    val slug: String,
    val title: String,
    val description: String,
    val promptTemplate: String,
    val targetAgent: String,
)
data class SystemSkillList(val skills: List<SystemSkillDto>)
/** status: running | done | incomplete | failed. Chỉ GET /runs/{id} mới có [steps] và [output]. */
data class AgentRun(
    val id: String, val agent: String, val status: String, val reason: String?,
    val steps: List<AgentStep>?, val output: AgentOutput?,
    val request: String? = null, val noteIds: List<String>? = null,
)
data class AgentRunList(val runs: List<AgentRun>)
/**
 * kind: model (lượt AI quyết định, [calls] = công cụ nó chọn) | tool (kết quả công cụ [tool]).
 * Khi giao việc: [targets] = các agent được giao (bước model); [target], [status] = agent nào xong và xong thế nào (bước tool).
 */
data class AgentStep(
    val seq: Int, val kind: String, val calls: List<String>?, val tool: String?, val ok: Boolean?, val agent: String? = null,
    val targets: List<String>? = null, val target: String? = null, val status: String? = null,
)
/** Máy chủ đang chờ AI: reason = quota (hết hạn mức theo phút) | busy (AI quá tải). */
data class AgentWait(val agent: String?, val seconds: Int, val reason: String?)
data class AgentOutput(
    val id: String, val runId: String, val agent: String, val noteId: String?, val content: StudyResult, val status: String,
    /** Câu người dùng đã hỏi, để hiện lại phía trên câu trả lời. */
    val request: String? = null,
)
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
    val masterMarkdown: String? = null,
    val conflicts: List<String>? = null,
    val highlights: List<String>? = null,
    val sessionMasters: List<SessionMasterProposal>? = null,
)
data class SessionMasterProposal(
    val ideas: List<SessionIdea>? = null,
    val readIds: List<String>? = null,
    val readVersions: Map<String, String>? = null,
    val id: String,
    val sessionId: String,
    val masterMarkdown: String,
    val conflicts: List<String>? = null,
)
/** Điều phối viên: mỗi phần việc đã giao cho một agent con. */
data class AgentPart(val agent: String, val objective: String, val status: String, val reason: String?, val output: StudyResult? = null)
/** Thư ký: việc rút ra từ ghi chú; tasks và reminders là đề xuất đã được máy chủ kiểm tra, chờ duyệt. */
data class SecretaryAction(val task: String, val owner: String?, val due: String?)
data class TaskProposal(val id: String, val noteId: String, val email: String, val name: String?, val task: String, val due: String?)
data class ReminderProposal(val id: String, val noteId: String, val at: String, val text: String)
/** [known]: kiến thức chung biết chắc bên nào đúng (khi đó phải có đề xuất sửa đi kèm). */
data class CheckIssue(val kind: String, val detail: String, val noteIds: List<String>?, val known: Boolean? = null)
data class NoteEdit(val id: String, val noteId: String, val find: String, val replace: String, val reason: String)
data class StudyGap(val topic: String, val reason: String)
data class StudyQuestion(val question: String, val answer: String, val level: String, val noteId: String? = null, val approvalId: String? = null)

/** role: "view" (chỉ xem) hoặc "edit" (được sửa). */
data class ShareRequest(val email: String, val role: String)
data class NoteShare(val uid: String, val email: String?, val displayName: String?, val role: String)
data class ShareList(val shares: List<NoteShare>)

data class GoogleLogin(val idToken: String, val deviceName: String?)
data class EmailStart(val email: String)
data class EmailStarted(val resendAfterSec: Int, val expiresInSec: Int)
data class EmailVerify(val email: String, val code: String, val deviceName: String?)
data class RefreshRequest(val refreshToken: String)
data class LogoutRequest(val allDevices: Boolean = false)
data class ProfileName(val displayName: String)
data class UploadedPhoto(val name: String?)

data class TokenResponse(val accessToken: String, val accessExpiresAt: Long, val refreshToken: String)
data class LoginResponse(
    val accessToken: String, val accessExpiresAt: Long, val refreshToken: String,
    val user: ServerUser, val latestSyncSeq: Long?,
    /** Tài khoản vừa được tạo ở lần đăng nhập này (máy chủ cũ không gửi). */
    val isNewUser: Boolean? = null,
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
    /** Các cách đăng nhập của tài khoản, vd. ["email", "google"] (máy chủ cũ không gửi). */
    val providers: List<String>? = null,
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

// ----- Phòng học / Phòng họp (Spaces & Sessions) -----
data class SpaceListResponse(val spaces: List<SpaceSummary>)
data class OpenSession(val id: String, val title: String)
data class SessionOption(val text: String, val sourceIds: List<String>)
// -1 = explicitly unresolved, -2 = host correction, >= 0 = option index.
data class SessionIdea(
    val topic: String,
    val options: List<SessionOption>,
    val choice: Int = 0,
    val custom: String? = null,
)
data class SpaceSummary(
    val openSessions: List<OpenSession>? = null,
    val id: String,
    val name: String,
    val description: String,
    val joinCode: String,
    val myRole: String,
    val memberCount: Int,
    val sessionCount: Int,
    val isArchived: Boolean,
    val isLocked: Boolean,
    val createdAt: Long?,
    val updatedAt: Long?,
    val linkedFolderId: String? = null,
)
data class SpaceFolderRequest(val folderId: String?)
data class SpaceFolderLinkDto(
    val spaceId: String,
    val folderId: String?,
    val spaceName: String? = null,
    val memberCount: Int = 0,
    val updatedAt: Long? = null,
)
data class SpaceFolderLinksResponse(val links: List<SpaceFolderLinkDto>)
data class CreateSpaceRequest(val name: String, val description: String = "")
data class UpdateSpaceRequest(val name: String? = null, val description: String? = null, val isArchived: Boolean? = null)
data class InvitePreview(val name: String)
data class JoinSpaceRequest(val joinCode: String)

data class SpaceMemberDto(
    val uid: String,
    val displayName: String?,
    val email: String?,
    val role: String,
    val joinedAt: Long?,
)
data class SessionSummary(
    val id: String,
    val spaceId: String,
    val title: String,
    val postCount: Int,
    val hasMaster: Boolean,
    val masterUpdatedAt: Long?,
    val isClosed: Boolean = false,
    val closedAt: Long? = null,
    val createdAt: Long?,
    val updatedAt: Long?,
    val myNoteId: String? = null,
    val masterVersion: Int = 0,
)
data class SpaceDetailResponse(
    val space: SpaceSummary,
    val myRole: String,
    val members: List<SpaceMemberDto>,
    val sessions: List<SessionSummary>,
)
data class CreateSessionRequest(val title: String)
data class UpdateSessionRequest(val isClosed: Boolean)

data class SpaceSessionDto(
    val review: List<SessionIdea>? = null,
    val id: String,
    val spaceId: String,
    val title: String,
    val masterMarkdown: String?,
    val masterUpdatedAt: Long?,
    val isClosed: Boolean = false,
    val closedAt: Long? = null,
    val createdAt: Long?,
    val updatedAt: Long?,
    val isArchived: Boolean,
    val isLocked: Boolean,
    val masterVersion: Int = 0,
)
data class NotebookLink(
    val sessionId: String,
    val title: String,
    val spaceName: String,
    val visibility: String,
    val isClosed: Boolean,
    val spaceId: String? = null,
    val hasMaster: Boolean = false,
    val masterVersion: Int = 0,
    val masterUpdatedAt: Long? = null,
)
data class NotebookLinks(val links: List<NotebookLink>)
/** Một phòng đang có ghi chú [noteId]; [isPrivate] = gắn vào buổi nhưng cả phòng chưa xem được. */
data class NoteRoom(val noteId: String, val spaceId: String, val spaceName: String, val isPrivate: Boolean)
data class NoteRooms(val links: List<NoteRoom>)
data class SessionNotebook(val id: String, val noteId: String, val title: String, val visibility: String, val revision: String)
data class NotebookRequest(val noteId: String?, val visibility: String, val previousId: String?)
data class NotebookResponse(val notebook: SessionNotebook?)
data class SpacePostDto(
    val visibility: String? = null,
    val revision: String? = null,
    val sourceNoteId: String? = null,
    val id: String,
    val sessionId: String,
    val title: String,
    val content: String,
    val authorUid: String,
    val authorName: String,
    val commentCount: Int,
    val createdAt: Long?,
    val updatedAt: Long?,
)
data class SessionDetailResponse(
    val members: List<SpaceMemberDto>? = null,
    val notebook: SessionNotebook? = null,
    val session: SpaceSessionDto,
    val spaceName: String,
    val myRole: String,
    val posts: List<SpacePostDto>,
    val linkedFolderId: String? = null,
)
data class UpdateMasterRequest(
    val masterMarkdown: String,
    val review: List<SessionIdea>? = null,
    val readIds: List<String>? = null,
    val readVersions: Map<String, String>? = null,
)
data class PostCommentDto(
    val id: String,
    val postId: String,
    val authorUid: String,
    val authorName: String,
    val content: String,
    val createdAt: Long?,
)
data class CommentListResponse(val comments: List<PostCommentDto>)
data class CreateCommentRequest(val content: String)
data class ForkResponse(val noteId: String, val title: String, val serverSeq: Long?)
data class CreateReportRequest(val targetType: String, val targetId: String, val reason: String)
data class ReportResponse(val id: String, val targetType: String, val targetId: String, val status: String, val createdAt: Long?)
