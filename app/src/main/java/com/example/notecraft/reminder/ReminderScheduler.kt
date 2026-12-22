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
class ReminderScheduler(private val context: Context, private val dao: NoteDao, private val auth: AuthRepository) {

    private val workManager = WorkManager.getInstance(context)

    suspend fun schedule(noteId: String, times: List<Long>) {
        val uid = auth.uid
        val now = System.currentTimeMillis()
        val upcoming = times.filter { it > now }.distinct().sorted()
        if (upcoming.isEmpty()) return
        clear(uid, noteId)
        dao.setReminder(uid, noteId, upcoming.first())

        upcoming.forEachIndexed { index, at ->
            enqueue(uid, noteId, at, upcoming.getOrNull(index + 1))
        }
    }

    /** Các mốc nhắc sắp tới của ghi chú (đọc từ WorkManager), gồm cả mốc gần nhất đã lưu trong DB. */
    suspend fun upcoming(noteId: String, current: Long?): List<Long> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val infos = workManager.getWorkInfosByTag(tag(auth.uid, noteId)).get()
        val fromWork = infos.filter { it.state == androidx.work.WorkInfo.State.ENQUEUED }
            .flatMap { it.tags }.mapNotNull { t -> t.removePrefix(AT_TAG).takeIf { t.startsWith(AT_TAG) }?.toLongOrNull() }
        (fromWork + listOfNotNull(current)).filter { it > now }.distinct().sorted()
    }

    suspend fun snooze(uid: String, noteId: String, next: Long?) {
        val at = System.currentTimeMillis() + 15 * 60_000L
        if (uid != auth.uid || (next != null && at >= next)) return
        if (dao.advance(uid, noteId, next, at) == 1) enqueue(uid, noteId, at, next)
    }

    /** Wait for WorkManager persistence before acknowledging an agent decision. */
    suspend fun applyApproved(uid: String, noteId: String, times: List<Long>) =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            check(uid == auth.uid) { "Tài khoản đã thay đổi." }
            val note = dao.getById(uid, noteId)
            check(note != null && !note.isDeleted && !note.isPurged && !note.readOnly) { "Ghi chú không còn khả dụng." }
            val upcoming = (upcoming(noteId, note.reminderAt) + times).distinct().sorted()
            check(uid == auth.uid && times.all { it > System.currentTimeMillis() }) { "Lịch nhắc đã hết hạn hoặc tài khoản đã đổi." }
            val requests = upcoming.mapIndexed { i, at -> request(uid, noteId, at, upcoming.getOrNull(i + 1)) }
            workManager.enqueue(requests).result.get()
            // Remove only older jobs, never the new ones. A retry reconstructs the same set of times.
            val keep = requests.map { it.id }.toSet()
            workManager.getWorkInfosByTag(tag(uid, noteId)).get()
                .filter { it.id !in keep && !it.state.isFinished }
                .forEach { workManager.cancelWorkById(it.id).result.get() }
            dao.setReminder(uid, noteId, upcoming.first())
        }

    private fun enqueue(uid: String, noteId: String, at: Long, next: Long?) {
        workManager.enqueue(request(uid, noteId, at, next))
    }

    private fun request(uid: String, noteId: String, at: Long, next: Long?): androidx.work.OneTimeWorkRequest {
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay((at - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setInputData(
                    workDataOf(
                        ReminderWorker.KEY_NOTE_ID to noteId,
                        ReminderWorker.KEY_OWNER to uid,
                        ReminderWorker.KEY_AT to at,
                        ReminderWorker.KEY_NEXT to (next ?: 0L),
                    )
                )
                .addTag(tag(uid, noteId))
                .addTag("$AT_TAG$at") // để đọc lại lịch (WorkInfo không trả input data)
                .build()
        return request
    }

    /**
     * Đặt lại nhắc ôn theo giờ vừa đồng bộ về từ máy khác (không ghi lại DB, không đánh dấu dirty).
     * Chỉ biết mốc gần nhất; các mốc sau do máy đã đặt lịch tiếp tục gửi lên khi tới giờ.
     */
    fun restore(uid: String, noteId: String, at: Long?) {
        if (uid != auth.uid) return
        clear(uid, noteId)
        if (at != null && at > System.currentTimeMillis()) enqueue(uid, noteId, at, null)
    }

    suspend fun cancel(noteId: String) {
        val uid = auth.uid
        clear(uid, noteId)
        dao.setReminder(uid, noteId, null)
    }

    private fun clear(uid: String, noteId: String) {
        workManager.cancelAllWorkByTag(tag(uid, noteId))
        context.getSystemService(android.app.NotificationManager::class.java).cancel(noteId.hashCode())
    }

    private fun tag(uid: String, noteId: String) = "reminder_${uid}_$noteId"

    companion object {
        private const val AT_TAG = "reminder_at_"

        /** Mốc [days] ngày nữa lúc [hour] giờ. */
        fun daysFromNow(days: Long, hour: Int = 20): Long =
            LocalDate.now().plusDays(days).atTime(hour, 0)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        /** Ôn tập ngắt quãng: sau 1, 3 và 7 ngày. */
        fun spacedRepetition(hour: Int = 20, minute: Int = 0, today: LocalDate = LocalDate.now(),
                             zone: ZoneId = ZoneId.systemDefault()): List<Long> =
            listOf(1L, 3L, 7L).map { today.plusDays(it).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli() }
    }
}
