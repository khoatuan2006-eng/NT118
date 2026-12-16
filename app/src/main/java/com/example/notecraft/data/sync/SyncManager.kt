package com.example.notecraft.data.sync

import android.content.Context
import com.example.notecraft.data.remote.CloudNote
import com.example.notecraft.data.remote.NoteChange
import com.example.notecraft.data.remote.NoteCursor
import com.example.notecraft.data.remote.ServerClient
import androidx.core.content.edit
import com.example.notecraft.data.auth.AuthRepository
import androidx.room.withTransaction
import com.example.notecraft.data.local.AppDatabase
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import com.example.notecraft.data.local.NoteEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SyncState(
    val running: Boolean = false,
    val lastSyncAt: Long = 0,
    val error: String? = null,
    val photos: PhotoStatus? = null,
    val syncingPhotos: Boolean = false,
)

/** Đồng bộ theo từng tài khoản. Mọi quyết định ghi được kiểm tra lại trong transaction. */
class SyncManager(
    context: Context,
    private val db: AppDatabase,
    private val auth: AuthRepository,
    private val client: ServerClient,
) {
    private val dao = db.noteDao()
    private val backup = PhotoBackup(context.applicationContext)
    private val prefs = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(SyncState(lastSyncAt = prefs.getLong("last_${auth.uid}", 0)))
    val state: StateFlow<SyncState> = _state

    suspend fun sync(full: Boolean = true) = mutex.withLock {
        val uid = auth.uid
        if (!auth.firebaseReady || uid.isEmpty()) return@withLock

        _state.update { it.copy(running = true, error = null, syncingPhotos = false) }
        try {
            val server = client.connect(uid)
            for (pending in dao.getDirty(uid)) {
                if (uid != auth.uid) return@withLock
                val duplicate = withContext(NonCancellable) { push(server, pending) }
                if (duplicate != null && uid == auth.uid) withContext(NonCancellable) { push(server, duplicate) }
            }

            // Sau khi sửa chỉ lấy thay đổi từ mốc giờ máy chủ. Quét đầy đủ khi đồng bộ
            // thủ công/định kỳ để tương thích với thiết bị cũ chưa ghi syncedAt.
            val since = prefs.getLong("serverSeconds_$uid", 0).takeIf { !full && it > 0 }
            var cursor: NoteCursor? = null
            var checkpoint: Long? = null
            do {
                val page = server.data { api, token ->
                    api.notes(token, since, cursor?.after, cursor?.seconds, cursor?.nanos)
                }
                if (checkpoint == null) checkpoint = page.readSeconds
                if (uid != auth.uid) return@withLock
                db.withTransaction {
                    for (item in page.items) {
                        val remote = item.local(uid)
                        val local = dao.getById(uid, remote.id)
                        if (local?.dirty == true) continue
                        val merged = remote.acceptRemote(local)
                        if (merged != local) dao.upsert(merged)
                    }
                }
                cursor = page.next
            } while (cursor != null)
            if (uid != auth.uid) return@withLock
            val now = System.currentTimeMillis()
            prefs.edit {
                putLong("last_$uid", now)
                putLong("serverSeconds_$uid", checkNotNull(checkpoint))
            }
            // Commit the note checkpoint even when images are unavailable.
            _state.value = SyncState(running = true, lastSyncAt = now, syncingPhotos = true)
            val photos = try {
                withContext(Dispatchers.IO) {
                    val names = photoNames(dao.notesWithPhotos(uid))
                    backup.sync(uid, ServerPhotos(server), names) { auth.uid == uid }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                PhotoStatus(0, 0, "Không thể kiểm tra ảnh. Hãy thử lại.")
            }
            if (uid == auth.uid) _state.value = SyncState(lastSyncAt = now, photos = photos)
        } catch (e: CancellationException) {
            if (uid == auth.uid) _state.update { it.copy(running = false, syncingPhotos = false) }
            throw e
        } catch (e: Exception) {
            if (uid == auth.uid) _state.update { it.copy(running = false, error = e.message ?: "Lỗi đồng bộ") }
            throw e
        }
    }

    private suspend fun push(server: ServerClient.Session, pending: NoteEntity): NoteEntity? {
        val uid = pending.userId
        val result = server.data { api, token ->
            api.push(token, NoteChange(CloudNote(pending), pending.baseHash))
        }
        val confirmed = result.note.local(uid)
        check(confirmed.id == pending.id)
        val action = PushAction.valueOf(result.action)
        return db.withTransaction {
            val current = dao.getById(uid, pending.id) ?: return@withTransaction null
            if (current.fingerprint() != pending.fingerprint()) {
                // Giữ phần vừa gõ. Chỉ cập nhật mốc gốc nếu server đã nhận đúng bản gửi.
                if (confirmed.fingerprint() == pending.fingerprint()) {
                    dao.upsert(current.copy(baseHash = confirmed.fingerprint()))
                }
                return@withTransaction null
            }
            val duplicate = if (action == PushAction.KEEP_BOTH)
                current.conflictCopy() else null
            duplicate?.let { dao.upsert(it) }
            dao.upsert(confirmed.acceptRemote(current))
            duplicate
        }
    }

    /** Gọi khi đổi tài khoản để hiển thị đúng thời điểm đồng bộ của tài khoản mới. */
    fun refreshState() {
        _state.value = SyncState(lastSyncAt = prefs.getLong("last_${auth.uid}", 0))
    }
}
