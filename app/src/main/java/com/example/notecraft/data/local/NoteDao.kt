package com.example.notecraft.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {

    /** Danh sách ghi chú: lọc theo từ khóa (tiêu đề + nội dung) và danh mục, ghim lên đầu. */
    @Query(
        """
        SELECT * FROM notes
        WHERE userId = :userId AND isDeleted = 0
          AND (:category IS NULL OR category = :category)
          AND (:query = '' OR title LIKE '%' || :query || '%' OR content LIKE '%' || :query || '%')
        ORDER BY pinned DESC, updatedAt DESC
        """
    )
    fun observeNotes(userId: String, query: String, category: String?): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE userId = :userId AND isDeleted = 1 ORDER BY updatedAt DESC")
    fun observeTrash(userId: String): Flow<List<NoteEntity>>

    @Query(
        """
        SELECT DISTINCT category FROM notes
        WHERE userId = :userId AND isDeleted = 0 AND category != ''
        ORDER BY category COLLATE NOCASE
        """
    )
    fun observeCategories(userId: String): Flow<List<String>>

    @Query("SELECT * FROM notes WHERE userId = :userId AND id = :id")
    suspend fun getById(userId: String, id: String): NoteEntity?

    @Upsert
    suspend fun upsert(note: NoteEntity)

    @Query("SELECT * FROM notes WHERE userId = :userId AND dirty = 1")
    suspend fun getDirty(userId: String): List<NoteEntity>

    @Query("SELECT content FROM notes WHERE userId = :userId AND content LIKE '%](photos/%'")
    suspend fun notesWithPhotos(userId: String): List<String>

    @Query("SELECT COUNT(*) FROM notes WHERE userId = :userId AND dirty = 1")
    fun pendingCount(userId: String): Flow<Int>

    /** Đăng nhập lần đầu: chuyển ghi chú của chế độ không tài khoản sang tài khoản. */
    @Query("UPDATE notes SET userId = :userId, dirty = 1 WHERE userId = ''")
    suspend fun claimGuestNotes(userId: String)

    @Query("UPDATE notes SET reminderAt = :at WHERE userId = :userId AND id = :id")
    suspend fun setReminder(userId: String, id: String, at: Long?)
}
