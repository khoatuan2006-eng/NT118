package com.example.notecraft.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import java.util.UUID

/**
 * Một ghi chú. [content] là Markdown, công thức viết trong cặp $$...$$.
 *
 * - [userId] rỗng: ghi chú của chế độ không tài khoản.
 * - [folderId]: id thư mục ([FolderEntity.id]), null = không thư mục.
 * - [isDeleted]: trong thùng rác. [isPurged]: đã xóa vĩnh viễn, chỉ còn "bia mộ" chờ báo cho server.
 * - [dirty]: có thay đổi chưa gửi lên server.
 * - [version]: version server đã xác nhận lần gần nhất (0 = chưa từng lên server).
 * - [reminderAt]: lần nhắc ôn tập sắp tới, đồng bộ giữa các máy.
 * - [access]: "owner" = ghi chú của mình; "edit"/"view" = người khác chia sẻ, được sửa/chỉ xem.
 *   Với ghi chú được chia sẻ, thư mục, ghim và nhắc ôn chỉ lưu trên máy này.
 * - [sharedBy]: tên người chia sẻ (chỉ có khi [access] khác "owner").
 */
@Entity(
    tableName = "notes",
    primaryKeys = ["id", "userId"],
    indices = [Index("userId"), Index("updatedAt"), Index("folderId")],
)
data class NoteEntity(
    val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val folderId: String? = null,
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val isDeleted: Boolean = false,
    val isPurged: Boolean = false,
    val dirty: Boolean = true,
    val version: Long = 0,
    val reminderAt: Long? = null,
    @ColumnInfo(defaultValue = ACCESS_OWNER) val access: String = ACCESS_OWNER,
    val sharedBy: String? = null,
) {
    /** Ghi chú người khác chia sẻ cho mình. */
    val isShared get() = access != ACCESS_OWNER

    /** Chỉ được xem: không sửa tiêu đề, nội dung. */
    val readOnly get() = access == ACCESS_VIEW

    companion object {
        const val ACCESS_OWNER = "owner"
        const val ACCESS_EDIT = "edit"
        const val ACCESS_VIEW = "view"
        const val ACCESS_NONE = "none"
    }
}
