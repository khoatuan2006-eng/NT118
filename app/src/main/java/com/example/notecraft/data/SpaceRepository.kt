package com.example.notecraft.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.notecraft.data.auth.AuthRepository
import com.example.notecraft.data.remote.AiException
import com.example.notecraft.data.remote.CreateCommentRequest
import com.example.notecraft.data.remote.NotebookRequest
import com.example.notecraft.data.remote.CreateReportRequest
import com.example.notecraft.data.remote.CreateSessionRequest
import com.example.notecraft.data.remote.CreateSpaceRequest
import com.example.notecraft.data.remote.ForkResponse
import com.example.notecraft.data.remote.JoinSpaceRequest
import com.example.notecraft.data.remote.PostCommentDto
import com.example.notecraft.data.remote.ServerClient
import com.example.notecraft.data.remote.SessionDetailResponse
import com.example.notecraft.data.remote.SessionSummary
import com.example.notecraft.data.remote.SpaceDetailResponse
import com.example.notecraft.data.remote.SpaceSessionDto
import com.example.notecraft.data.remote.SpaceSummary
import com.example.notecraft.data.remote.UpdateMasterRequest
import com.example.notecraft.data.remote.UpdateSessionRequest
import com.example.notecraft.data.remote.UpdateSpaceRequest
import com.example.notecraft.data.remote.SessionNotebook
import com.example.notecraft.data.sync.ServerAudio
import com.example.notecraft.data.sync.ServerPhotos
import com.example.notecraft.data.sync.SyncManager
import com.example.notecraft.data.sync.audioDirectory
import com.example.notecraft.data.sync.audioNames
import com.example.notecraft.data.sync.cloudPhoto
import com.example.notecraft.data.sync.photoDirectory
import com.example.notecraft.data.sync.photoNames
import com.example.notecraft.data.sync.savePhoto
import com.example.notecraft.data.sync.validateJpeg
import com.example.notecraft.data.sync.validateM4a
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.File

/**
 * Thao tác Phòng học / Phòng họp (Space -> Session -> Post -> Vote / Comment / Fork / Report).
 * Các thao tác này cần mạng. Riêng Fork sẽ gọi sync() ngay để bài vừa chép về xuất hiện trong Room.
 */
class SpaceRepository(
    private val auth: AuthRepository,
    private val client: ServerClient,
    private val sync: SyncManager,
    private val sessionCacheDir: File,
) {
    private val gson = com.google.gson.Gson()
    val isSignedIn get() = auth.uid.isNotEmpty()
    val currentUid get() = auth.uid

    suspend fun listSpaces(): List<SpaceSummary> {
        requireAccount()
        val raw = client.connect().data { api, token -> api.spaces(token) }
        @Suppress("SENSELESS_COMPARISON")
        if (raw == null || raw.spaces == null) throw AiException("Dữ liệu danh sách phòng không hợp lệ.")
        return raw.spaces.map(::validateSpace).distinctBy { it.id }
    }

    suspend fun createSpace(name: String, description: String = ""): SpaceSummary {
        requireAccount()
        val cleanName = name.trim()
        if (cleanName.isEmpty()) throw AiException("Nhập tên phòng.")
        val created = client.connect().data { api, token ->
            api.createSpace(token, CreateSpaceRequest(cleanName, description.trim()))
        }
        return validateSpace(created)
    }

    suspend fun joinSpace(joinCode: String): SpaceSummary {
        requireAccount()
        val code = joinCode.trim().uppercase()
        if (code.length < 4) throw AiException("Mã phòng tối thiểu 4 ký tự.")
        val joined = client.connect().data { api, token ->
            api.joinSpace(token, JoinSpaceRequest(code))
        }
        return validateSpace(joined)
    }

    suspend fun getSpace(spaceId: String): SpaceDetailResponse {
        requireAccount()
        val detail = client.connect().data { api, token -> api.spaceDetail(token, spaceId) }
        return validateSpaceDetail(detail)
    }

    suspend fun updateSpace(spaceId: String, name: String? = null, description: String? = null, isArchived: Boolean? = null): SpaceSummary {
        requireAccount()
        return client.connect().data { api, token ->
            api.updateSpace(token, spaceId, UpdateSpaceRequest(name?.trim(), description?.trim(), isArchived))
        }
    }

    suspend fun removeMember(spaceId: String, userUid: String = "me") {
        requireAccount()
        client.connect().data { api, token ->
            val res = api.removeSpaceMember(token, spaceId, userUid)
            if (!res.isSuccessful && res.code() != 404) throw HttpException(res)
        }
    }

    suspend fun createSession(spaceId: String, title: String): SessionSummary {
        requireAccount()
        val clean = title.trim()
        if (clean.isEmpty()) throw AiException("Nhập tên buổi học hoặc cuộc họp.")
        return client.connect().data { api, token ->
            api.createSession(token, spaceId, CreateSessionRequest(clean))
        }
    }

    suspend fun getSession(sessionId: String): SessionDetailResponse {
        requireAccount()
        val detail = client.connect().data { api, token -> api.sessionDetail(token, sessionId) }
        withContext(Dispatchers.IO) {
            runCatching {
                val file = sessionCacheFile(sessionId)
                file.parentFile?.mkdirs()
                file.writeText(gson.toJson(detail))
            }
        }
        return detail
    }

    /** Bản tải gần nhất của buổi (chỉ của tài khoản hiện tại), để màn hình vẫn xem được khi mất mạng. */
    suspend fun cachedSession(sessionId: String): SessionDetailResponse? = withContext(Dispatchers.IO) {
        if (auth.uid.isEmpty()) return@withContext null
        runCatching { gson.fromJson(sessionCacheFile(sessionId).readText(), SessionDetailResponse::class.java) }.getOrNull()
    }

    private fun sessionCacheFile(sessionId: String): File {
        val safe = sessionId.filter { it.isLetterOrDigit() || it == '-' }
        return File(File(sessionCacheDir, auth.uid.filter { it.isLetterOrDigit() || it == '-' || it == '_' }), "$safe.json")
    }

    suspend fun updateMaster(sessionId: String, masterMarkdown: String, review: List<com.example.notecraft.data.remote.SessionIdea>? = null, readIds: List<String>? = null, readVersions: Map<String, String>? = null): SpaceSessionDto {
        requireAccount()
        return client.connect().data { api, token ->
            api.updateSessionMaster(token, sessionId, UpdateMasterRequest(masterMarkdown, review, readIds, readVersions))
        }
    }

    suspend fun setSessionClosed(sessionId: String, isClosed: Boolean): SpaceSessionDto {
        requireAccount()
        // Máy chủ chụp lại bản đã đồng bộ khi đóng buổi: gửi các dòng chủ phòng vừa gõ lên trước.
        if (isClosed) sync.sync()
        return client.connect().data { api, token ->
            api.updateSession(token, sessionId, UpdateSessionRequest(isClosed))
        }
    }

    suspend fun notebookLinks(noteId: String) = client.connect().data { api, token ->
        api.notebookLinks(token, noteId).links
    }

    suspend fun setNotebook(
        sessionId: String,
        noteId: String?,
        previous: SessionNotebook? = null,
        visibility: String = "private",
    ): SessionNotebook? {
        requireAccount()
        val uid = auth.uid
        // Sharing always follows a successful sync. Revocation must not wait for uploads.
        if (noteId != null && (noteId != previous?.noteId || visibility != "private")) sync.sync()
        return client.connect(uid).data { api, token ->
            api.setNotebook(token, sessionId, NotebookRequest(noteId, visibility, previous?.id)).notebook
        }
    }

    suspend fun deletePost(postId: String) {
        requireAccount()
        client.connect().data { api, token ->
            val res = api.deletePost(token, postId)
            if (!res.isSuccessful && res.code() != 404) throw HttpException(res)
        }
    }

    suspend fun listComments(postId: String): List<PostCommentDto> {
        requireAccount()
        return client.connect().data { api, token -> api.postComments(token, postId) }.comments
    }

    suspend fun createComment(postId: String, content: String): PostCommentDto {
        requireAccount()
        val clean = content.trim()
        if (clean.isEmpty()) throw AiException("Nhập nội dung bình luận.")
        return client.connect().data { api, token ->
            api.createComment(token, postId, CreateCommentRequest(clean))
        }
    }

    /** Chép thẻ ghi chú về sổ cá nhân trên server rồi đồng bộ ngay để mở được trong Room. */
    suspend fun forkPost(postId: String): ForkResponse {
        requireAccount()
        val forked = client.connect().data { api, token -> api.forkPost(token, postId) }
        runCatching { sync.sync() }
        return forked
    }

    /** Chép bản tổng hợp chuẩn của buổi về sổ cá nhân rồi đồng bộ ngay. */
    suspend fun forkMaster(sessionId: String): ForkResponse {
        requireAccount()
        val forked = client.connect().data { api, token -> api.forkSessionMaster(token, sessionId) }
        runCatching { sync.sync() }
        return forked
    }

    suspend fun report(targetType: String, targetId: String, reason: String) {
        requireAccount()
        val clean = reason.trim()
        if (clean.length < 3) throw AiException("Hãy nhập lý do báo cáo (ít nhất 3 ký tự).")
        client.connect().data { api, token ->
            api.reportContent(token, CreateReportRequest(targetType, targetId, clean))
        }
    }

    /** Nén và tải một ảnh đã lưu cục bộ lên server để thành viên khác trong phòng xem được. */
    suspend fun uploadPhoto(localFile: File): String {
        requireAccount()
        return withContext(Dispatchers.IO) {
            val bytes = cloudPhoto(localFile)
            ServerPhotos(client.connect()).put(localFile.name, bytes)
            localFile.name
        }
    }

    /** Đảm bảo mọi ảnh tham chiếu trong nội dung Markdown đã được tải lên server trước khi đăng thẻ. */
    suspend fun ensurePhotosUploaded(context: Context, markdown: String) {
        requireAccount()
        val names = photoNames(listOf(markdown))
        if (names.isEmpty()) return
        withContext(Dispatchers.IO) {
            val dir = photoDirectory(context, auth.uid)
            val store = ServerPhotos(client.connect())
            for (name in names) {
                val file = dir.resolve(name)
                if (file.length() > 0L) {
                    runCatching { store.put(name, cloudPhoto(file)) }
                }
            }
        }
    }

    /** Tải ảnh từ cache cục bộ hoặc từ server (GET /api/v1/photos/:name) rồi decode an toàn. */
    suspend fun loadPhoto(context: Context, name: String): Bitmap? = withContext(Dispatchers.IO) {
        if (auth.uid.isEmpty()) return@withContext null
        val file = photoDirectory(context, auth.uid).resolve(name)
        if (file.length() == 0L) {
            val bytes = runCatching { ServerPhotos(client.connect()).get(name) }.getOrNull() ?: return@withContext null
            runCatching {
                validateJpeg(bytes)
                file.savePhoto(bytes)
            }.onFailure { return@withContext null }
        }
        decodeSampledBitmap(file, maxDim = 1440)
    }

    /** Tải một bản ghi âm cục bộ (.m4a) lên server để thành viên cùng phòng nghe được. */
    suspend fun uploadAudio(localFile: File): String {
        requireAccount()
        return withContext(Dispatchers.IO) {
            val bytes = localFile.readBytes().also(::validateM4a)
            ServerAudio(client.connect()).put(localFile.name, bytes)
            localFile.name
        }
    }

    /** Đảm bảo mọi bản ghi âm tham chiếu trong nội dung Markdown đã được tải lên server trước khi đăng thẻ. */
    suspend fun ensureAudioUploaded(context: Context, markdown: String) {
        requireAccount()
        val names = audioNames(listOf(markdown))
        if (names.isEmpty()) return
        withContext(Dispatchers.IO) {
            val dir = audioDirectory(context, auth.uid)
            val store = ServerAudio(client.connect())
            for (name in names) {
                val file = dir.resolve(name)
                if (file.length() > 0L) {
                    val bytes = runCatching { file.readBytes().also(::validateM4a) }.getOrNull() ?: continue
                    runCatching { store.put(name, bytes) }
                }
            }
        }
    }

    /** Lấy file ghi âm từ cache cục bộ hoặc tải từ server (GET /api/v1/audio/:name). */
    suspend fun loadAudioFile(context: Context, name: String): File? = withContext(Dispatchers.IO) {
        if (auth.uid.isEmpty()) return@withContext null
        val file = audioDirectory(context, auth.uid).resolve(name)
        if (file.length() == 0L) {
            val bytes = runCatching { ServerAudio(client.connect()).get(name) }.getOrNull() ?: return@withContext null
            runCatching {
                validateM4a(bytes)
                file.savePhoto(bytes)
            }.onFailure { return@withContext null }
        }
        file.takeIf { it.length() > 0L }
    }

    private fun decodeSampledBitmap(file: File, maxDim: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / sample > maxDim) sample *= 2
        opts.inJustDecodeBounds = false
        opts.inSampleSize = sample
        return BitmapFactory.decodeFile(file.path, opts)
    }

    /**
     * Gson dùng Java reflection nên có thể bỏ qua kiểu non-null của Kotlin nếu máy chủ chạy sai phiên bản.
     * Kiểm tra sớm tại đây để chuyển thành AiException dễ hiểu thay vì văng NullPointerException trên UI.
     */
    @Suppress("SENSELESS_COMPARISON")
    private fun validateSpace(space: SpaceSummary?): SpaceSummary {
        if (space == null || space.id.isNullOrBlank() || space.name == null || space.joinCode == null) {
            throw AiException("Phản hồi phòng từ máy chủ không khớp phiên bản ứng dụng. Hãy cập nhật máy chủ.")
        }
        return space.copy(
            description = space.description ?: "",
            myRole = space.myRole ?: "member",
        )
    }

    @Suppress("SENSELESS_COMPARISON")
    private fun validateSpaceDetail(detail: SpaceDetailResponse?): SpaceDetailResponse {
        if (detail == null || detail.space == null) {
            throw AiException("Phản hồi chi tiết phòng không khớp phiên bản ứng dụng. Hãy khởi động lại máy chủ mới nhất.")
        }
        return detail.copy(
            space = validateSpace(detail.space),
            myRole = detail.myRole ?: detail.space.myRole ?: "member",
            members = detail.members?.distinctBy { it.uid } ?: emptyList(),
            sessions = detail.sessions?.distinctBy { it.id } ?: emptyList(),
        )
    }

    private fun requireAccount() {
        if (auth.uid.isEmpty()) throw AiException("Hãy đăng nhập để dùng Phòng nhóm.")
    }
}
