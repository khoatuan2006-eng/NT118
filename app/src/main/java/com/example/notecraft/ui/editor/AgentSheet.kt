package com.example.notecraft.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.notecraft.data.AgentEvent
import com.example.notecraft.data.remote.AgentOutput
import com.example.notecraft.data.remote.AgentStep
import com.example.notecraft.data.remote.NoteEdit
import com.example.notecraft.data.remote.ReminderProposal
import com.example.notecraft.data.remote.TaskProposal
import com.example.notecraft.util.NoteText
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.mutableStateListOf
import com.example.notecraft.data.remote.StudyQuestion
import com.example.notecraft.data.remote.StudyResult
import com.example.notecraft.ui.agent.AgentProgress
import com.example.notecraft.ui.agent.ProgressRow
import com.example.notecraft.ui.agent.RowState
import com.example.notecraft.ui.agent.stepRows
import com.example.notecraft.ui.agent.toMarkdown
import com.example.notecraft.ui.agent.withoutEdits
import com.example.notecraft.ui.agent.withoutTasks
import com.example.notecraft.ui.components.MarkdownText

/** Trạng thái agent học tập của ghi chú đang mở. */
sealed interface AgentUi {
    data object Idle : AgentUi
    /** Đang chạy trên máy chủ; [steps] là các bước đã xong (nhận qua SSE), [waitUntil] là lúc AI hết bận nếu đang phải chờ. */
    data class Running(val steps: List<AgentStep>, val waitUntil: Long? = null) : AgentUi
    data class Result(val output: AgentOutput) : AgentUi
    data class Failed(val message: String) : AgentUi
}

/** Trạng thái đang chạy sau khi nhận thêm một sự kiện. */
internal fun AgentUi.running(event: AgentEvent, now: Long = System.currentTimeMillis()): AgentUi.Running {
    val current = this as? AgentUi.Running ?: AgentUi.Running(emptyList())
    return when (event) {
        is AgentEvent.Step -> current.copy(steps = current.steps + event.step)
        is AgentEvent.Waiting -> current.copy(waitUntil = maxOf(current.waitUntil ?: 0, now + event.wait.seconds * 1000L))
        else -> current
    }
}

/** Nhãn dễ hiểu cho một bước của agent. */
internal fun AgentStep.label(): String = when (kind) {
    "tool" -> when (tool) {
        "search_notes" -> if (ok == true) "Đã tìm các ghi chú liên quan" else "Tìm ghi chú chưa được"
        "read_notes" -> if (ok == true) "Đã đọc ghi chú" else "Đọc ghi chú chưa được"
        "list_members" -> if (ok == true) "Đã xem ai có trong ghi chú" else "Chưa xem được thành viên"
        "share_task" -> if (ok == true) "Đã soạn một đề xuất giao việc" else "Bỏ một đề xuất giao việc không hợp lệ"
        "create_reminder" -> if (ok == true) "Đã soạn một đề xuất nhắc việc" else "Bỏ một đề xuất nhắc không hợp lệ"
        "propose_note_edit" -> if (ok == true) "Đã soạn một đề xuất sửa" else "Bỏ một đề xuất không hợp lệ"
        else -> "Đã dùng công cụ $tool"
    }
    else -> if (calls.isNullOrEmpty()) "Đã soạn xong gợi ý" else "Đang lên kế hoạch"
}

/** Lý do run kết thúc mà không có gợi ý, nói bằng lời thường. */
internal fun agentFailure(status: String, reason: String?): String = when (reason) {
    "budget", "max_turns" -> "Agent dùng hết số lượt cho phép mà chưa xong. Hãy thu hẹp yêu cầu rồi thử lại."
    "invalid_output" -> "Agent trả lời sai định dạng. Hãy thử lại."
    "interrupted" -> "Máy chủ khởi động lại giữa chừng. Hãy thử lại."
    "GEMINI_QUOTA" -> "AI đang hết hạn mức tạm thời. Hãy thử lại sau ít phút."
    else -> if (status == "failed") "Agent gặp lỗi khi chạy. Hãy thử lại sau." else "Agent chưa hoàn thành."
}

/** Các agent người dùng gọi được từ ghi chú. */
enum class AgentKind(val id: String, val title: String, val intro: String, val request: String) {
    Study(
        "hoc-tap", "Agent học tập",
        "Agent đọc ghi chú này (và tìm thêm ghi chú liên quan của bạn), chỉ ra chỗ còn thiếu " +
            "rồi tạo câu hỏi ôn từ dễ đến khó. Agent không tự sửa ghi chú: bạn chọn thêm vào hay bỏ qua.",
        "Tìm chỗ chưa hiểu và tạo câu hỏi ôn tập cho",
    ),
    Check(
        "kiem-tra", "Agent kiểm tra",
        "Agent rà ghi chú này và các ghi chú cùng chủ đề để tìm chỗ sai, mâu thuẫn, lỗi thời hoặc trùng lặp, " +
            "rồi đề xuất sửa. Không có gì được sửa cho đến khi bạn chọn áp dụng.",
        "Kiểm tra lỗi sai, mâu thuẫn, thông tin cũ và trùng lặp trong",
    ),
    Secretary(
        "thu-ky", "Agent thư ký",
        "Agent đọc biên bản hoặc kế hoạch này, tóm tắt quyết định, rút ra việc cần làm rồi đề xuất giao việc " +
            "cho người trong ghi chú và đặt lời nhắc. Không có gì được giao hay đặt cho đến khi bạn duyệt.",
        "Tóm tắt, rút ra việc cần làm, đề xuất giao việc và lời nhắc cho",
    );

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: Study
    }
}

internal val ISSUE_KINDS = mapOf("mau_thuan" to "Mâu thuẫn", "sai" to "Sai", "cu" to "Lỗi thời", "trung_lap" to "Trùng lặp")

/** Thời điểm ISO 8601 từ máy chủ ra mili giây (null nếu sai dạng). */
internal fun parseInstant(iso: String): Long? = runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrNull()

internal fun dueLabel(due: String?): String? = due?.let {
    runCatching { java.time.LocalDate.parse(it) }.getOrNull()
        ?.let { d -> "%02d/%02d".format(d.dayOfMonth, d.monthValue) } ?: it
}

/** Phần "Việc cần làm" thêm vào cuối ghi chú khi duyệt giao việc: checklist mọi người trong ghi chú cùng thấy. */
internal fun tasksMarkdown(tasks: List<TaskProposal>): String = buildString {
    appendLine("## Việc cần làm")
    tasks.forEach { t ->
        val who = t.name?.takeIf { it.isNotBlank() } ?: t.email
        val due = dueLabel(t.due)?.let { ", hạn $it" } ?: ""
        appendLine("- [ ] ${t.task} (@$who$due)")
    }
}.trim()

/** Những gì người dùng duyệt từ kết quả agent. */
data class QuestionChoice(val id: String, val noteId: String, val item: com.example.notecraft.data.remote.StudyQuestion)

data class AgentApproval(
    val edits: List<NoteEdit> = emptyList(),
    val tasks: List<TaskProposal> = emptyList(),
    val reminders: List<ReminderProposal> = emptyList(),
    val questions: List<QuestionChoice> = emptyList(),
)

/**
 * Áp dụng các đề xuất sửa vào [text]. Mỗi đoạn find phải còn xuất hiện đúng một lần (người dùng có thể
 * đã sửa ghi chú sau khi agent chạy). Trả văn bản mới và số đề xuất bỏ qua vì không còn khớp.
 */
internal fun applyEdits(text: String, edits: List<NoteEdit>): Pair<String, Int> {
    var out = text
    var skipped = 0
    for (e in edits) {
        val at = out.indexOf(e.find)
        if (at < 0 || out.indexOf(e.find, at + 1) >= 0) { skipped++; continue }
        out = out.substring(0, at) + e.replace + out.substring(at + e.find.length)
    }
    return out to skipped
}

internal val LEVELS = listOf("de" to "Dễ", "vua" to "Vừa", "kho" to "Khó")

/** Ghi phần câu hỏi ôn dạng Markdown để thêm vào cuối ghi chú khi người dùng chấp nhận. */
internal fun StudyResult.toMarkdown(): String = buildString {
    appendLine("## Câu hỏi ôn tập")
    questions.orEmpty().forEachIndexed { i, q ->
        val level = LEVELS.firstOrNull { it.first == q.level }?.second ?: q.level
        appendLine("${i + 1}. **[$level]** ${q.question}")
        appendLine("   - Đáp án: ${q.answer}")
    }
    if (!gaps.isNullOrEmpty()) {
        appendLine()
        appendLine("### Phần cần bổ sung")
        gaps.forEach { appendLine("- **${it.topic}**: ${it.reason}") }
    }
}.trim()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentSheet(
    kind: AgentKind,
    noteId: String?,
    state: AgentUi,
    onStart: () -> Unit,
    onAccept: (AgentOutput, AgentApproval) -> Unit,
    onDismissOutput: (AgentOutput) -> Unit,
    onClose: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(kind.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            when (state) {
                AgentUi.Idle -> {
                    Text(kind.intro, style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text("Bắt đầu") }
                }
                is AgentUi.Running -> {
                    AgentProgress(stepRows(state.steps) + ProgressRow("Agent đang làm việc…", null, RowState.ACTIVE), state.waitUntil)
                    Text(
                        "Bạn có thể đóng bảng này: kết quả vẫn được lưu và hiện lại khi mở ghi chú.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                is AgentUi.Failed -> {
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text("Thử lại") }
                }
                is AgentUi.Result -> when (state.output.agent) {
                    AgentKind.Check.id -> CheckResultView(state.output, noteId, { o, e -> onAccept(o, AgentApproval(edits = e)) }, onDismissOutput)
                    AgentKind.Secretary.id -> SecretaryResultView(state.output, noteId, onAccept, onDismissOutput)
                    else -> StudyResultView(state.output, { onAccept(it, AgentApproval()) }, onDismissOutput)
                }
            }
        }
    }
}

@Composable
private fun StudyResultView(output: AgentOutput, onAccept: (AgentOutput) -> Unit, onDismiss: (AgentOutput) -> Unit) {
    val result = output.content
    result.summary?.takeIf { it.isNotBlank() }?.let { MarkdownText(it) }
    if (!result.gaps.isNullOrEmpty()) {
        Text("Chỗ còn thiếu", style = MaterialTheme.typography.titleMedium)
        // Markdown để hiện được công thức $$...$$ và chữ đậm trong lý do.
        MarkdownText(result.gaps.joinToString("\n") { "- **${it.topic}**: ${it.reason}" })
    }
    if (!result.questions.isNullOrEmpty()) {
        Text("Câu hỏi ôn (chạm để xem đáp án)", style = MaterialTheme.typography.titleMedium)
        result.questions.forEachIndexed { i, q -> QuestionCard(i, q) }
    }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = { onDismiss(output) }, modifier = Modifier.weight(1f)) { Text("Bỏ qua") }
        Button(
            onClick = { onAccept(output) },
            enabled = !result.questions.isNullOrEmpty(),
            modifier = Modifier.weight(2f),
        ) { Text("Thêm vào ghi chú") }
    }
}

@Composable
private fun QuestionCard(index: Int, q: StudyQuestion) {
    var open by rememberSaveable(index, q.question) { mutableStateOf(false) }
    val level = remember(q.level) { LEVELS.firstOrNull { it.first == q.level }?.second ?: q.level }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { open = !open },
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${index + 1}. [$level]", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            MarkdownText(q.question, selectable = false)
            if (open) MarkdownText("**Đáp án:** ${q.answer}", selectable = false)
        }
    }
}

@Composable
private fun CheckResultView(
    output: AgentOutput,
    noteId: String?,
    onAccept: (AgentOutput, List<NoteEdit>) -> Unit,
    onDismiss: (AgentOutput) -> Unit,
) {
    val result = output.content
    val edits = result.edits.orEmpty()
    // Chỉ áp dụng được đề xuất cho ghi chú đang mở; mặc định chọn hết.
    val chosen = remember(output.id) { mutableStateListOf(*edits.filter { it.noteId == noteId }.map { it.id }.toTypedArray()) }
    result.summary?.takeIf { it.isNotBlank() }?.let { MarkdownText(it) }
    val issues = result.issues.orEmpty().withoutEdits(edits)
    if (issues.isNotEmpty()) {
        Text("Vấn đề tìm thấy", style = MaterialTheme.typography.titleMedium)
        MarkdownText(issues.joinToString("\n") { "- **${ISSUE_KINDS[it.kind] ?: it.kind}**: ${it.detail}" })
    }
    if (edits.isNotEmpty()) {
        Text("Đề xuất sửa", style = MaterialTheme.typography.titleMedium)
        edits.forEach { e ->
            val here = e.noteId == noteId
            EditCard(e, if (here) null else "Thuộc một ghi chú khác: mở ghi chú đó để sửa.", checked = e.id in chosen) { on -> if (on) chosen.add(e.id) else chosen.remove(e.id) }
        }
    }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = { onDismiss(output) }, modifier = Modifier.weight(1f)) {
            Text(if (edits.isEmpty()) "Đóng" else "Bỏ qua")
        }
        if (edits.isNotEmpty()) Button(
            onClick = { onAccept(output, edits.filter { it.id in chosen }) },
            enabled = chosen.isNotEmpty(),
            modifier = Modifier.weight(2f),
        ) { Text("Áp dụng ${chosen.size} sửa") }
    }
}

/** [blocked]: vì sao không áp dụng được đề xuất này (null nếu áp dụng được). */
@Composable
internal fun EditCard(edit: NoteEdit, blocked: String?, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = blocked == null) { onChecked(!checked) },
    ) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)) {
            Checkbox(checked = checked, onCheckedChange = onChecked, enabled = blocked == null)
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(edit.reason, style = MaterialTheme.typography.bodyMedium)
                // Đoạn là một gạch đầu dòng thì bỏ dấu của nó, khỏi lẫn với dấu trừ/cộng.
                val bullet = edit.find.startsWith("- ") && edit.replace.startsWith("- ")
                val shown = { text: String -> if (bullet) text.drop(2) else text }
                Text("− ${shown(edit.find)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Text("+ ${shown(edit.replace)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                if (blocked != null) Text(
                    blocked,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SecretaryResultView(
    output: AgentOutput,
    noteId: String?,
    onAccept: (AgentOutput, AgentApproval) -> Unit,
    onDismiss: (AgentOutput) -> Unit,
) {
    val result = output.content
    val tasks = result.tasks.orEmpty().filter { it.noteId == noteId }
    val reminders = result.reminders.orEmpty().filter { it.noteId == noteId && parseInstant(it.at) != null }
    val chosen = remember(output.id) { mutableStateListOf(*(tasks.map { it.id } + reminders.map { it.id }).toTypedArray()) }
    val toggle = { id: String, on: Boolean -> if (on) chosen.add(id) else chosen.remove(id); Unit }

    result.summary?.takeIf { it.isNotBlank() }?.let { MarkdownText(it) }
    if (!result.decisions.isNullOrEmpty()) {
        Text("Quyết định", style = MaterialTheme.typography.titleMedium)
        MarkdownText(result.decisions.joinToString("\n") { "- $it" })
    }
    // Việc chưa rõ người làm thì không có đề xuất giao: vẫn liệt kê để người dùng tự xử lý.
    val unassigned = result.actions.orEmpty().withoutTasks(tasks)
    if (unassigned.isNotEmpty()) {
        Text("Việc khác trong ghi chú", style = MaterialTheme.typography.titleMedium)
        MarkdownText(unassigned.toMarkdown())
    }
    if (tasks.isNotEmpty()) {
        Text("Đề xuất giao việc", style = MaterialTheme.typography.titleMedium)
        tasks.forEach { t ->
            ApprovalCard(
                title = t.task,
                detail = "Giao cho ${t.name?.takeIf { it.isNotBlank() } ?: t.email}" + (dueLabel(t.due)?.let { " · hạn $it" } ?: ""),
                checked = t.id in chosen,
            ) { toggle(t.id, it) }
        }
    }
    if (reminders.isNotEmpty()) {
        Text("Đề xuất nhắc bạn", style = MaterialTheme.typography.titleMedium)
        reminders.forEach { r ->
            ApprovalCard(r.text, "Nhắc lúc ${NoteText.formatTime(parseInstant(r.at)!!)}", r.id in chosen) { toggle(r.id, it) }
        }
    }
    if (tasks.isNotEmpty()) Text(
        "Việc được duyệt sẽ ghi vào cuối ghi chú dạng checklist, người được chia sẻ ghi chú sẽ thấy.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(4.dp))
    val any = tasks.isNotEmpty() || reminders.isNotEmpty()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = { onDismiss(output) }, modifier = Modifier.weight(1f)) { Text(if (any) "Bỏ qua" else "Đóng") }
        if (any) Button(
            onClick = {
                onAccept(output, AgentApproval(tasks = tasks.filter { it.id in chosen }, reminders = reminders.filter { it.id in chosen }))
            },
            enabled = chosen.isNotEmpty(),
            modifier = Modifier.weight(2f),
        ) { Text("Duyệt ${chosen.size} mục") }
    }
}

@Composable
internal fun ApprovalCard(title: String, detail: String, checked: Boolean, blocked: String? = null, onChecked: (Boolean) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth().clickable(enabled = blocked == null) { onChecked(!checked) },
    ) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)) {
            Checkbox(checked = checked, onCheckedChange = onChecked, enabled = blocked == null)
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                blocked?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}
