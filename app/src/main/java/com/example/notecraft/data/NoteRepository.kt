package com.example.notecraft.data

import com.example.notecraft.data.auth.AuthRepository
import androidx.room.withTransaction
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.sync.conflictCopy
import com.example.notecraft.data.sync.fingerprint
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.reminder.ReminderScheduler
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/**
 * Nơi duy nhất ViewModel lấy/ghi ghi chú (Repository pattern).
 * Room là nguồn dữ liệu chính; mỗi lần ghi xong gọi [onChanged] để hẹn đồng bộ.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NoteRepository(
    private val db: AppDatabase,
    private val auth: AuthRepository,
    private val reminders: ReminderScheduler,
    private val onChanged: () -> Unit,
) {
    private val dao = db.noteDao()

    /** uid đang dùng, "" ở chế độ không tài khoản. */
    val userId: Flow<String> = auth.user.map { it?.uid ?: "" }.distinctUntilChanged()

    fun observeNotes(userId: String, query: String, category: String?): Flow<List<NoteEntity>> =
        dao.observeNotes(userId, query.trim(), category)

    fun observeCategories(): Flow<List<String>> = userId.flatMapLatest { dao.observeCategories(it) }

    suspend fun get(id: String): NoteEntity? = dao.getById(auth.uid, id)?.takeIf { it.userId == auth.uid }

    fun observeTrash(uid: String) = dao.observeTrash(uid)

    suspend fun save(note: NoteEntity): NoteEntity {
        if (note.userId != auth.uid) return note
        val saved = db.withTransaction {
            val current = dao.getById(note.userId, note.id)
            val edited = note.copy(
                createdAt = current?.createdAt ?: note.createdAt,
                updatedAt = maxOf(System.currentTimeMillis(), (current?.updatedAt ?: 0) + 1),
                reminderAt = current?.reminderAt,
                baseHash = when {
                    current == null -> note.baseHash
                    current.baseHash.isEmpty() && !current.dirty -> current.fingerprint()
                    else -> current.baseHash
                },
                dirty = true,
            )
            // Một lần đồng bộ có thể đã thay nội dung trong khi trình soạn thảo đang mở.
            val stale = current != null && current.updatedAt != note.updatedAt &&
                (current.baseHash != note.baseHash || current.isDeleted)
            val result = if (stale) edited.conflictCopy() else edited
            dao.upsert(result)
            result
        }
        onChanged()
        return saved
    }

    suspend fun delete(note: NoteEntity) = setTrashed(note, true)
    suspend fun restore(note: NoteEntity) = setTrashed(note, false)

    private suspend fun setTrashed(note: NoteEntity, trashed: Boolean): NoteEntity? {
        if (note.userId != auth.uid) return null
        val changed = db.withTransaction {
            val current = dao.getById(note.userId, note.id) ?: return@withTransaction null
            if (current.isDeleted == trashed || current.fingerprint() != note.fingerprint()) {
                return@withTransaction null
            }
            current.copy(
                isDeleted = trashed, dirty = true, reminderAt = null,
                baseHash = if (!current.dirty) current.fingerprint() else current.baseHash,
                updatedAt = maxOf(System.currentTimeMillis(), current.updatedAt + 1),
            ).also { dao.upsert(it) }
        } ?: return null
        if (trashed && auth.uid == note.userId) reminders.cancel(note.id)
        onChanged()
        return changed
    }

    /**
     * Chuyển mọi ghi chú (chưa xóa) từ thư mục [from] sang [to] ("" = không thư mục).
     * Đánh dấu dirty như khi sửa để lần đồng bộ sau đẩy thay đổi lên server.
     */
    suspend fun moveFolder(from: String, to: String): Int {
        val uid = auth.uid
        val moved = db.withTransaction {
            dao.inCategory(uid, from).onEach { current ->
                dao.upsert(current.copy(
                    category = to, dirty = true,
                    baseHash = if (!current.dirty) current.fingerprint() else current.baseHash,
                    updatedAt = maxOf(System.currentTimeMillis(), current.updatedAt + 1),
                ))
            }.size
        }
        if (moved > 0) onChanged()
        return moved
    }

    suspend fun setPinned(note: NoteEntity, pinned: Boolean) {
        save(note.copy(pinned = pinned))
    }

    suspend fun importMarkdown(fileName: String, text: String): NoteEntity {
        val (title, content) = NoteText.parseImported(fileName, text)
        return save(NoteEntity(userId = auth.uid, title = title, content = content, category = "Đã nhập"))
    }
}
