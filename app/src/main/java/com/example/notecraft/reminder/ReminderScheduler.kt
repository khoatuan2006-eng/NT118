package com.example.notecraft.reminder

import android.content.Context
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.notecraft.data.local.NoteDao
import com.example.notecraft.data.auth.AuthRepository
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Đặt lịch nhắc ôn tập cho một ghi chú bằng WorkManager.
 * Mỗi mốc thời gian là một OneTimeWork gắn tag "reminder_<id>" để hủy cùng lúc.
 * WorkManager tự khôi phục lịch sau khi khởi động lại máy.
 */
class ReminderScheduler(context: Context, private val dao: NoteDao, private val auth: AuthRepository) {

    private val workManager = WorkManager.getInstance(context)

    suspend fun schedule(noteId: String, times: List<Long>) {
        val uid = auth.uid
        workManager.cancelAllWorkByTag(tag(uid, noteId))
        val now = System.currentTimeMillis()
        val upcoming = times.filter { it > now }.sorted()

        upcoming.forEachIndexed { index, at ->
            val request = OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(at - now, TimeUnit.MILLISECONDS)
                .setInputData(
                    workDataOf(
                        ReminderWorker.KEY_NOTE_ID to noteId,
                        ReminderWorker.KEY_OWNER to uid,
                        ReminderWorker.KEY_NEXT to (upcoming.getOrNull(index + 1) ?: 0L),
                    )
                )
                .addTag(tag(uid, noteId))
                .build()
            workManager.enqueue(request)
        }
        dao.setReminder(uid, noteId, upcoming.firstOrNull())
    }

    suspend fun cancel(noteId: String) {
        val uid = auth.uid
        workManager.cancelAllWorkByTag(tag(uid, noteId))
        dao.setReminder(uid, noteId, null)
    }

    private fun tag(uid: String, noteId: String) = "reminder_${uid}_$noteId"

    companion object {
        /** Mốc [days] ngày nữa lúc [hour] giờ. */
        fun daysFromNow(days: Long, hour: Int = 20): Long =
            LocalDate.now().plusDays(days).atTime(hour, 0)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        /** Ôn tập ngắt quãng: sau 1, 3 và 7 ngày. */
        fun spacedRepetition(): List<Long> = listOf(1L, 3L, 7L).map { daysFromNow(it) }
    }
}
