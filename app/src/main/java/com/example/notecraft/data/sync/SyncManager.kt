package com.example.notecraft.data.sync

import android.content.Context
import androidx.core.content.edit
import androidx.room.withTransaction
import com.example.notecraft.data.auth.AuthRepository
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.ServerClient
import com.example.notecraft.data.remote.SyncRequest
import com.example.notecraft.data.remote.SyncResponse
import com.example.notecraft.reminder.ReminderScheduler
import com.example.notecraft.util.NetworkStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class SyncState(
    val running: Boolean = false,
    val lastSyncAt: Long = 0,
    val error: String? = null,
    val photos: PhotoStatus? = null,
    val syncingPhotos: Boolean = false,
    val audio: PhotoStatus? = null,
)

/**
 * Lần đồng bộ đầu tiên của tài khoản trên máy này còn đang chạy (hoặc chờ tới lượt) và có thể xong được:
 * lúc này danh sách trống chưa có nghĩa là chưa có ghi chú. Lỗi hoặc mất mạng thì không chờ nữa.
 */
internal fun isFirstSync(state: SyncState, pending: Boolean, online: Boolean) =
    state.lastSyncAt == 0L && state.error == null && (state.running || (pending && online))

/**
 * Đồng bộ qua POST /api/v1/sync: mỗi lượt gửi tối đa 100 dòng dirty (thư mục trước, ghi chú sau)
 * và nhận lại mọi thay đổi có server_seq > cursor. Lặp đến khi hết dòng dirty và hết trang.
 */
class SyncManager(
    private val context: Context,
    private val db: AppDatabase,
    private val auth: AuthRepository,
    private val client: ServerClient,
    private val reminders: ReminderScheduler,
) {
    private val noteDao = db.noteDao()
    private val folderDao = db.folderDao()
    private val backup = PhotoBackup(context.applicationContext)
    private val audioBackup = AudioBackup(context.applicationContext)
    private val prefs = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(SyncState(lastSyncAt = prefs.getLong("last_${auth.uid}", 0)))
    val state: StateFlow<SyncState> = _state

    /** true khi đang tải ghi chú về máy lần đầu, xem [isFirstSync]. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val firstSync: Flow<Boolean> = auth.user.map { it?.uid }.distinctUntilChanged().flatMapLatest { uid ->
        if (uid == null) flowOf(false)
        else combine(
            state,
            SyncWorker.pending(context),
            NetworkStatus.changes(context).onStart { emit(NetworkStatus.isOnline(context)) },
            ::isFirstSync,
        ).distinctUntilChanged()
    }

    @Suppress("UNUSED_PARAMETER")
    suspend fun sync(full: Boolean = true) = mutex.withLock {
        val uid = auth.uid
        if (uid.isEmpty()) return@withLock

        _state.update { it.copy(running = true, error = null, syncingPhotos = false) }
        try {
            val server = client.connect(uid)
            var rounds = 0
            do {
                if (uid != auth.uid) return@withLock
                val folders = folderDao.getDirty(uid).take(BATCH)
                val notes = noteDao.getDirty(uid).take(BATCH - folders.size)
                val changes = folders.map { it.toChange() } + notes.map { it.toChange() }
                val since = prefs.getLong("cursor_$uid", 0)
                val response = server.data { api, token -> api.sync(token, SyncRequest(since, changes)) }
                if (uid != auth.uid) return@withLock
                val reminderChanges = apply(uid, response, folders.associateBy { it.id }, notes.associateBy { it.id })
                prefs.edit { putLong("cursor_$uid", response.cursor) }
                reminderChanges.forEach { (id, at) -> reminders.restore(uid, id, at) }
                val more = response.hasMore || changes.size == BATCH
            } while (more && ++rounds < MAX_ROUNDS)

            val now = System.currentTimeMillis()
            prefs.edit { putLong("last_$uid", now) }
            _state.value = SyncState(running = true, lastSyncAt = now, syncingPhotos = true)
            val photos = try {
                withContext(Dispatchers.IO) {
                    val names = photoNames(noteDao.notesWithPhotos(uid))
                    backup.sync(uid, ServerPhotos(server), names) { auth.uid == uid }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                PhotoStatus(0, 0, "Không thể kiểm tra ảnh. Hãy thử lại.")
            }
            val audio = try {
                withContext(Dispatchers.IO) {
                    val names = audioNames(noteDao.notesWithAudio(uid))
                    audioBackup.sync(uid, ServerAudio(server), names) { auth.uid == uid }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                PhotoStatus(0, 0, "Không thể kiểm tra ghi âm. Hãy thử lại.")
            }
            if (uid == auth.uid) _state.value = SyncState(lastSyncAt = now, photos = photos, audio = audio)
        } catch (e: CancellationException) {
            if (uid == auth.uid) _state.update { it.copy(running = false, syncingPhotos = false) }
            throw e
        } catch (e: Exception) {
            if (uid == auth.uid) _state.update { it.copy(running = false, error = e.message ?: "Lỗi đồng bộ") }
            throw e
        }
    }

    /** Ghi kết quả vào Room trong một transaction. Trả về các nhắc ôn cần đặt lại (id → giờ). */
    private suspend fun apply(
        uid: String,
        response: SyncResponse,
        sentFolders: Map<String, com.example.notecraft.data.local.FolderEntity>,
        sentNotes: Map<String, com.example.notecraft.data.local.NoteEntity>,
    ): Map<String, Long?> = db.withTransaction {
        for (result in response.results) {
            if (result.kind == "folder") {
                val sent = sentFolders[result.id] ?: continue
                sent.afterPush(folderDao.get(uid, result.id), result.version)?.let { folderDao.upsert(it) }
            } else {
                val sent = sentNotes[result.id] ?: continue
                val current = noteDao.getById(uid, result.id)
                // Bị thu hồi quyền trong lúc còn sửa dở: giữ phần sửa thành ghi chú của mình.
                if (result.reason == "NO_ACCESS" && current?.access == NoteEntity.ACCESS_EDIT) {
                    noteDao.upsert(current.keepAsOwnCopy())
                }
                val next = sent.afterPush(current, result.status, result.version)
                if (next == null) noteDao.upsert(sent.copy(isPurged = true, dirty = false)) else noteDao.upsert(next)
            }
        }
        val reminderChanges = mutableMapOf<String, Long?>()
        for (item in response.pulled) {
            if (item.kind == "folder") {
                val local = folderDao.get(uid, item.id)
                if (local?.dirty == true) continue // sửa trên máy chưa gửi: giữ, lần sau gửi đè
                folderDao.upsert(item.toFolder(uid))
            } else {
                val local = noteDao.getById(uid, item.id)
                if (item.access == NoteEntity.ACCESS_NONE) {
                    // Không còn được xem ghi chú này (bị thu hồi, đã rời đi, hoặc chủ đã xóa).
                    if (local == null || !local.isShared) continue
                    if (local.dirty && local.access == NoteEntity.ACCESS_EDIT) noteDao.upsert(local.keepAsOwnCopy())
                    noteDao.remove(uid, item.id)
                    if (local.reminderAt != null) reminderChanges[item.id] = null
                    continue
                }
                if (local?.dirty == true) continue
                val remote = item.toNote(uid).keepPersonal(local)
                noteDao.upsert(remote)
                if (local?.reminderAt != remote.reminderAt || (remote.isDeleted && local?.reminderAt != null)) {
                    reminderChanges[remote.id] = remote.reminderAt.takeIf { !remote.isDeleted }
                }
            }
        }
        noteDao.dropPurged(uid)
        folderDao.dropDeleted(uid)
        reminderChanges
    }

    /** Gọi khi đổi tài khoản để hiển thị đúng thời điểm đồng bộ của tài khoản mới. */
    fun refreshState() {
        _state.value = SyncState(lastSyncAt = prefs.getLong("last_${auth.uid}", 0))
    }

    private companion object {
        const val BATCH = 100
        const val MAX_ROUNDS = 50
    }
}
