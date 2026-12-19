package com.example.notecraft.data

import com.example.notecraft.data.auth.AuthRepository
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.AiException
import com.example.notecraft.data.remote.NoteShare
import com.example.notecraft.data.remote.ServerClient
import com.example.notecraft.data.remote.ShareRequest
import com.example.notecraft.data.sync.SyncManager
import com.example.notecraft.reminder.ReminderScheduler
import retrofit2.HttpException

/**
 * Chia sẻ ghi chú qua máy chủ. Các thao tác này cần mạng (khác với soạn ghi chú, chạy offline).
 * Người nhận thấy ghi chú, đổi quyền hoặc mất quyền ở lần đồng bộ kế tiếp của họ.
 */
class ShareRepository(
    private val db: AppDatabase,
    private val auth: AuthRepository,
    private val client: ServerClient,
    private val sync: SyncManager,
    private val reminders: ReminderScheduler,
) {
    private val dao = db.noteDao()

    suspend fun list(noteId: String): List<NoteShare> {
        requireAccount()
        return client.connect().data { api, token -> api.shares(token, noteId) }.shares
    }

    /** Mời người khác theo email, hoặc đổi quyền người đã được mời. Ghi chú chưa lên máy chủ thì đồng bộ trước. */
    suspend fun invite(note: NoteEntity, email: String, edit: Boolean): NoteShare {
        requireAccount()
        val address = email.trim()
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(address).matches()) throw AiException("Email không hợp lệ.")
        ensureUploaded(note.id)
        val role = if (edit) NoteEntity.ACCESS_EDIT else NoteEntity.ACCESS_VIEW
        return client.connect().data { api, token -> api.share(token, note.id, ShareRequest(address, role)) }
    }

    suspend fun remove(noteId: String, userUid: String) {
        requireAccount()
        client.connect().data { api, token ->
            val response = api.unshare(token, noteId, userUid)
            // 404: quyền đã bị gỡ từ trước (máy khác, hoặc chủ đã thu hồi), coi như xong.
            if (!response.isSuccessful && response.code() != 404) throw HttpException(response)
        }
    }

    /** Người nhận rời khỏi ghi chú được chia sẻ: báo máy chủ rồi gỡ ghi chú khỏi máy. */
    suspend fun leave(note: NoteEntity) {
        check(note.isShared)
        remove(note.id, "me")
        val uid = auth.uid
        if (uid != note.userId) return
        dao.remove(uid, note.id)
        reminders.restore(uid, note.id, null)
    }

    private fun requireAccount() {
        if (auth.uid.isEmpty()) throw AiException("Hãy đăng nhập để chia sẻ ghi chú.")
    }

    /** Chủ chỉ mời được khi máy chủ đã có ghi chú. Ghi chú mới hoặc vừa sửa thì đồng bộ ngay. */
    internal suspend fun ensureUploaded(noteId: String) {
        val uid = auth.uid
        val local = dao.getById(uid, noteId) ?: throw AiException("Không tìm thấy ghi chú.")
        if (local.version > 0 && !local.dirty) return
        sync.sync()
        val after = dao.getById(uid, noteId)
        if (after == null || after.version == 0L) {
            throw AiException("Chưa đưa được ghi chú lên máy chủ. Kiểm tra kết nối rồi thử lại.")
        }
    }
}
