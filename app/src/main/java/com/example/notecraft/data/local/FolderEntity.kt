package com.example.notecraft.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/**
 * Thư mục. [id] là UUID do app sinh và không bao giờ đổi; [name] chỉ để hiển thị.
 * [colorHex] dạng "#RRGGBB" như server, null = màu mặc định theo id.
 * Không có thư mục con (server có cột parent_id nhưng app luôn để trống).
 */
@Entity(tableName = "folders", primaryKeys = ["id", "userId"])
data class FolderEntity(
    val id: String = UUID.randomUUID().toString(),
    val userId: String,
    val name: String,
    val colorHex: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val isDeleted: Boolean = false,
    val dirty: Boolean = true,
    val version: Long = 0,
)

/** Số ghi chú (chưa xóa) trong từng thư mục. */
data class FolderCount(val folderId: String, val count: Int)

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders WHERE userId = :userId AND isDeleted = 0")
    fun observe(userId: String): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE userId = :userId AND id = :id")
    suspend fun get(userId: String, id: String): FolderEntity?

    @Query("SELECT * FROM folders WHERE userId = :userId AND isDeleted = 0 AND name = :name COLLATE NOCASE LIMIT 1")
    suspend fun byName(userId: String, name: String): FolderEntity?

    @Upsert
    suspend fun upsert(folder: FolderEntity)

    @Query("SELECT * FROM folders WHERE userId = :userId AND dirty = 1")
    suspend fun getDirty(userId: String): List<FolderEntity>

    /** Đăng nhập: chuyển thư mục của chế độ không tài khoản sang tài khoản. */
    @Query("UPDATE OR IGNORE folders SET userId = :userId, dirty = 1, version = 0 WHERE userId = ''")
    suspend fun claimGuest(userId: String)

    @Query("DELETE FROM folders WHERE userId = ''")
    suspend fun clearGuest()

    /** Thư mục đã xóa và server đã biết: bỏ hẳn khỏi máy. */
    @Query("DELETE FROM folders WHERE userId = :userId AND isDeleted = 1 AND dirty = 0")
    suspend fun dropDeleted(userId: String)
}
