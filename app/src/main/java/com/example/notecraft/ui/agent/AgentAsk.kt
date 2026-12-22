package com.example.notecraft.ui.agent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.notecraft.AppContainer
import com.example.notecraft.data.AgentEvent
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.ui.editor.QuestionChoice
import com.example.notecraft.data.remote.AgentOutput
import com.example.notecraft.data.remote.AgentStep
import com.example.notecraft.ui.components.MarkdownText
import com.example.notecraft.ui.editor.AgentApproval
import com.example.notecraft.ui.editor.AgentKind
import com.example.notecraft.ui.editor.AgentUi
import com.example.notecraft.ui.editor.ApprovalCard
import com.example.notecraft.ui.editor.EditCard
import com.example.notecraft.ui.editor.agentFailure
import com.example.notecraft.ui.editor.applyEdits
import com.example.notecraft.ui.editor.dueLabel
import com.example.notecraft.ui.editor.label
import com.example.notecraft.ui.editor.parseInstant
import com.example.notecraft.ui.editor.tasksMarkdown
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Một mẫu quy trình @Skill (từ máy chủ hoặc từ ghi chú cá nhân có tiêu đề bắt đầu bằng "@Skill:"). */
data class SkillOption(
    val id: String,
    val title: String,
    val slug: String? = null,
    val prompt: String? = null,
)

internal fun AgentOutput.quizChoices(): List<QuestionChoice> =
    content.parts.orEmpty().filter { it.agent == "hoc-tap" && it.status == "done" }
        .flatMap { it.output?.questions.orEmpty() }
        .mapIndexed { index, q -> QuestionChoice(q.approvalId ?: "local:$index", q.noteId.orEmpty(), q) }

private val AGENT_NAMES = mapOf("dieu-phoi" to "Điều phối", "hoc-tap" to "Học tập", "kiem-tra" to "Kiểm tra", "thu-ky" to "Thư ký")

/** Hỏi agent từ danh sách ghi chú: yêu cầu mở, điều phối viên tự tìm ghi chú và chia việc cho agent con. */
class AgentAskViewModel(private val container: AppContainer) : ViewModel() {
    private val owner = container.auth.uid
    var request by mutableStateOf("")
    var state by mutableStateOf<AgentUi>(AgentUi.Idle)
        private set
    /** Tiêu đề các ghi chú mà đề xuất nhắm tới, để người dùng biết sửa ở đâu. */
    var titles by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var skills by mutableStateOf<List<SkillOption>>(emptyList())
        private set
    var selectedSkill by mutableStateOf<SkillOption?>(null)
    var message by mutableStateOf<String?>(null)

    init {
        viewModelScope.launch {
            runCatching { container.agents.pendingAsk() }.getOrNull()?.let { show(it) }
            reloadSkills()
        }
    }

    fun reloadSkills() = viewModelScope.launch {
        val system = runCatching { container.agents.skills() }.getOrDefault(emptyList()).map {
            SkillOption(id = "sys:${it.slug}", title = it.title, slug = it.slug, prompt = null)
        }
        val personal = runCatching {
            container.notes.observeNotes(container.auth.uid, "@Skill:", null).first()
                .filter { it.title.startsWith("@Skill:", ignoreCase = true) && it.content.isNotBlank() }
                .map {
                    SkillOption(
                        id = "note:${it.id}",
                        title = it.title.substringAfter(':').trim().ifEmpty { "Skill riêng" },
                        slug = null,
                        prompt = it.content,
                    )
                }
        }.getOrDefault(emptyList())
        skills = system + personal
    }

    /** Mở tờ ghi chú @Memory (nếu chưa có thì tự tạo mẫu trong Room) để người dùng tự xem/sửa. */
    fun openMemoryNote(onOpen: (String) -> Unit) = viewModelScope.launch {
        val uid = container.auth.uid
        val existing = runCatching {
            container.notes.observeNotes(uid, "@Memory", null).first()
                .firstOrNull { it.title.equals("@Memory", ignoreCase = true) }
        }.getOrNull()
        val note = existing ?: container.notes.save(
            NoteEntity(
                userId = uid,
                title = "@Memory",
                content = "## Ngữ cảnh cá nhân cho Agent\n- Vai trò: Sinh viên / Người đi làm\n- Sở thích trả lời: Ngắn gọn, ưu tiên gạch đầu dòng\n- Môn học / Dự án hiện tại: ",
            ),
        )
        onOpen(note.id)
    }

    fun start() {
        val text = request.trim()
        if (text.isEmpty() || state is AgentUi.Running) return
        val chosen = selectedSkill
        state = AgentUi.Running(emptyList())
        viewModelScope.launch {
            try {
                container.agents.ask(text, skillSlug = chosen?.slug, skillPrompt = chosen?.prompt).collect { event ->
                    when (event) {
                        is AgentEvent.Started -> Unit
                        is AgentEvent.Step -> state = AgentUi.Running((state as? AgentUi.Running)?.steps.orEmpty() + event.step)
                        is AgentEvent.Finished -> {
                            val out = event.run.output
                            if (out != null) show(out) else state = AgentUi.Failed(agentFailure(event.run.status, event.run.reason))
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                state = AgentUi.Failed(e.message ?: "Không chạy được agent.")
            }
        }
    }

    private suspend fun show(output: AgentOutput) {
        val c = output.content
        val ids = (c.edits.orEmpty().map { it.noteId } + c.tasks.orEmpty().map { it.noteId } + c.reminders.orEmpty().map { it.noteId } + output.quizChoices().map { it.noteId }.filter { it.isNotBlank() }).distinct()
        titles = ids.associateWith { id -> container.notes.get(id)?.title?.ifBlank { "(Không có tiêu đề)" } ?: "Ghi chú không có trên máy" }
        state = AgentUi.Result(output)
    }

    fun accept(output: AgentOutput, approval: AgentApproval) = viewModelScope.launch {
        try {
            message = container.approvals.accept(owner, output, approval)
            reset()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            message = e.message ?: "Chưa lưu được lựa chọn. Hãy thử lại."
        }
    }

    fun dismiss(output: AgentOutput) = viewModelScope.launch {
        runCatching { container.approvals.dismiss(owner, output.id) }
            .onSuccess { reset() }
            .onFailure { message = it.message ?: "Chưa lưu được lựa chọn. Hãy thử lại." }
    }

    private fun reset() {
        state = AgentUi.Idle
        request = ""
    }
}

internal fun AgentStep.askLabel(): String {
    val who = AGENT_NAMES[agent] ?: agent ?: ""
    val what = if (kind == "model" && calls?.contains("delegate") == true) "Đang chia việc cho agent con" else label()
    return "[$who] $what"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentAskSheet(vm: AgentAskViewModel, onClose: () -> Unit, onOpenNote: (String) -> Unit = {}) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
                .navigationBarsPadding().imePadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Hỏi agent", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                TextButton(onClick = { vm.openMemoryNote { id -> onClose(); onOpenNote(id) } }) {
                    Text("@Memory")
                }
            }
            when (val state = vm.state) {
                AgentUi.Idle, is AgentUi.Failed -> {
                    Text(
                        "Viết việc bạn cần, ví dụ \"chuẩn bị nộp báo cáo mạng: xem ghi chú có sai không và việc tôi cần làm\". " +
                            "Agent điều phối sẽ tìm ghi chú liên quan và chia việc cho agent học tập, kiểm tra, thư ký. " +
                            "Mọi thay đổi đều chờ bạn duyệt.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (vm.skills.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(vm.skills, key = { it.id }) { skill ->
                                val selected = vm.selectedSkill?.id == skill.id
                                FilterChip(
                                    selected = selected,
                                    onClick = { vm.selectedSkill = if (selected) null else skill },
                                    label = { Text("@${skill.title}") },
                                )
                            }
                        }
                    }
                    if (state is AgentUi.Failed) Text(state.message, color = MaterialTheme.colorScheme.error)
                    OutlinedTextField(
                        value = vm.request, onValueChange = { if (it.length <= 2000) vm.request = it },
                        placeholder = { Text("Bạn cần agent làm gì?") }, minLines = 2, modifier = Modifier.fillMaxWidth(),
                    )
                    Button(onClick = vm::start, enabled = vm.request.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Gửi") }
                }
                is AgentUi.Running -> {
                    state.steps.forEach { Text("✓ ${it.askLabel()}", style = MaterialTheme.typography.bodyMedium) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Các agent đang làm việc trên máy chủ…", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("Có thể đóng bảng: kết quả được lưu, mở lại \"Hỏi agent\" để xem.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is AgentUi.Result -> AskResult(state.output, vm.titles, vm::accept, vm::dismiss)
            }
        }
    }
}

@Composable
private fun AskResult(
    output: AgentOutput,
    titles: Map<String, String>,
    onAccept: (AgentOutput, AgentApproval) -> Unit,
    onDismiss: (AgentOutput) -> Unit,
) {
    val c = output.content
    val edits = c.edits.orEmpty()
    val tasks = c.tasks.orEmpty()
    val reminders = c.reminders.orEmpty().filter { parseInstant(it.at) != null }
    val quiz = output.quizChoices()
    val selectable = quiz.filter { it.noteId.isNotBlank() && titles.containsKey(it.noteId) && titles[it.noteId] != "Ghi chú không có trên máy" }
    val chosen = remember(output.id) { mutableStateListOf(*(edits.map { it.id } + tasks.map { it.id } + reminders.map { it.id } + selectable.map { it.id }).toTypedArray()) }
    val toggle = { id: String, on: Boolean -> if (on) chosen.add(id) else chosen.remove(id); Unit }
    val where = { noteId: String -> "Trong \"${titles[noteId] ?: "ghi chú"}\"" }

    c.answer?.takeIf { it.isNotBlank() }?.let { MarkdownText(it) }
    c.parts?.takeIf { it.isNotEmpty() }?.let { parts ->
        Text(
            "Đã giao: " + parts.joinToString(" · ") { p -> (AGENT_NAMES[p.agent] ?: p.agent) + if (p.status == "done") "" else " (chưa xong)" },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    c.unfinished?.takeIf { it.isNotEmpty() }?.let { MarkdownText("**Chưa làm được:**\n" + it.joinToString("\n") { u -> "- $u" }) }
    if (quiz.isNotEmpty()) {
        Text("Câu hỏi ôn tập", style = MaterialTheme.typography.titleMedium)
        quiz.forEach { q ->
            if (q in selectable) {
                ApprovalCard(q.item.question, "Đáp án: ${q.item.answer}\n" + where(q.noteId), q.id in chosen) { toggle(q.id, it) }
            } else {
                Text("${q.item.question}\nĐáp án: ${q.item.answer}\nChưa xác định được ghi chú trên máy.")
            }
        }
    }
    if (edits.isNotEmpty()) {
        Text("Đề xuất sửa", style = MaterialTheme.typography.titleMedium)
        edits.forEach { e ->
            Text(where(e.noteId), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            EditCard(e, here = true, checked = e.id in chosen) { toggle(e.id, it) }
        }
    }
    if (tasks.isNotEmpty()) {
        Text("Đề xuất giao việc", style = MaterialTheme.typography.titleMedium)
        tasks.forEach { t ->
            ApprovalCard(t.task, "Giao cho ${t.name?.takeIf { it.isNotBlank() } ?: t.email}" +
                (dueLabel(t.due)?.let { " · hạn $it" } ?: "") + " · " + where(t.noteId), t.id in chosen) { toggle(t.id, it) }
        }
    }
    if (reminders.isNotEmpty()) {
        Text("Đề xuất nhắc bạn", style = MaterialTheme.typography.titleMedium)
        reminders.forEach { r ->
            ApprovalCard(r.text, "Nhắc lúc ${NoteText.formatTime(parseInstant(r.at)!!)} · " + where(r.noteId), r.id in chosen) { toggle(r.id, it) }
        }
    }
    Spacer(Modifier.height(4.dp))
    val any = selectable.isNotEmpty() || edits.isNotEmpty() || tasks.isNotEmpty() || reminders.isNotEmpty()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = { onDismiss(output) }, modifier = Modifier.weight(1f)) { Text(if (any) "Bỏ qua" else "Xong") }
        if (any) Button(
            onClick = {
                onAccept(output, AgentApproval(edits.filter { it.id in chosen }, tasks.filter { it.id in chosen }, reminders.filter { it.id in chosen }, selectable.filter { it.id in chosen }))
            },
            enabled = chosen.isNotEmpty(), modifier = Modifier.weight(2f),
        ) { Text("Duyệt ${chosen.size} mục") }
    }
}
