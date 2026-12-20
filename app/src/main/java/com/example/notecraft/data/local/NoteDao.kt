package com.example.notecraft.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Một trang của widget ôn tập. [upcoming] = tổng số ghi chú đang có lịch ôn của tài khoản. */
data class StudyItem(val id: String, val title: String, val reminderAt: Long?, val upcoming: Int = 0)

/** Giá trị bộ lọc thư mục để xem các ghi chú người khác chia sẻ (không phải id thư mục). */
const val SHARED_FILTER = "@shared"

@Dao
interface NoteDao {
    @Query("""SELECT id, title, reminderAt,
        (SELECT COUNT(*) FROM notes WHERE userId = :uid AND isDeleted = 0 AND reminderAt IS NOT NULL) AS upcoming
        FROM notes
        WHERE userId = :uid AND isDeleted = 0 AND (reminderAt IS NOT NULL OR pinned = 1)
        ORDER BY reminderAt IS NULL, reminderAt, updatedAt DESC, id LIMIT :limit""")
    fun studyItems(uid: String, limit: Int = 8): Flow<List<StudyItem>>

    /** Nhắc ôn chuyển sang mốc kế tiếp (hoặc báo lại). Đánh dấu dirty để máy khác cũng thấy. */
    @Query("""UPDATE notes SET reminderAt = :next, dirty = 1 WHERE userId = :uid AND id = :id
        AND isDeleted = 0 AND reminderAt IS :expected""")
    suspend fun advance(uid: String, id: String, expected: Long?, next: Long?): Int

    @Query("SELECT reminderAt FROM notes WHERE userId = :uid AND id = :id AND isDeleted = 0")
    fun reminder(uid: String, id: String): Flow<Long?>

    /** Theo dõi một ghi chú (kể cả cờ dirty) để giao diện biết đã đồng bộ hay chưa. */
    @Query("SELECT * FROM notes WHERE userId = :uid AND id = :id")
    fun observeNote(uid: String, id: String): Flow<NoteEntity?>

    /**
     * Danh sách ghi chú: lọc theo từ khóa (tiêu đề + nội dung) và thư mục (id), ghim lên đầu.
     * [folderId] = [SHARED_FILTER]: chỉ ghi chú người khác chia sẻ.
     */
    @Query(
        """
        SELECT * FROM notes
        WHERE userId = :userId AND isDeleted = 0
          AND (:folderId IS NULL OR folderId = :folderId OR (:folderId = '$SHARED_FILTER' AND access != 'owner'))
          AND (:query = '' OR title LIKE '%' || :query || '%' OR content LIKE '%' || :query || '%')
        ORDER BY pinned DESC, updatedAt DESC
        """
    )
    fun observeNotes(userId: String, query: String, folderId: String?): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE userId = :userId AND isDeleted = 1 AND isPurged = 0 ORDER BY updatedAt DESC")
    fun observeTrash(userId: String): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE userId = :userId AND isDeleted = 1 AND isPurged = 0 AND updatedAt < :cutoff")
    suspend fun expiredTrash(userId: String, cutoff: Long): List<NoteEntity>

    @Query("""SELECT folderId, COUNT(*) AS count FROM notes
        WHERE userId = :userId AND isDeleted = 0 AND folderId IS NOT NULL GROUP BY folderId""")
    fun folderCounts(userId: String): Flow<List<FolderCount>>

    @Query("SELECT COUNT(*) FROM notes WHERE userId = :userId AND isDeleted = 0")
    fun countNotes(userId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM notes WHERE userId = :userId AND isDeleted = 0 AND access != 'owner'")
    fun countShared(userId: String): Flow<Int>

    /** Bỏ hẳn một ghi chú khỏi máy (ghi chú được chia sẻ mà mình không còn quyền xem). */
    @Query("DELETE FROM notes WHERE userId = :userId AND id = :id")
    suspend fun remove(userId: String, id: String)

    @Query("SELECT * FROM notes WHERE userId = :userId AND folderId = :folderId")
    suspend fun inFolder(userId: String, folderId: String): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE userId = :userId AND id = :id")
    suspend fun getById(userId: String, id: String): NoteEntity?

    @Upsert
    suspend fun upsert(note: NoteEntity)

    @Query("SELECT * FROM notes WHERE userId = :userId AND dirty = 1")
    suspend fun getDirty(userId: String): List<NoteEntity>

    @Query("SELECT content FROM notes WHERE userId = :userId AND isPurged = 0 AND content LIKE '%](photos/%'")
    suspend fun notesWithPhotos(userId: String): List<String>

    @Query("SELECT content FROM notes WHERE userId = :userId AND isPurged = 0 AND content LIKE '%](audio/%'")
    suspend fun notesWithAudio(userId: String): List<String>

    @Query("SELECT COUNT(*) FROM notes WHERE userId = :userId AND dirty = 1")
    fun pendingCount(userId: String): Flow<Int>

    /** Đăng nhập: chuyển ghi chú của chế độ không tài khoản sang tài khoản, sẽ gửi lên như ghi chú mới. */
    @Query("UPDATE OR IGNORE notes SET userId = :userId, dirty = 1, version = 0 WHERE userId = ''")
    suspend fun claimGuestNotes(userId: String)

    @Query("DELETE FROM notes WHERE userId = ''")
    suspend fun clearGuest()

    /** Ghi chú đã xóa vĩnh viễn và server đã xác nhận: bỏ hẳn khỏi máy. */
    @Query("DELETE FROM notes WHERE userId = :userId AND isPurged = 1 AND dirty = 0")
    suspend fun dropPurged(userId: String)

    @Query("UPDATE notes SET reminderAt = :at, dirty = 1 WHERE userId = :userId AND id = :id")
    suspend fun setReminder(userId: String, id: String, at: Long?)
}
