package com.example.notecraft

import android.content.Context
import androidx.room.withTransaction
import com.example.notecraft.data.sync.photoDirectory
import com.example.notecraft.data.sync.photoNames
import com.example.notecraft.data.sync.savePhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.notecraft.data.NoteRepository
import com.example.notecraft.data.auth.AuthRepository
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.remote.AiRepository
import com.example.notecraft.data.remote.ServerClient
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
    val server = ServerConfig(appContext)
    val client = ServerClient(server, auth)
    val ai = AiRepository(client)
    val sync = SyncManager(appContext, db, auth, client)
    val notes = NoteRepository(db, auth, reminders) {
        if (auth.uid.isNotEmpty()) SyncWorker.requestNow(appContext)
    }
    val folders = com.example.notecraft.data.FolderRepository(db, auth, notes)

    /** Sau khi đăng nhập: nhận các ghi chú tạo lúc chưa đăng nhập, rồi đồng bộ. */
    suspend fun onSignedIn() {
        val uid = auth.uid
        check(uid.isNotEmpty())
        withContext(Dispatchers.IO) {
            val guest = photoDirectory(appContext, "")
            val target = photoDirectory(appContext, uid)
            val copied = db.withTransaction {
                val files = photoNames(db.noteDao().notesWithPhotos("")).map { guest.resolve(it) }
                    .filter { it.length() > 0 }
                for (file in files) {
                    val dest = target.resolve(file.name)
                    if (dest.length() == 0L) dest.savePhoto(file.readBytes())
                }
                check(auth.uid == uid)
                db.noteDao().claimGuestNotes(uid)
                db.folderDao().claimGuest(uid)
                db.folderDao().clearGuest()
                files
            }
            copied.forEach { it.delete() }
        }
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
