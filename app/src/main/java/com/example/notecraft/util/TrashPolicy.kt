package com.example.notecraft.util

/**
 * Ghi chú trong Thùng rác tự xóa vĩnh viễn sau [DAYS] ngày, khớp `TRASH_DAYS` của máy chủ.
 * Mốc tính là [com.example.notecraft.data.local.NoteEntity.updatedAt] của ghi chú đã xóa:
 * chuyển vào thùng rác đặt lại updatedAt, và ghi chú trong thùng rác không sửa được.
 */
object TrashPolicy {
    const val DAYS = 30
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** Ghi chú chuyển vào thùng rác trước mốc này đã quá hạn. */
    fun cutoff(now: Long): Long = now - DAYS * DAY_MS

    /** Số ngày còn lại trước khi tự xóa, làm tròn lên; 0 = sẽ xóa ở lần dọn kế tiếp. */
    fun daysLeft(trashedAt: Long, now: Long): Int {
        val left = trashedAt + DAYS * DAY_MS - now
        return if (left <= 0) 0 else ((left + DAY_MS - 1) / DAY_MS).toInt()
    }

    fun daysLeftLabel(trashedAt: Long, now: Long): String = when (val d = daysLeft(trashedAt, now)) {
        0 -> "Sắp tự xóa"
        1 -> "Tự xóa trong 1 ngày"
        else -> "Tự xóa sau $d ngày"
    }
}
