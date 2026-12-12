package com.example.notecraft.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.ColumnInfo
import java.util.UUID

/**
 * Một ghi chú. [content] là Markdown, công thức viết trong cặp $$...$$.
 *
 * - [userId] rỗng: ghi chú của chế độ không tài khoản.
 * - [isDeleted]: xóa mềm, để lần đồng bộ sau báo cho Firestore biết.
 * - [dirty]: có thay đổi chưa đẩy lên Firestore.
 * - [reminderAt]: lần nhắc ôn tập sắp tới (chỉ lưu trên máy).
 */
@Entity(tableName = "notes", primaryKeys = ["id", "userId"], indices = [Index("userId"), Index("updatedAt")])
data class NoteEntity(
    val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val category: String = "",
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val isDeleted: Boolean = false,
    val dirty: Boolean = true,
    // Dấu vân tay của nội dung đã xác nhận trên Firestore, độc lập với đồng hồ máy.
    @ColumnInfo(defaultValue = "''") val baseHash: String = "",
    val reminderAt: Long? = null,
)
