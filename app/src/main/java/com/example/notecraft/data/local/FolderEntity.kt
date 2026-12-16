package com.example.notecraft.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Thư mục người dùng tạo (để giữ thư mục rỗng và màu đã chọn). Chỉ lưu trên máy.
 * Ghi chú thuộc thư mục nào lưu ở [NoteEntity.category] và được đồng bộ như cũ,
 * nên thư mục có ghi chú vẫn hiện trên máy khác dù chưa có dòng ở bảng này.
 */
@Entity(tableName = "folders", primaryKeys = ["userId", "name"])
data class FolderEntity(
    val userId: String,
    val name: String,
    val color: Int,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Số ghi chú (chưa xóa) trong từng thư mục. */
data class FolderCount(val name: String, val count: Int)

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders WHERE userId = :userId")
    fun observe(userId: String): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE userId = :userId AND name = :name")
    suspend fun get(userId: String, name: String): FolderEntity?

    @Upsert
    suspend fun upsert(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE userId = :userId AND name = :name")
    suspend fun delete(userId: String, name: String)

    /** Đăng nhập lần đầu: chuyển thư mục của chế độ không tài khoản sang tài khoản. */
    @Query("UPDATE OR IGNORE folders SET userId = :userId WHERE userId = ''")
    suspend fun claimGuest(userId: String)

    @Query("DELETE FROM folders WHERE userId = ''")
    suspend fun clearGuest()
}
