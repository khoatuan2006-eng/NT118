package com.example.notecraft.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Ánh xạ cục bộ giữa Thư mục cá nhân và Phòng nhóm theo từng tài khoản.
 * Đồng bộ hai chiều với bảng PostgreSQL `space_folder_links`.
 */
@Entity(
    tableName = "space_folder_links",
    primaryKeys = ["userId", "spaceId"],
    indices = [Index(value = ["userId", "folderId"])],
)
data class SpaceFolderLinkEntity(
    val userId: String,
    val spaceId: String,
    val spaceName: String,
    val memberCount: Int = 0,
    val folderId: String,
    val pendingSync: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

/**
 * Bộ nhớ đệm kết quả đối chiếu giữa sổ cá nhân và bản chung của buổi.
 * Chỉ lưu cục bộ trên thiết bị, khóa chặt theo tài khoản, buổi, ghi chú và mã băm nội dung hai phía.
 */
@Entity(
    tableName = "session_comparisons",
    primaryKeys = ["userId", "sessionId", "noteId"],
)
data class SessionComparisonEntity(
    val userId: String,
    val sessionId: String,
    val noteId: String,
    val noteVersion: Long,
    val noteHash: String,
    val masterVersion: Int,
    val masterHash: String,
    val matchesJson: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Dao
interface SpaceLocalDao {
    @Query("SELECT * FROM space_folder_links WHERE userId = :userId ORDER BY updatedAt DESC")
    fun observeFolderLinks(userId: String): Flow<List<SpaceFolderLinkEntity>>

    @Query("SELECT * FROM space_folder_links WHERE userId = :userId AND spaceId = :spaceId LIMIT 1")
    fun observeFolderLinkForSpace(userId: String, spaceId: String): Flow<SpaceFolderLinkEntity?>

    @Query("SELECT * FROM space_folder_links WHERE userId = :userId")
    suspend fun getFolderLinks(userId: String): List<SpaceFolderLinkEntity>

    @Query("SELECT * FROM space_folder_links WHERE userId = :userId AND spaceId = :spaceId LIMIT 1")
    suspend fun getFolderLink(userId: String, spaceId: String): SpaceFolderLinkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolderLink(link: SpaceFolderLinkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolderLinks(links: List<SpaceFolderLinkEntity>)

    @Query("DELETE FROM space_folder_links WHERE userId = :userId AND spaceId = :spaceId")
    suspend fun deleteFolderLink(userId: String, spaceId: String)

    @Query("DELETE FROM space_folder_links WHERE userId = :userId AND folderId = :folderId")
    suspend fun deleteFolderLinksByFolder(userId: String, folderId: String)

    @Query("DELETE FROM space_folder_links WHERE userId = :userId AND pendingSync = 0")
    suspend fun clearSyncedFolderLinks(userId: String)

    @Query("SELECT * FROM session_comparisons WHERE userId = :userId AND sessionId = :sessionId AND noteId = :noteId LIMIT 1")
    suspend fun getComparison(userId: String, sessionId: String, noteId: String): SessionComparisonEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertComparison(entry: SessionComparisonEntity)

    @Query("SELECT DISTINCT sessionId FROM session_comparisons WHERE userId = :userId")
    suspend fun comparisonSessionIds(userId: String): List<String>

    @Query("DELETE FROM session_comparisons WHERE userId = :userId AND sessionId = :sessionId")
    suspend fun deleteComparisonsForSession(userId: String, sessionId: String)

    @Query("DELETE FROM session_comparisons WHERE userId = :userId AND noteId = :noteId")
    suspend fun deleteComparisonsForNote(userId: String, noteId: String)
}
