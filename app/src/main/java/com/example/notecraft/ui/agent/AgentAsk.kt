package com.example.notecraft.ui.agent

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.notecraft.AppContainer
import com.example.notecraft.data.AgentEvent
import com.example.notecraft.data.AgentRepository
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.AgentOutput
import com.example.notecraft.ui.components.MarkdownText
import com.example.notecraft.ui.components.NcIcons
import com.example.notecraft.ui.editor.AgentApproval
import com.example.notecraft.ui.editor.AgentUi
import com.example.notecraft.ui.editor.ApprovalCard
import com.example.notecraft.ui.editor.EditCard
import com.example.notecraft.ui.editor.ISSUE_KINDS
import com.example.notecraft.ui.editor.LEVELS
import com.example.notecraft.ui.editor.QuestionChoice
import com.example.notecraft.ui.editor.agentFailure
import com.example.notecraft.ui.editor.dueLabel
import com.example.notecraft.ui.editor.parseInstant
import com.example.notecraft.ui.editor.running
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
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

/** Hỏi agent từ danh sách ghi chú: yêu cầu mở, điều phối viên tự tìm ghi chú và chia việc cho agent con. */
class AgentAskViewModel(private val container: AppContainer) : ViewModel() {
    private val owner = container.auth.uid
    var request by mutableStateOf("")
    /** Câu đã gửi: hiện lại phía trên tiến độ và câu trả lời, kể cả khi mở lại app sau đó. */
    var asked by mutableStateOf("")
        private set
    var state by mutableStateOf<AgentUi>(AgentUi.Idle)
        private set
    /** Tiêu đề các ghi chú mà đề xuất nhắm tới, để người dùng biết sửa ở đâu. */
    var titles by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var skills by mutableStateOf<List<SkillOption>>(emptyList())
        private set
    var selectedSkill by mutableStateOf<SkillOption?>(null)
    /** Báo ở màn hình danh sách (khi bảng đã đóng). */
    var message by mutableStateOf<String?>(null)
    /** Báo ngay trong bảng: bảng che mất thanh thông báo của màn hình phía sau. */
    var notice by mutableStateOf<String?>(null)
        private set
    /** Đề xuất không áp dụng được trên máy này → lý do. */
    var blocked by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    /** Đang ghi các mục vừa duyệt, để không bấm hai lần. */
    var saving by mutableStateOf(false)
        private set
    private var open = false
    private var job: Job? = null

    init {
        restore()
        reloadSkills()
    }

    fun onOpened() {
        open = true
        notice = null
        if (state == AgentUi.Idle && request.isBlank()) restore()
        // Ghi chú có thể đã được sửa từ lần xem trước: xét lại đề xuất nào còn áp dụng được.
        (state as? AgentUi.Result)?.let { viewModelScope.launch { show(it.output) } }
    }

    fun onClosed() { open = false }

    /** Lần hỏi trước còn đang chạy trên máy chủ thì theo dõi tiếp; đã xong mà chưa duyệt thì hiện lại kết quả. */
    private fun restore() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            try {
                val running = container.agents.running { it.agent == "dieu-phoi" }
                if (running != null) {
                    asked = running.request.orEmpty()
                    if (request.isBlank()) request = asked
                    follow(container.agents.resume(running.id, AgentRepository.REOPEN_ASK))
                } else container.agents.pendingAsk()?.let {
                    if (state == AgentUi.Idle && request.isBlank()) { asked = it.request.orEmpty(); show(it) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Chưa có mạng: người dùng vẫn gửi yêu cầu mới hoặc mở lại bảng sau.
            }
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
        job?.cancel()
        notice = null
        asked = text
        state = AgentUi.Running(emptyList())
        job = viewModelScope.launch { follow(container.agents.ask(text, skillSlug = chosen?.slug, skillPrompt = chosen?.prompt)) }
    }

    private suspend fun follow(events: Flow<AgentEvent>) {
        try {
            events.collect { event ->
                if (event is AgentEvent.Finished) {
                    val out = event.run.output
                    if (out != null) show(out) else state = AgentUi.Failed(agentFailure(event.run.status, event.run.reason))
                } else state = state.running(event)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            state = AgentUi.Failed(e.message ?: "Không chạy được agent.")
        }
        if (!open) message = if (state is AgentUi.Result) "Agent đã trả lời yêu cầu của bạn" else "Agent chưa làm xong yêu cầu của bạn"
    }

    private suspend fun show(output: AgentOutput) {
        val notes = output.targetNoteIds().associateWith { container.notes.get(it) }
        titles = notes.mapValues { (_, n) -> if (n == null) "Ghi chú không có trên máy" else n.title.ifBlank { "(Không có tiêu đề)" } }
        blocked = output.blocked(notes, System.currentTimeMillis())
        state = AgentUi.Result(output)
    }

    fun accept(output: AgentOutput, approval: AgentApproval, onDone: () -> Unit) {
        if (saving) return
        saving = true
        viewModelScope.launch {
            try {
                show(output)
                if (approval.ids().any { it in blocked }) {
                    notice = "Ghi chú vừa thay đổi nên một số mục không còn áp dụng được. Xem lại rồi duyệt phần còn lại."
                    return@launch
                }
                message = container.approvals.accept(owner, output, approval)
                reset()
                onDone()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = e.message ?: "Chưa lưu được lựa chọn. Hãy thử lại."
            } finally {
                saving = false
            }
        }
    }

    fun dismiss(output: AgentOutput) = viewModelScope.launch {
        runCatching { container.approvals.dismiss(owner, output.id) }
            .onSuccess { reset() }
            .onFailure { notice = it.message ?: "Chưa lưu được lựa chọn. Hãy thử lại." }
    }

    private fun reset() {
        state = AgentUi.Idle
        request = ""
        asked = ""
        notice = null
        blocked = emptyMap()
    }
}

/** Lối vào "Hỏi agent" ở danh sách ghi chú; đồng thời cho biết agent đang làm hay đã trả lời. */
@Composable
internal fun AskAgentChip(state: AgentUi, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = {
            Text(when (state) {
                is AgentUi.Running -> "Agent đang làm…"
                is AgentUi.Result -> "Agent đã trả lời"
                else -> "Hỏi agent"
            })
        },
        leadingIcon = {
            if (state is AgentUi.Running) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            else Icon(rememberVectorPainter(NcIcons.Agent), contentDescription = null, modifier = Modifier.size(18.dp))
        },
        shape = MaterialTheme.shapes.small,
        colors = AssistChipDefaults.assistChipColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            leadingIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        border = null,
    )
}

/** Yêu cầu mẫu: chạm để điền sẵn, sửa lại rồi gửi. */
private val EXAMPLES = listOf(
    "Ghi chú của tôi có chỗ nào sai hoặc mâu thuẫn không?",
    "Tôi có việc gì cần làm, hạn khi nào?",
    "Tạo 10 câu hỏi ôn từ ghi chú tôi sửa gần đây nhất",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentAskSheet(vm: AgentAskViewModel, onClose: () -> Unit, onOpenNote: (String) -> Unit = {}) {
    DisposableEffect(vm) {
        vm.onOpened()
        onDispose { vm.onClosed() }
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Hỏi agent", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                TextButton(onClick = { vm.openMemoryNote { id -> onClose(); onOpenNote(id) } }) {
                    Text("@Memory")
                }
            }
            if (vm.asked.isNotBlank() && (vm.state is AgentUi.Running || vm.state is AgentUi.Result)) Text(
                "“${vm.asked.trim()}”", style = MaterialTheme.typography.bodyMedium, maxLines = 3,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (val state = vm.state) {
                AgentUi.Idle, is AgentUi.Failed -> AskForm(vm, state)
                is AgentUi.Running -> {
                    AgentProgress(askProgress(state.steps), state.waitUntil)
                    Text("Có thể đóng bảng: agent vẫn làm tiếp, app sẽ báo khi xong.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is AgentUi.Result -> AskResult(
                    state.output, vm.titles, vm.blocked, vm.notice, vm.saving,
                    onAccept = { o, a -> vm.accept(o, a, onClose) }, onDismiss = vm::dismiss,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.AskForm(vm: AgentAskViewModel, state: AgentUi) {
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Hỏi bất cứ điều gì về ghi chú của bạn và nội dung các phòng bạn tham gia, hoặc nhờ kiểm tra lỗi, tạo câu hỏi ôn, giao việc, đặt nhắc. " +
                "Agent chỉ làm đúng việc bạn nhờ, mọi thay đổi đều chờ bạn duyệt.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (vm.request.isBlank()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EXAMPLES.forEach { SuggestionChip(onClick = { vm.request = it }, label = { Text(it) }) }
        }
        if (vm.skills.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(vm.skills, key = { it.id }) { skill ->
                val selected = vm.selectedSkill?.id == skill.id
                FilterChip(
                    selected = selected,
                    onClick = { vm.selectedSkill = if (selected) null else skill },
                    label = { Text("@${skill.title}") },
                )
            }
        }
        if (state is AgentUi.Failed) Text(state.message, color = MaterialTheme.colorScheme.error)
        OutlinedTextField(
            value = vm.request, onValueChange = { if (it.length <= 2000) vm.request = it },
            placeholder = { Text("Bạn cần agent làm gì?") }, minLines = 2, modifier = Modifier.fillMaxWidth(),
        )
    }
    Button(onClick = vm::start, enabled = vm.request.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
        Text(if (state is AgentUi.Failed) "Thử lại" else "Gửi")
    }
}

@Composable
private fun ColumnScope.AskResult(
    output: AgentOutput,
    titles: Map<String, String>,
    blocked: Map<String, String>,
    notice: String?,
    saving: Boolean,
    onAccept: (AgentOutput, AgentApproval) -> Unit,
    onDismiss: (AgentOutput) -> Unit,
) {
    val c = output.content
    val edits = c.edits.orEmpty()
    val tasks = c.tasks.orEmpty()
    val reminders = c.reminders.orEmpty().filter { parseInstant(it.at) != null }
    val quiz = remember(output.id) { output.quizChoices() }
    val found = remember(output.id) { output.findings() }
    val all = edits.map { it.id } + tasks.map { it.id } + reminders.map { it.id } + quiz.map { it.id }
    val picked = remember(output.id) { mutableStateListOf(*all.toTypedArray()) }
    // Mục không còn áp dụng được thì tự bỏ khỏi lựa chọn, các mục khác vẫn duyệt được.
    val chosen = picked.filter { it !in blocked }
    val toggle = { id: String, on: Boolean -> if (on) picked.add(id) else picked.remove(id); Unit }
    val where = { noteId: String -> "Trong \"${titles[noteId] ?: "ghi chú"}\"" }

    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        c.answer?.takeIf { it.isNotBlank() }?.let { MarkdownText(it) }
        c.unfinished?.takeIf { it.isNotEmpty() }?.let { MarkdownText("**Chưa làm được:**\n" + it.joinToString("\n") { u -> "- $u" }) }

        if (found.issues.isNotEmpty()) {
            Section("Vấn đề tìm thấy")
            MarkdownText(found.issues.joinToString("\n") { "- **${ISSUE_KINDS[it.kind] ?: it.kind}**: ${it.detail}" })
        }
        if (edits.isNotEmpty()) {
            Section("Đề xuất sửa")
            edits.forEach { e ->
                Text(where(e.noteId), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                EditCard(e, blocked[e.id], checked = e.id in chosen) { toggle(e.id, it) }
            }
        }
        if (found.decisions.isNotEmpty()) {
            Section("Đã quyết định")
            MarkdownText(found.decisions.joinToString("\n") { "- $it" })
        }
        if (found.otherActions.isNotEmpty()) {
            Section(if (tasks.isEmpty()) "Việc trong ghi chú" else "Việc khác trong ghi chú")
            MarkdownText(found.otherActions.toMarkdown())
        }
        if (tasks.isNotEmpty()) {
            Section("Đề xuất giao việc")
            tasks.forEach { t ->
                ApprovalCard(t.task, "Giao cho ${t.name?.takeIf { it.isNotBlank() } ?: t.email}" +
                    (dueLabel(t.due)?.let { " · hạn $it" } ?: "") + " · " + where(t.noteId), t.id in chosen, blocked[t.id]) { toggle(t.id, it) }
            }
        }
        if (reminders.isNotEmpty()) {
            Section("Đề xuất nhắc bạn")
            reminders.forEach { r ->
                ApprovalCard(r.text, "Nhắc lúc ${NoteText.formatTime(parseInstant(r.at)!!)} · " + where(r.noteId), r.id in chosen, blocked[r.id]) { toggle(r.id, it) }
            }
        }
        if (found.gaps.isNotEmpty()) {
            Section("Chỗ còn chưa rõ")
            MarkdownText(found.gaps.joinToString("\n") { "- **${it.topic}**: ${it.reason}" })
        }
        if (quiz.isNotEmpty()) {
            val open = quiz.map { it.id }.filter { it !in blocked }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Section("${quiz.size} câu hỏi ôn")
                if (open.isNotEmpty()) {
                    val every = open.all { it in chosen }
                    TextButton(onClick = { picked.removeAll(open); if (!every) picked.addAll(open) }) {
                        Text(if (every) "Bỏ chọn hết" else "Chọn hết")
                    }
                }
            }
            quiz.forEachIndexed { i, q -> QuizCard(i, q, q.id in chosen, blocked[q.id]) { toggle(q.id, it) } }
        }
    }
    notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    if (all.isNotEmpty()) Text(
        "Mục được duyệt sẽ ghi vào ghi chú tương ứng, lời nhắc đặt trên máy này.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = { onDismiss(output) }, enabled = !saving, modifier = Modifier.weight(1f)) {
            Text(if (all.isNotEmpty()) "Bỏ qua" else "Xong")
        }
        if (all.isNotEmpty()) Button(
            onClick = {
                onAccept(output, AgentApproval(edits.filter { it.id in chosen }, tasks.filter { it.id in chosen }, reminders.filter { it.id in chosen }, quiz.filter { it.id in chosen }))
            },
            enabled = chosen.isNotEmpty() && !saving, modifier = Modifier.weight(2f),
        ) { Text("Duyệt ${chosen.size} mục") }
    }
}

@Composable
private fun Section(title: String) = Text(title, style = MaterialTheme.typography.titleMedium)

/** Câu hỏi ôn: đáp án ẩn sẵn để tự trả lời trước, ô chọn quyết định có thêm vào ghi chú không. */
@Composable
private fun QuizCard(index: Int, q: QuestionChoice, checked: Boolean, blocked: String?, onChecked: (Boolean) -> Unit) {
    var open by rememberSaveable(q.id, q.item.question) { mutableStateOf(false) }
    val level = LEVELS.firstOrNull { it.first == q.item.level }?.second ?: q.item.level
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth().clickable { open = !open },
    ) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)) {
            Checkbox(checked = checked, onCheckedChange = onChecked, enabled = blocked == null)
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${index + 1}. $level", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                MarkdownText(q.item.question, selectable = false)
                if (open) MarkdownText("**Đáp án:** ${q.item.answer}", selectable = false)
                else Text("Chạm để xem đáp án", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                blocked?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}
