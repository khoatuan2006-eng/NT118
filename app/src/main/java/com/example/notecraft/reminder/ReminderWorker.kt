package com.example.notecraft.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.notecraft.MainActivity
import com.example.notecraft.NoteCraftApp
import com.example.notecraft.R
import com.example.notecraft.util.NoteText

/** Đến giờ thì hiện thông báo; bấm vào thông báo mở đúng ghi chú cần ôn. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val noteId = inputData.getString(KEY_NOTE_ID) ?: return Result.success()
        val next = inputData.getLong(KEY_NEXT, 0L)
        val container = (applicationContext as NoteCraftApp).container
        val dao = container.db.noteDao()
        val uid = container.auth.uid
        val owner = inputData.getString(KEY_OWNER)
        if (owner != null && owner != uid && owner.isNotEmpty()) return Result.success()

        val note = dao.getById(uid, noteId)
        if (note == null || note.isDeleted || note.reminderAt == null || container.auth.uid != uid) return Result.success()

        showNotification(noteId, NoteText.displayTitle(note.title), NoteText.snippet(note.content, 120))
        dao.setReminder(uid, noteId, next.takeIf { it > 0 })
        return Result.success()
    }

    private fun showNotification(noteId: String, title: String, text: String) {
        val context = applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return

        val intent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_NOTE_ID, noteId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(
            context, noteId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Đến giờ ôn tập: $title")
            .setContentText(text.ifBlank { "Mở ghi chú để ôn lại" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.ifBlank { "Mở ghi chú để ôn lại" }))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(noteId.hashCode(), notification)
    }

    companion object {
        const val KEY_OWNER = "owner"
        const val KEY_NOTE_ID = "noteId"
        const val KEY_NEXT = "next"
        const val CHANNEL_ID = "review"

        fun createChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL_ID, "Nhắc ôn tập", NotificationManager.IMPORTANCE_DEFAULT)
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
}
