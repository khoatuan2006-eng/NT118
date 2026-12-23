package com.example.notecraft.ui.agent

import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.AgentOutput
import com.example.notecraft.data.remote.CheckIssue
import com.example.notecraft.data.remote.NoteEdit
import com.example.notecraft.data.remote.SecretaryAction
import com.example.notecraft.data.remote.StudyGap
import com.example.notecraft.data.remote.TaskProposal
import com.example.notecraft.ui.editor.dueLabel
import com.example.notecraft.ui.editor.parseInstant

/** Những gì các agent con tìm ra mà không phải đề xuất cần duyệt: vẫn phải cho người dùng thấy. */
internal data class AskFindings(
    val issues: List<CheckIssue>,
    val gaps: List<StudyGap>,
    val decisions: List<String>,
    /** Việc có trong ghi chú nhưng không có đề xuất giao, thường vì chưa rõ ai làm. */
    val otherActions: List<SecretaryAction>,
)

internal fun AgentOutput.findings(): AskFindings {
    val outputs = content.parts.orEmpty().mapNotNull { it.output }
    return AskFindings(
        issues = outputs.flatMap { it.issues.orEmpty() }.withoutEdits(content.edits.orEmpty()),
        gaps = outputs.flatMap { it.gaps.orEmpty() },
        decisions = outputs.flatMap { it.decisions.orEmpty() },
        otherActions = outputs.flatMap { it.actions.orEmpty() }.withoutTasks(content.tasks.orEmpty()),
    )
}

/**
 * Lỗi đã có đề xuất sửa thì thẻ đề xuất nói đủ (lý do, trước và sau): không liệt kê thêm lần nữa ở trên.
 * Kết quả không nối thẳng lỗi với đề xuất, nên chỉ lược khi ghi chú đó có ít nhất từng ấy đề xuất sửa.
 */
internal fun List<CheckIssue>.withoutEdits(edits: List<NoteEdit>): List<CheckIssue> {
    val wrong = filter { it.kind == "sai" || it.kind == "cu" || it.known == true }
    val covered = wrong.filter { issue ->
        val notes = issue.noteIds.orEmpty().toSet()
        val fixes = edits.count { it.noteId in notes }
        fixes > 0 && fixes >= wrong.count { other -> other.noteIds.orEmpty().any { it in notes } }
    }
    return filterNot { it in covered }
}

internal fun List<SecretaryAction>.withoutTasks(tasks: List<TaskProposal>) =
    filter { a -> tasks.none { it.task.equals(a.task, ignoreCase = true) } }

internal fun List<SecretaryAction>.toMarkdown() = joinToString("\n") { a ->
    "- ${a.task}" + (a.owner?.let { " ($it)" } ?: " (chưa rõ ai làm)") + (dueLabel(a.due)?.let { ", hạn $it" } ?: "")
}

/** Id các ghi chú mà đề xuất trong kết quả nhắm tới. */
internal fun AgentOutput.targetNoteIds(): List<String> = with(content) {
    edits.orEmpty().map { it.noteId } + tasks.orEmpty().map { it.noteId } + reminders.orEmpty().map { it.noteId } +
        quizChoices().map { it.noteId }
}.filter { it.isNotBlank() }.distinct()

/**
 * Đề xuất không áp dụng được trên máy này và lý do (id → câu giải thích). Nói rõ từng mục và vẫn cho duyệt
 * phần còn lại, thay vì để một mục cũ chặn cả lần duyệt.
 */
internal fun AgentOutput.blocked(notes: Map<String, NoteEntity?>, now: Long): Map<String, String> {
    fun problem(noteId: String): String? {
        val note = notes[noteId]
        return when {
            note == null -> "Ghi chú chưa có trên máy này. Hãy đồng bộ rồi mở lại."
            note.isDeleted || note.isPurged -> "Ghi chú đã bị xóa."
            note.access != NoteEntity.ACCESS_OWNER && note.access != NoteEntity.ACCESS_EDIT -> "Bạn chỉ được xem ghi chú này."
            else -> null
        }
    }
    return buildMap {
        content.edits.orEmpty().forEach { e ->
            val text = notes[e.noteId]?.content.orEmpty()
            val at = text.indexOf(e.find)
            val reason = problem(e.noteId)
                ?: if (at < 0 || text.indexOf(e.find, at + 1) >= 0) "Ghi chú đã thay đổi, đoạn này không còn khớp." else null
            reason?.let { put(e.id, it) }
        }
        content.tasks.orEmpty().forEach { t -> problem(t.noteId)?.let { put(t.id, it) } }
        content.reminders.orEmpty().forEach { r ->
            val at = parseInstant(r.at)
            (problem(r.noteId) ?: if (at == null || at <= now) "Giờ nhắc đã qua." else null)?.let { put(r.id, it) }
        }
        quizChoices().forEach { q ->
            (if (q.noteId.isBlank()) "Câu này không gắn với ghi chú nào của bạn nên chỉ để xem." else problem(q.noteId))?.let { put(q.id, it) }
        }
    }
}
