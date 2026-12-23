package com.example.notecraft.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.example.notecraft.data.auth.AuthRepository
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.local.SessionComparisonEntity
import com.example.notecraft.data.local.SpaceFolderLinkEntity
import com.example.notecraft.data.remote.AiException
import com.example.notecraft.data.remote.CreateCommentRequest
import com.example.notecraft.data.remote.NoteRoom
import com.example.notecraft.data.remote.NoteRooms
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
import com.example.notecraft.data.remote.SpaceFolderRequest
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.File

/**
 * Thao tác Phòng học / Phòng họp (Space -> Session -> Post -> Vote / Comment / Fork / Report).
 * Các thao tác này cần mạng. Riêng Fork sẽ gọi sync() ngay để bài vừa chép về xuất hiện trong Room.
 */
class SpaceRepository(
    private val db: AppDatabase,
    private val auth: AuthRepository,
    private val client: ServerClient,
    private val sync: SyncManager,
    private val sessionCacheDir: File,
) {
    private val gson = com.google.gson.Gson()
    private val localDao = db.spaceLocalDao()
    private val cacheLock = Mutex()
    private var cacheEpoch = 0L
    val isSignedIn get() = auth.uid.isNotEmpty()
    val currentUid get() = auth.uid

    fun observeFolderLinks(uid: String) = localDao.observeFolderLinks(uid)

    fun observeFolderLinkForSpace(uid: String, spaceId: String) = localDao.observeFolderLinkForSpace(uid, spaceId)

    /** Lấy thư mục cá nhân đang liên kết với phòng (tự bỏ ánh xạ cũ nếu thư mục đã bị xóa). */
    suspend fun resolveLinkedFolderId(spaceId: String, remoteHint: String? = null): String? {
        val uid = auth.uid
        if (uid.isEmpty()) return null
        val candidate = remoteHint ?: localDao.getFolderLink(uid, spaceId)?.folderId ?: return null
        val folder = db.folderDao().get(uid, candidate)
        if (folder == null || folder.isDeleted) {
            localDao.deleteFolderLink(uid, spaceId)
            return null
        }
        return folder.id
    }

    suspend fun refreshFolderLinks() {
        val uid = auth.uid
        if (uid.isEmpty()) return
        val remote = client.connect(uid).data { api, token -> api.spaceFolderLinks(token).links }
        db.withTransaction {
            localDao.clearSyncedFolderLinks(uid)
            val valid = remote.mapNotNull { link ->
                val fid = link.folderId ?: return@mapNotNull null
                SpaceFolderLinkEntity(
                    userId = uid,
                    spaceId = link.spaceId,
                    spaceName = link.spaceName.orEmpty(),
                    memberCount = link.memberCount,
                    folderId = fid,
                    pendingSync = false,
                    updatedAt = link.updatedAt ?: System.currentTimeMillis(),
                )
            }
            if (valid.isNotEmpty()) localDao.upsertFolderLinks(valid)
        }
    }

    /**
     * Liên kết (hoặc bỏ liên kết khi [folderId] == null) một thư mục cá nhân với phòng.
     * Luôn đồng bộ trước khi gắn để thư mục vừa tạo offline có mặt trên PostgreSQL.
     */
    suspend fun setSpaceFolder(
        spaceId: String,
        spaceName: String,
        memberCount: Int,
        folderId: String?,
    ) {
        requireAccount()
        val uid = auth.uid
        if (folderId != null) {
            val localFolder = db.folderDao().get(uid, folderId)
            if (localFolder == null || localFolder.isDeleted) {
                throw AiException("Thư mục không còn tồn tại.")
            }
            sync.sync()
        }
        client.connect(uid).data { api, token ->
            api.setSpaceFolder(token, spaceId, SpaceFolderRequest(folderId))
        }
        if (folderId == null) {
            localDao.deleteFolderLink(uid, spaceId)
        } else {
            localDao.upsertFolderLink(
                SpaceFolderLinkEntity(
                    userId = uid,
                    spaceId = spaceId,
                    spaceName = spaceName,
                    memberCount = memberCount,
                    folderId = folderId,
                    pendingSync = false,
                ),
            )
        }
    }

    suspend fun getCachedComparison(
        sessionId: String,
        noteId: String,
        noteHash: String,
        masterHash: String,
    ): SessionComparisonEntity? {
        val uid = auth.uid
        if (uid.isEmpty()) return null
        val entry = localDao.getComparison(uid, sessionId, noteId) ?: return null
        return entry.takeIf { it.noteHash == noteHash && it.masterHash == masterHash }
    }

    suspend fun hasStaleComparison(
        sessionId: String,
        noteId: String,
        noteHash: String,
        masterHash: String,
    ): Boolean {
        val uid = auth.uid
        if (uid.isEmpty()) return false
        val entry = localDao.getComparison(uid, sessionId, noteId) ?: return false
        return entry.noteHash != noteHash || entry.masterHash != masterHash
    }

    suspend fun saveComparison(
        owner: String,
        sessionId: String,
        noteId: String,
        noteVersion: Long,
        noteHash: String,
        masterVersion: Int,
        masterHash: String,
        matchesJson: String,
    ) {
        val uid = owner
        cacheLock.withLock {
            if (uid.isEmpty() || uid != auth.uid || !sessionCacheFile(uid, sessionId).isFile) return
            localDao.upsertComparison(
                SessionComparisonEntity(
                    userId = uid,
                    sessionId = sessionId,
                    noteId = noteId,
                    noteVersion = noteVersion,
                    noteHash = noteHash,
                    masterVersion = masterVersion,
                    masterHash = masterHash,
                    matchesJson = matchesJson,
                ),
            )
        }
    }

    suspend fun listSpaces(): List<SpaceSummary> {
        requireAccount()
        val uid = auth.uid
        val raw = client.connect(uid).data { api, token -> api.spaces(token) }
        @Suppress("SENSELESS_COMPARISON")
        if (raw == null || raw.spaces == null) throw AiException("Dữ liệu danh sách phòng không hợp lệ.")
        val spaces = raw.spaces.map(::validateSpace).distinctBy { it.id }
        db.withTransaction {
            localDao.clearSyncedFolderLinks(uid)
            val links = spaces.mapNotNull { s ->
                val fid = s.linkedFolderId?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                SpaceFolderLinkEntity(
                    userId = uid,
                    spaceId = s.id,
                    spaceName = s.name,
                    memberCount = s.memberCount,
                    folderId = fid,
                    pendingSync = false,
                    updatedAt = s.updatedAt ?: System.currentTimeMillis(),
                )
            }
            if (links.isNotEmpty()) localDao.upsertFolderLinks(links)
        }
        return spaces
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

    suspend fun previewInvite(code: String): String {
        requireAccount()
        return try {
            client.connect().data { api, token -> api.previewInvite(token, JoinSpaceRequest(code)).name }
        } catch (e: AiException) {
            // Older servers only support join. They still validate membership on confirmation.
            if ((e.cause as? retrofit2.HttpException)?.code() != 404) throw e
            "Máy chủ chưa hỗ trợ xem trước. Kiểm tra mã trước khi tham gia."
        }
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
        val uid = auth.uid
        val detail = try {
            client.connect(uid).data { api, token -> api.spaceDetail(token, spaceId) }
        } catch (e: Exception) {
            val http = (e as? HttpException) ?: (e.cause as? HttpException)
            if (http != null && (http.code() == 403 || http.code() == 404)) {
                clearSpaceCache(uid, spaceId)
            }
            throw e
        }
        val validated = validateSpaceDetail(detail)
        val fid = validated.space.linkedFolderId?.takeIf(String::isNotBlank)
        if (fid == null) {
            localDao.deleteFolderLink(uid, spaceId)
        } else {
            localDao.upsertFolderLink(
                SpaceFolderLinkEntity(
                    userId = uid,
                    spaceId = spaceId,
                    spaceName = validated.space.name,
                    memberCount = validated.members.size,
                    folderId = fid,
                    pendingSync = false,
                ),
            )
        }
        return validated
    }

    suspend fun updateSpace(spaceId: String, name: String? = null, description: String? = null, isArchived: Boolean? = null): SpaceSummary {
        requireAccount()
        return client.connect().data { api, token ->
            api.updateSpace(token, spaceId, UpdateSpaceRequest(name?.trim(), description?.trim(), isArchived))
        }
    }

    suspend fun removeMember(spaceId: String, userUid: String = "me") {
        requireAccount()
        val uid = auth.uid
        client.connect(uid).data { api, token ->
            val res = api.removeSpaceMember(token, spaceId, userUid)
            if (!res.isSuccessful && res.code() != 404) throw HttpException(res)
        }
        if (userUid == "me" || userUid == uid) {
            clearSpaceCache(uid, spaceId)
        }
    }

    private suspend fun clearSpaceCache(uid: String, spaceId: String) = withContext(Dispatchers.IO) {
        cacheLock.withLock {
            cacheEpoch++
            val dir = sessionCacheFile(uid, "index").parentFile
            val retained = purgeSpaceSnapshots(dir, spaceId, gson)
            // Room v6 stores session IDs only. Discard orphaned results if Android evicted a snapshot.
            db.withTransaction {
                localDao.deleteFolderLink(uid, spaceId)
                for (id in localDao.comparisonSessionIds(uid)) {
                    if (id !in retained) localDao.deleteComparisonsForSession(uid, id)
                }
            }
        }
    }

    suspend fun createSession(spaceId: String, title: String): SessionSummary {
        requireAccount()
        val clean = title.trim()
        if (clean.isEmpty()) throw AiException("Nhập tên buổi.")
        return client.connect().data { api, token ->
            api.createSession(token, spaceId, CreateSessionRequest(clean))
        }
    }

    suspend fun getSession(sessionId: String): SessionDetailResponse {
        requireAccount()
        val uid = auth.uid
        val epoch = cacheLock.withLock { cacheEpoch }
        val detail = try {
            client.connect(uid).data { api, token -> api.sessionDetail(token, sessionId) }
        } catch (e: Exception) {
            val http = (e as? HttpException) ?: (e.cause as? HttpException)
            if (http != null && (http.code() == 403 || http.code() == 404)) {
                cacheLock.withLock {
                    cacheEpoch++
                    localDao.deleteComparisonsForSession(uid, sessionId)
                    withContext(Dispatchers.IO) { sessionCacheFile(uid, sessionId).delete() }
                }
            }
            throw e
        }
        withContext(Dispatchers.IO) {
            cacheLock.withLock {
                if (epoch == cacheEpoch && uid == auth.uid) runCatching {
                    val file = sessionCacheFile(uid, sessionId)
                    file.parentFile?.mkdirs()
                    file.writeText(gson.toJson(detail))
                }
            }
        }
        return detail
    }

    /** Bản tải gần nhất của buổi (chỉ của tài khoản hiện tại), để màn hình vẫn xem được khi mất mạng. */
    suspend fun cachedSession(sessionId: String): SessionDetailResponse? = withContext(Dispatchers.IO) {
        if (auth.uid.isEmpty()) return@withContext null
        runCatching { gson.fromJson(sessionCacheFile(auth.uid, sessionId).readText(), SessionDetailResponse::class.java) }.getOrNull()
    }

    private fun sessionCacheFile(uid: String, sessionId: String): File {
        val safe = sessionId.filter { it.isLetterOrDigit() || it == '-' }
        return File(File(sessionCacheDir, uid.filter { it.isLetterOrDigit() || it == '-' || it == '_' }), "$safe.json")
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

    /** Tài khoản và các phòng đang có ghi chú của tài khoản đó; null = chưa đọc từ máy. */
    private val noteRooms = MutableStateFlow<Pair<String, List<NoteRoom>>?>(null)

    private fun noteRoomsFile(uid: String) =
        File(sessionCacheDir, "note-rooms-" + uid.filter { it.isLetterOrDigit() || it == '-' || it == '_' } + ".json")

    /** Ghi chú → các phòng đang có ghi chú đó. Hiện ngay bản đã lưu trên máy, kể cả khi mất mạng. */
    fun observeNoteRooms(uid: String): Flow<Map<String, List<NoteRoom>>> = noteRooms
        .onStart {
            if (noteRooms.value?.first != uid) {
                val saved = withContext(Dispatchers.IO) {
                    runCatching { gson.fromJson(noteRoomsFile(uid).readText(), NoteRooms::class.java).links }.getOrNull()
                }
                if (noteRooms.value?.first != uid) noteRooms.value = uid to saved.orEmpty()
            }
        }
        .map { current -> current?.takeIf { it.first == uid }?.second.orEmpty().groupBy { it.noteId } }

    suspend fun refreshNoteRooms() {
        val uid = auth.uid
        if (uid.isEmpty()) return
        val remote = client.connect(uid).data { api, token -> api.noteRooms(token) }
        if (uid != auth.uid) return
        noteRooms.value = uid to remote.links
        withContext(Dispatchers.IO) {
            runCatching {
                noteRoomsFile(uid).apply { parentFile?.mkdirs() }.writeText(gson.toJson(remote))
            }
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


internal fun purgeSpaceSnapshots(dir: File?, spaceId: String, gson: com.google.gson.Gson): Set<String> {
    val snapshots = dir?.listFiles { file -> file.extension == "json" }.orEmpty()
    val retained = mutableSetOf<String>()
    for (file in snapshots) {
        val room = runCatching {
            gson.fromJson(file.readText(), SessionDetailResponse::class.java).session.spaceId
        }.getOrNull()
        if (room.isNullOrBlank() || room == spaceId) file.delete()
        else retained.add(file.nameWithoutExtension)
    }
    return retained
}
