package com.example.notecraft.data

import com.example.notecraft.data.auth.AuthRepository
import androidx.room.withTransaction
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.sync.conflictCopy
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.reminder.ReminderScheduler
import com.example.notecraft.util.NoteText
import com.example.notecraft.util.TrashPolicy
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

    fun observeNotes(userId: String, query: String, folderId: String?): Flow<List<NoteEntity>> =
        dao.observeNotes(userId, query.trim(), folderId)

    suspend fun get(id: String): NoteEntity? = dao.getById(auth.uid, id)?.takeIf { it.userId == auth.uid }

    fun observe(userId: String, id: String): Flow<NoteEntity?> = dao.observeNote(userId, id)

    fun observeTrash(uid: String) = dao.observeTrash(uid)

    suspend fun save(note: NoteEntity): NoteEntity {
        if (note.userId != auth.uid) return note
        val saved = db.withTransaction {
            val current = dao.getById(note.userId, note.id)
            // Ghi chú được chia sẻ mà chỉ đổi thư mục/ghim (của riêng mình), hoặc chỉ được xem:
            // lưu trên máy, không gửi lên máy chủ, không giữ tiêu đề/nội dung khác.
            if (current != null && current.isShared &&
                (current.readOnly || (current.title == note.title && current.content == note.content))
            ) {
                val personal = current.copy(folderId = note.folderId, pinned = note.pinned)
                dao.upsert(personal)
                return@withTransaction personal
            }
            val edited = note.copy(
                createdAt = current?.createdAt ?: note.createdAt,
                updatedAt = maxOf(System.currentTimeMillis(), (current?.updatedAt ?: 0) + 1),
                reminderAt = current?.reminderAt,
                version = current?.version ?: note.version,
                access = current?.access ?: note.access,
                sharedBy = current?.sharedBy ?: note.sharedBy,
                dirty = true,
            )
            // Một lần đồng bộ có thể đã thay nội dung (bản từ máy khác) trong khi trình soạn thảo đang mở.
            val stale = current != null && current.updatedAt != note.updatedAt &&
                (current.version != note.version || current.isDeleted)
            val result = if (stale) edited.conflictCopy() else edited
            dao.upsert(result)
            result
        }
        onChanged()
        return saved
    }

    /** Chỉ nối vào đúng phiên bản đã đối chiếu, kể cả khi đồng bộ đang chạy. */
    suspend fun appendSessionIdeas(snapshot: NoteEntity, addition: String): Boolean {
        val changed = db.withTransaction {
            val current = dao.getById(snapshot.userId, snapshot.id) ?: return@withTransaction false
            if (snapshot.userId != auth.uid || current.isDeleted || current.isPurged || current.isShared ||
                current.content != snapshot.content || addition.isBlank()) return@withTransaction false
            dao.upsert(current.copy(
                content = current.content + "\n\n" + addition,
                dirty = true,
                updatedAt = maxOf(System.currentTimeMillis(), current.updatedAt + 1),
            ))
            true
        }
        if (changed) onChanged()
        return changed
    }

    suspend fun delete(note: NoteEntity) = setTrashed(note, true)
    suspend fun restore(note: NoteEntity) = setTrashed(note, false)

    private suspend fun setTrashed(note: NoteEntity, trashed: Boolean): NoteEntity? {
        if (note.userId != auth.uid) return null
        val changed = db.withTransaction {
            val current = dao.getById(note.userId, note.id) ?: return@withTransaction null
            // Ghi chú người khác chia sẻ không vào thùng rác của mình: dùng "Rời khỏi ghi chú".
            if (current.isShared) return@withTransaction null
            if (current.isDeleted == trashed || current.isPurged || current.updatedAt != note.updatedAt) {
                return@withTransaction null
            }
            current.copy(
                isDeleted = trashed, dirty = true, reminderAt = null,
                updatedAt = maxOf(System.currentTimeMillis(), current.updatedAt + 1),
            ).also { dao.upsert(it) }
        } ?: return null
        if (trashed && auth.uid == note.userId) {
            reminders.cancel(note.id)
            db.spaceLocalDao().deleteComparisonsForNote(note.userId, note.id)
        }
        onChanged()
        return changed
    }

    /** Xóa vĩnh viễn từ thùng rác: xóa nội dung, giữ "bia mộ" đến khi máy chủ xác nhận. */
    suspend fun purge(note: NoteEntity): Boolean = purge(listOf(note)) == 1

    /** Xóa vĩnh viễn nhiều ghi chú trong một transaction; trả về số ghi chú đã xóa. */
    suspend fun purge(notes: List<NoteEntity>): Int {
        val uid = auth.uid
        val count = db.withTransaction {
            var done = 0
            var dropLocal = false
            for (note in notes) {
                if (note.userId != uid) continue
                val current = dao.getById(uid, note.id) ?: continue
                if (!current.isDeleted || current.isPurged) continue
                if (current.version == 0L) {
                    // Chưa từng lên máy chủ: chỉ cần xóa trên máy.
                    dao.upsert(current.copy(isPurged = true, dirty = false))
                    dropLocal = true
                } else {
                    dao.upsert(current.copy(isPurged = true, title = "", content = "", reminderAt = null, dirty = true))
                }
                done++
            }
            if (dropLocal) dao.dropPurged(uid)
            done
        }
        if (count > 0) onChanged()
        return count
    }

    /** Xóa vĩnh viễn ghi chú nằm trong thùng rác quá [TrashPolicy.DAYS] ngày (cả khi không có tài khoản/offline). */
    suspend fun purgeExpired(now: Long = System.currentTimeMillis()): Int {
        val expired = dao.expiredTrash(auth.uid, TrashPolicy.cutoff(now))
        return if (expired.isEmpty()) 0 else purge(expired)
    }

    /** Chuyển mọi ghi chú trong thư mục [from] sang thư mục [to] (null = không thư mục). */
    suspend fun moveFolder(from: String, to: String?): Int {
        val uid = auth.uid
        val moved = db.withTransaction {
            dao.inFolder(uid, from).onEach { current ->
                dao.upsert(current.copy(
                    folderId = to, dirty = true,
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

    suspend fun importMarkdown(fileName: String, text: String, folderId: String?): NoteEntity {
        val (title, content) = NoteText.parseImported(fileName, text)
        return save(NoteEntity(userId = auth.uid, title = title, content = content, folderId = folderId))
    }
}
