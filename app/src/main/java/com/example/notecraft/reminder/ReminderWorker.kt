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

        val at = inputData.getLong(KEY_AT, note.reminderAt)
        if (note.reminderAt != at) return if (note.reminderAt < at && runAttemptCount < 3) Result.retry() else Result.success()
        if (dao.advance(uid, noteId, at, next.takeIf { it > 0 }) == 1 && container.auth.uid == uid) {
            if (next == 0L || next > System.currentTimeMillis()) {
                showNotification(uid, noteId, NoteText.displayTitle(note.title), next)
            }
        }
        return Result.success()
    }

    private fun showNotification(uid: String, noteId: String, title: String, next: Long) {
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
        fun action(kind: String): PendingIntent {
            val event = Intent(context, ReviewAction::class.java).setAction(kind)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                .setData(android.net.Uri.parse("notecraft://review/$noteId/$next"))
                .putExtra(KEY_OWNER, uid).putExtra(KEY_NOTE_ID, noteId).putExtra(KEY_NEXT, next)
            return PendingIntent.getBroadcast(context, 0, event, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText("Đến giờ ôn tập · Chạm để mở ghi chú")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, "Đã ôn", action("done"))
            .apply {
                if (next == 0L || next > System.currentTimeMillis() + 900_000L)
                    addAction(0, "Hoãn 15 phút", action("later"))
            }
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(noteId.hashCode(), notification)
    }

    companion object {
        const val KEY_AT = "at"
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
