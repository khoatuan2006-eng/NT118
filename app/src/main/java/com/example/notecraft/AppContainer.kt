package com.example.notecraft

import android.content.Context
import androidx.room.withTransaction
import com.example.notecraft.data.sync.photoDirectory
import com.example.notecraft.data.sync.photoNames
import com.example.notecraft.data.sync.audioDirectory
import com.example.notecraft.data.sync.audioNames
import com.example.notecraft.data.sync.savePhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.notecraft.data.NoteRepository
import com.example.notecraft.data.auth.AuthRepository
import com.example.notecraft.data.auth.EmailLogin
import com.example.notecraft.data.auth.ServerEmailLogin
import com.example.notecraft.data.remote.LoginResponse
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.remote.AiRepository
import com.example.notecraft.data.remote.LogoutRequest
import com.example.notecraft.data.remote.toAppUser
import com.example.notecraft.data.auth.SessionTokens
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
    /** Đăng nhập bằng mã email: mã đúng thì lưu phiên như đăng nhập Google. */
    val emailLogin: EmailLogin = ServerEmailLogin(
        start = client::emailStart,
        verify = { email, code -> client.emailVerify(email, code, android.os.Build.MODEL) },
        onSignedIn = ::signInWithEmail,
    )
    val ai = AiRepository(client)
    val sync = SyncManager(appContext, db, auth, client, reminders)
    val notes = NoteRepository(db, auth, reminders) {
        if (auth.uid.isNotEmpty()) SyncWorker.requestNow(appContext)
    }
    val shares = com.example.notecraft.data.ShareRepository(db, auth, client, sync, reminders)
    val spaces = com.example.notecraft.data.SpaceRepository(db, auth, client, sync, java.io.File(appContext.cacheDir, "sessions"))
    val agents = com.example.notecraft.data.AgentRepository(auth, client, shares)
    val approvals = com.example.notecraft.ui.agent.AgentApprovals(this) { SyncWorker.requestNow(appContext) }
    val folders = com.example.notecraft.data.FolderRepository(db, auth, notes) {
        if (auth.uid.isNotEmpty()) SyncWorker.requestNow(appContext)
    }

    /**
     * Đăng nhập Google: lấy Google ID token trên máy, máy chủ NoteCraft kiểm tra rồi cấp phiên.
     * Sau đó nhận các ghi chú tạo lúc chưa đăng nhập và đồng bộ.
     */
    suspend fun signInWithGoogle(activity: android.app.Activity) {
        val idToken = auth.googleIdToken(activity)
        saveLogin(client.login(idToken, android.os.Build.MODEL))
    }

    private suspend fun signInWithEmail(login: LoginResponse) = saveLogin(login)

    private suspend fun saveLogin(login: LoginResponse) {
        // Đổi tài khoản trên cùng máy: dữ liệu tài khoản cũ vẫn nằm riêng theo uid.
        auth.saveSignIn(
            login.user.toAppUser(),
            SessionTokens(login.accessToken, login.accessExpiresAt, login.refreshToken),
        )
        onSignedIn()
    }

    /** Sau khi đăng nhập: nhận các ghi chú tạo lúc chưa đăng nhập, rồi đồng bộ. */
    private suspend fun onSignedIn() {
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
                val guestAudio = audioDirectory(appContext, "")
                val targetAudio = audioDirectory(appContext, uid)
                val recordings = audioNames(db.noteDao().notesWithAudio("")).map { guestAudio.resolve(it) }
                    .filter { it.length() > 0 }
                for (file in recordings) {
                    val dest = targetAudio.resolve(file.name)
                    if (dest.length() == 0L) dest.savePhoto(file.readBytes())
                }
                check(auth.uid == uid)
                db.noteDao().claimGuestNotes(uid)
                db.folderDao().claimGuest(uid)
                db.folderDao().clearGuest()
                files + recordings
            }
            copied.forEach { it.delete() }
        }
        sync.refreshState()
        SyncWorker.requestNow(appContext, full = true)
        SyncWorker.schedulePeriodic(appContext)
    }

    suspend fun signOut() {
        SyncWorker.cancel(appContext)
        // Thu hồi phiên trên máy chủ nếu còn mạng; không chờ được thì token tự hết hạn.
        if (auth.uid.isNotEmpty()) runCatching {
            kotlinx.coroutines.withTimeout(5_000) {
                client.connect().data { api, token -> api.logout(token, LogoutRequest()) }
            }
        }
        auth.signOut()
        appContext.getSystemService(android.app.NotificationManager::class.java).cancelAll()
        sync.refreshState()
    }
}
