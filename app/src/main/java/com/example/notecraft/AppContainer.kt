package com.example.notecraft

import android.content.Context
import com.example.notecraft.data.NoteRepository
import com.example.notecraft.data.auth.AuthRepository
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.remote.AiRepository
import com.example.notecraft.data.remote.ServerConfig
import com.example.notecraft.data.sync.SyncManager
import com.example.notecraft.data.sync.SyncWorker
import com.example.notecraft.reminder.ReminderScheduler

/** Tạo và giữ các đối tượng dùng chung (thay cho thư viện DI như Hilt). */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val db = AppDatabase.create(appContext)
    val auth = AuthRepository(appContext)
    val reminders = ReminderScheduler(appContext, db.noteDao(), auth)
    val sync = SyncManager(appContext, db, auth)
    val notes = NoteRepository(db, auth, reminders) {
        if (auth.uid.isNotEmpty()) SyncWorker.requestNow(appContext)
    }
    val server = ServerConfig(appContext)
    val ai = AiRepository(server, auth)

    /** Sau khi đăng nhập: nhận các ghi chú tạo lúc chưa đăng nhập, rồi đồng bộ. */
    suspend fun onSignedIn() {
        db.noteDao().claimGuestNotes(auth.uid)
        sync.refreshState()
        SyncWorker.requestNow(appContext, full = true)
        SyncWorker.schedulePeriodic(appContext)
    }

    suspend fun signOut() {
        SyncWorker.cancel(appContext)
        auth.signOut()
        appContext.getSystemService(android.app.NotificationManager::class.java).cancelAll()
        sync.refreshState()
    }
}
