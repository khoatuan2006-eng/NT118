package com.example.notecraft.ui.agent

import androidx.room.withTransaction
import com.example.notecraft.AppContainer
import com.example.notecraft.data.local.AgentReceipt
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.AgentOutput
import com.example.notecraft.ui.editor.AgentApproval
import com.example.notecraft.ui.editor.applyEdits
import com.example.notecraft.ui.editor.parseInstant
import com.example.notecraft.ui.editor.tasksMarkdown
import com.example.notecraft.ui.editor.toMarkdown
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class AlarmRequest(val noteId: String, val times: List<Long>)

internal fun AgentApproval.ids() =
    (edits.map { it.id } + tasks.map { it.id } + reminders.map { it.id } + questions.map { it.id }).sorted()

internal fun AgentApproval.noteIds() =
    (edits.map { it.noteId } + tasks.map { it.noteId } + reminders.map { it.noteId } + questions.map { it.noteId }).distinct()

internal fun AgentApproval.updatedText(note: NoteEntity, extra: String?): String {
    check(!note.isDeleted && !note.isPurged && note.access in setOf(NoteEntity.ACCESS_OWNER, NoteEntity.ACCESS_EDIT)) {
        "Ghi chú đã bị xóa hoặc bạn không còn quyền sửa."
    }
    val (changed, skipped) = applyEdits(note.content, edits.filter { it.noteId == note.id })
    check(skipped == 0) { "Ghi chú đã thay đổi. Hãy kiểm tra lại đề xuất." }
    val selected = tasks.filter { it.noteId == note.id }
    val quiz = questions.filter { it.noteId == note.id }.map { it.item }
    val appendix = listOfNotNull(
        extra,
        selected.takeIf { it.isNotEmpty() }?.let(::tasksMarkdown),
        quiz.takeIf { it.isNotEmpty() }?.let {
            com.example.notecraft.data.remote.StudyResult(summary = null, questions = it).toMarkdown()
        }
    ).takeIf { it.isNotEmpty() }?.joinToString("\n\n")
    return if (appendix == null) changed else changed.trimEnd() + "\n\n" + appendix + "\n"
}

internal fun AgentApproval.alarms(now: Long): List<AlarmRequest> =
    reminders.groupBy { it.noteId }.map { (id, items) ->
        AlarmRequest(id, items.map {
            val time = parseInstant(it.at)
            check(time != null && time > now) { "Giờ nhắc không hợp lệ hoặc đã qua." }
            time
        }.distinct())
    }

/** Serialize UI approval, dismissal and background retries for this installation. */
class AgentApprovals(private val app: AppContainer, private val requestSync: () -> Unit) {
    private val lock = Mutex()
    private val receipts = app.db.agentReceipts()
    private val gson = Gson()

    suspend fun accept(owner: String, output: AgentOutput, selection: AgentApproval, editorId: String? = null): String =
        lock.withLock {
            check(owner.isNotBlank() && owner == app.auth.uid) { "Tài khoản đã thay đổi." }
            val ids = selection.ids()
            val id = output.id
            val study = output.agent == "hoc-tap"
            val targets = if (study) listOfNotNull(editorId) else selection.noteIds()
            check(targets.isNotEmpty() && (editorId == null || targets.all { it == editorId })) { "Ghi chú không khớp." }
            check(!study || output.noteId == editorId) { "Kết quả thuộc ghi chú khác." }
            val encoded = gson.toJson(ids)
            val receipt = app.db.withTransaction {
                val existing = receipts.get(owner, id)
                if (existing != null) {
                    check(existing.ids == encoded) { "Đã lưu lựa chọn khác cho kết quả này." }
                    return@withTransaction existing
                }
                val alarms = selection.alarms(System.currentTimeMillis())
                val dao = app.db.noteDao()
                for (target in targets) {
                    val note = checkNotNull(dao.getById(owner, target)) { "Ghi chú chưa có trên máy." }
                    val text = selection.updatedText(note, if (study) output.content.toMarkdown() else null)
                    if (text != note.content) {
                        dao.upsert(note.copy(content = text, dirty = true, updatedAt = maxOf(System.currentTimeMillis(), note.updatedAt + 1)))
                    }
                }
                check(owner == app.auth.uid) { "Tài khoản đã thay đổi." }
                AgentReceipt(owner, id, encoded, gson.toJson(alarms)).also { receipts.insert(it) }
            }
            requestSync()
            try {
                finish(receipt)
                if (study) "Đã thêm câu hỏi vào ghi chú" else "Đã áp dụng ${ids.size} mục"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "Đã lưu trên máy. Đang chờ hoàn tất lịch nhắc hoặc xác nhận với máy chủ."
            }
        }

    private suspend fun finish(receipt: AgentReceipt) {
        if (receipt.confirmed) return
        val uid = receipt.userId
        val id = receipt.outputId
        val alarms = gson.fromJson(receipt.alarms, Array<AlarmRequest>::class.java)
        if (alarms.isNotEmpty()) {
            for (job in alarms) app.reminders.applyApproved(uid, job.noteId, job.times)
            receipts.scheduled(uid, id)
        }
        val ids = gson.fromJson(receipt.ids, Array<String>::class.java).toList()
        app.agents.decide(id, accepted = true, approvedIds = ids.filterNot { it.startsWith("local:") }, owner = uid)
        receipts.confirm(uid, id)
    }

    suspend fun retryPending() = lock.withLock {
        val uid = app.auth.uid
        if (uid.isBlank()) return@withLock
        var failed = false
        for (receipt in receipts.pending(uid)) {
            try {
                finish(receipt)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            }
        }
        check(!failed) { "Chưa xác nhận được một số đề xuất." }
    }

    suspend fun dismiss(owner: String, id: String) = lock.withLock {
        check(owner.isNotBlank() && owner == app.auth.uid && receipts.get(owner, id) == null) {
            "Kết quả đã được áp dụng hoặc tài khoản đã đổi."
        }
        app.agents.decide(id, accepted = false, owner = owner)
    }
}
