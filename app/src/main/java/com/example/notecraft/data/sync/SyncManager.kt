package com.example.notecraft.data.sync

import android.content.Context
import androidx.core.content.edit
import com.example.notecraft.data.auth.AuthRepository
import androidx.room.withTransaction
import com.example.notecraft.data.local.AppDatabase
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.FieldValue
import com.google.firebase.Timestamp
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import com.example.notecraft.data.local.NoteEntity
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

data class SyncState(
    val running: Boolean = false,
    val lastSyncAt: Long = 0,
    val error: String? = null,
)

/** Đồng bộ theo từng tài khoản. Mọi quyết định ghi được kiểm tra lại trong transaction. */
class SyncManager(
    context: Context,
    private val db: AppDatabase,
    private val auth: AuthRepository,
) {
    private val dao = db.noteDao()
    private val prefs = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(SyncState(lastSyncAt = prefs.getLong("last_${auth.uid}", 0)))
    val state: StateFlow<SyncState> = _state

    suspend fun sync(full: Boolean = true) = mutex.withLock {
        val uid = auth.uid
        if (!auth.firebaseReady || uid.isEmpty()) return@withLock

        _state.update { it.copy(running = true, error = null) }
        try {
            val notes = FirebaseFirestore.getInstance().collection("users").document(uid).collection("notes")
            for (pending in dao.getDirty(uid)) {
                if (uid != auth.uid) return@withLock
                val duplicate = withContext(NonCancellable) { push(notes, pending) }
                if (duplicate != null && uid == auth.uid) withContext(NonCancellable) { push(notes, duplicate) }
            }

            // Sau khi sửa chỉ lấy thay đổi từ mốc giờ máy chủ. Quét đầy đủ khi đồng bộ
            // thủ công/định kỳ để tương thích với thiết bị cũ chưa ghi syncedAt.
            val since = prefs.getLong("serverSeconds_$uid", 0)
            val query = if (full || since == 0L) notes else
                notes.whereGreaterThanOrEqualTo("syncedAt", Timestamp(since, 0))
            val snapshot = query.get(Source.SERVER).await()
            val newest = snapshot.documents.mapNotNull { it.getTimestamp("syncedAt")?.seconds }.maxOrNull()
            if (uid != auth.uid) return@withLock
            db.withTransaction {
                for (doc in snapshot.documents) {
                    val remote = doc.toNote(uid) ?: error("Ghi chú trên cloud thiếu thời gian cập nhật")
                    val local = dao.getById(uid, remote.id)
                    if (local?.dirty == true) continue
                    val merged = remote.acceptRemote(local)
                    if (merged != local) dao.upsert(merged)
                }
            }
            if (uid != auth.uid) return@withLock
            val now = System.currentTimeMillis()
            prefs.edit {
                putLong("last_$uid", now)
                if (newest != null) putLong("serverSeconds_$uid", maxOf(since, newest))
            }
            _state.value = SyncState(lastSyncAt = now)
        } catch (e: CancellationException) {
            if (uid == auth.uid) _state.update { it.copy(running = false) }
            throw e
        } catch (e: Exception) {
            if (uid == auth.uid) _state.update { it.copy(running = false, error = e.message ?: "Lỗi đồng bộ") }
            throw e
        }
    }

    private suspend fun push(notes: CollectionReference, pending: NoteEntity): NoteEntity? {
        val ref = notes.document(pending.id)
        val uid = pending.userId
        val confirmed = notes.firestore.runTransaction { tx ->
            check(auth.uid == uid)
            val doc = tx.get(ref)
            val remote = if (doc.exists()) requireNotNull(doc.toNote(uid)) else null
            if (decidePush(pending, remote) == PushAction.WRITE) {
                tx.set(ref, pending.toMap())
                pending
            } else requireNotNull(remote)
        }.await()

        return db.withTransaction {
            val current = dao.getById(uid, pending.id) ?: return@withTransaction null
            if (current.fingerprint() != pending.fingerprint()) {
                // Giữ phần vừa gõ. Chỉ cập nhật mốc gốc nếu server đã nhận đúng bản gửi.
                if (confirmed.fingerprint() == pending.fingerprint()) {
                    dao.upsert(current.copy(baseHash = confirmed.fingerprint()))
                }
                return@withTransaction null
            }
            val duplicate = if (decidePush(pending, confirmed) == PushAction.KEEP_BOTH)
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

    private fun NoteEntity.toMap(): Map<String, Any> = mapOf(
        "syncedAt" to FieldValue.serverTimestamp(),
        "title" to title,
        "content" to content,
        "category" to category,
        "pinned" to pinned,
        "createdAt" to createdAt,
        "updatedAt" to updatedAt,
        "isDeleted" to isDeleted,
    )

    private fun DocumentSnapshot.toNote(uid: String): NoteEntity? {
        val updatedAt = getLong("updatedAt") ?: return null
        return NoteEntity(
            id = id,
            userId = uid,
            title = getString("title") ?: "",
            content = getString("content") ?: "",
            category = getString("category") ?: "",
            pinned = getBoolean("pinned") ?: false,
            createdAt = getLong("createdAt") ?: updatedAt,
            updatedAt = updatedAt,
            isDeleted = getBoolean("isDeleted") ?: false,
            dirty = false,
        )
    }
}
