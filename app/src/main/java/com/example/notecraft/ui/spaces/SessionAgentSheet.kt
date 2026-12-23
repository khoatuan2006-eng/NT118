package com.example.notecraft.ui.spaces

import androidx.compose.foundation.layout.width
import androidx.compose.material3.SegmentedButton
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.example.notecraft.ui.components.NcIcons
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.provider.CalendarContract
import com.example.notecraft.data.remote.SessionIdea
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.notecraft.R
import com.example.notecraft.data.AgentEvent
import com.example.notecraft.data.SpaceRepository
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.AgentRun
import com.example.notecraft.data.remote.PostCommentDto
import com.example.notecraft.data.remote.ReminderProposal
import com.example.notecraft.data.remote.SessionDetailResponse
import com.example.notecraft.data.remote.SpacePostDto
import com.example.notecraft.data.sync.photoNames
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.components.AssistantButton
import com.example.notecraft.ui.components.EmptyState
import com.example.notecraft.ui.components.LoadingState
import com.example.notecraft.ui.components.MarkdownText
import com.example.notecraft.ui.theme.Spacing
import com.example.notecraft.util.NoteText
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal data class SessionAiMode(
    val id: String,
    val label: String,
    val request: String,
    val skillSlug: String? = null,
    val skillPrompt: String? = null,
)

internal val BUILTIN_SESSION_MODES = listOf(
    SessionAiMode(
        id = "general",
        label = "Chung",
        request = "Tổng hợp các ghi chú theo chủ đề. Gộp ý trùng, ghi nguồn, nêu thông tin khác nhau cần xác nhận. Chỉ liệt kê việc cần làm, người phụ trách và thời hạn nếu có trong ghi chú.",
    ),
    SessionAiMode(
        id = "study",
        label = "Buổi học",
        request = "Tổng hợp buổi học này thành bản chốt chuẩn (Tóm tắt, Kiến thức & Công thức LaTeX, Câu hỏi tự ôn) và kiểm tra mọi mâu thuẫn giữa các ghi chú.",
        skillPrompt = "Chế độ BUỔI HỌC: giữ chính xác mọi công thức toán trong cặp \$\$...\$\$, liệt kê rõ các điểm ghi lệch nhau (ngày thi, công thức, định nghĩa) vào conflicts, và thêm mục 'Câu hỏi tự ôn' gồm 3-5 câu ngắn gọn ở cuối bản tổng hợp.",
    ),
    SessionAiMode(
        id = "meeting",
        label = "Cuộc họp",
        request = "Chốt biên bản cuộc họp từ các ghi chú trong buổi (Quyết định đã chốt, Việc cần làm kèm người phụ trách & hạn) và kiểm tra mâu thuẫn ngày tháng/số liệu.",
        skillPrompt = "Chế độ CUỘC HỌP: cấu trúc bản tổng hợp gồm 3 phần rõ ràng: 1) Quyết định đã chốt, 2) Việc cần làm (ai làm, hạn nào), 3) Điểm cần xác nhận lại (nêu rõ mọi hạn chót/số liệu ghi lệch nhau trong conflicts).",
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionAgentSheet(
    posts: List<SpacePostDto>,
    sessionId: String,
    sessionTitle: String,
    repo: SpaceRepository,
    isHost: Boolean,
    sessionOpen: Boolean = false,
    autoStart: Boolean = false,
    onDismiss: () -> Unit,
    onApplyMaster: suspend (masterMarkdown: String, outputId: String?, review: List<SessionIdea>, versions: Map<String, String>?) -> Unit,
    onSavePersonal: suspend (masterMarkdown: String) -> Unit,
) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val steps = remember { mutableStateListOf<String>() }
    var modes by remember { mutableStateOf(BUILTIN_SESSION_MODES) }
    var selectedMode by remember { mutableStateOf(BUILTIN_SESSION_MODES.first()) }
    var running by remember { mutableStateOf(false) }
    var finishedRun by remember { mutableStateOf<AgentRun?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var acting by remember { mutableStateOf(false) }
    var autoStarted by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val dynamic = runCatching { container.agents.skills() }.getOrDefault(emptyList()).map {
            SessionAiMode(
                id = "sys:${it.slug}",
                label = "@${it.title}",
                request = "Tổng hợp buổi '$sessionTitle' theo quy trình @${it.title} và kiểm tra các điểm ghi lệch nhau giữa các ghi chú.",
                skillSlug = it.slug,
            )
        }
        modes = BUILTIN_SESSION_MODES + dynamic
    }

    fun startRun(mode: SessionAiMode) {
        if (running) return
        scope.launch {
            steps.clear()
            finishedRun = null
            error = null
            running = true
            try {
                container.agents.runSession(
                    sessionId = sessionId,
                    request = mode.request,
                    skillSlug = mode.skillSlug,
                    skillPrompt = mode.skillPrompt,
                ).collect { ev ->
                    when (ev) {
                        is AgentEvent.Started -> steps += "Thư ký AI đã nhận việc"
                        is AgentEvent.Waiting -> steps += "AI đang bận, sẽ tự làm tiếp sau ${ev.wait.seconds} giây"
                        is AgentEvent.Step -> {
                            val label = when {
                                ev.step.kind == "tool" && ev.step.tool == "read_session_posts" -> "Đang đọc các ghi chú được góp"
                                ev.step.kind == "tool" && ev.step.tool == "search_notes" -> "Đang đối chiếu với ghi chú cũ"
                                ev.step.kind == "tool" && ev.step.tool == "propose_session_master" -> "Đang soạn bản tổng hợp"
                                ev.step.kind == "tool" && ev.step.tool == "create_reminder" -> "Đang đề xuất lịch nhắc"
                                ev.step.kind == "model" -> "Đang so sánh các ý"
                                else -> return@collect
                            }
                            steps += label
                        }
                        is AgentEvent.Finished -> {
                            finishedRun = ev.run
                            if (ev.run.status != "done" || ev.run.output == null) {
                                error = "Thư ký AI chưa tổng hợp xong (${ev.run.reason ?: ev.run.status}). Hãy thử lại."
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                error = friendlyError(e)
            } finally {
                running = false
            }
        }
    }

    LaunchedEffect(autoStart) {
        if (autoStart && !autoStarted) {
            autoStarted = true
            startRun(selectedMode)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            IconLabel(
                NcIcons.Summary,
                "Thư ký AI · $sessionTitle",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                iconSize = 20.dp,
            )

            // Chỉ chọn chế độ trước khi chạy; đang chạy hoặc đã có kết quả thì ẩn cho gọn.
            if (!running && finishedRun == null) {
                var showMoreModes by remember { mutableStateOf(selectedMode !in BUILTIN_SESSION_MODES) }
                val extraModes = modes - BUILTIN_SESSION_MODES.toSet()
                Text(
                    "Tổng hợp theo kiểu:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.material3.SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    BUILTIN_SESSION_MODES.forEachIndexed { i, mode ->
                        SegmentedButton(
                            selected = selectedMode.id == mode.id,
                            onClick = { selectedMode = mode },
                            shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(i, BUILTIN_SESSION_MODES.size),
                        ) { Text(mode.label) }
                    }
                }
                if (extraModes.isNotEmpty()) {
                    TextButton(
                        onClick = { showMoreModes = !showMoreModes },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    ) { Text(if (showMoreModes) "Ẩn quy trình riêng" else "Quy trình riêng của bạn (${extraModes.size})") }
                    if (showMoreModes) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(extraModes, key = { it.id }) { mode ->
                                FilterChip(
                                    selected = selectedMode.id == mode.id,
                                    onClick = { selectedMode = mode },
                                    label = { Text(mode.label.removePrefix("@")) },
                                )
                            }
                        }
                    }
                }
                Button(
                    onClick = { startRun(selectedMode) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Bắt đầu tổng hợp")
                }
            }

            // Chỉ hiện bước đang làm cạnh vòng xoay; xong thì ẩn hết.
            if (running) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(steps.lastOrNull()?.plus("…") ?: "Đang chuẩn bị…", style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (error != null) {
                Text(error!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { startRun(selectedMode) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Thử lại")
                }
            }

            val output = finishedRun?.output
            val content = output?.content
            val masterProposal = content?.sessionMasters?.firstOrNull { it.sessionId == sessionId }
            var review by remember(output?.id) { mutableStateOf(masterProposal?.ideas.orEmpty().map {
                it.copy(choice = if (it.options.size > 1) -3 else 0)
            }) }
            val read = masterProposal?.readIds.orEmpty().toSet()
            val upToDate = read == posts.map { it.id }.toSet() && posts.all {
                it.visibility == "legacy" || masterProposal?.readVersions?.get(it.id) == it.revision
            }
            val ready = review.isNotEmpty() && review.all { it.ready() } && upToDate
            val masterMarkdown = if (review.isEmpty()) masterProposal?.masterMarkdown ?: content?.masterMarkdown else review.markdown()
            val conflicts = (masterProposal?.conflicts ?: content?.conflicts).orEmpty()
            val reminders = content?.reminders.orEmpty()

            if (output != null && content != null) {
                if (!content.summary.isNullOrBlank()) {
                    Text(content.summary, style = MaterialTheme.typography.bodyMedium)
                }

                // Đã có danh sách ý thì các ô "Cần chốt" bên dưới đã nêu từng chỗ lệch kèm nguồn: không lặp lại.
                if (conflicts.isNotEmpty() && review.isEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconLabel(
                                NcIcons.Warning,
                                "Phát hiện thông tin ghi lệch nhau (${conflicts.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            conflicts.forEach { item ->
                                Text(
                                    "• $item",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }

                Text(
                    "Đã đọc " + read.size + "/" + posts.size + " ghi chú · chỉ đọc chữ, không đọc ảnh hay ghi âm.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!upToDate || review.isEmpty()) {
                    val changed = posts.count {
                        it.visibility != "legacy" && it.id in read && masterProposal?.readVersions?.get(it.id) != it.revision
                    }
                    val added = posts.count { it.id !in read }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                when {
                                    review.isEmpty() -> "Bản nháp chưa có danh sách ý để chốt."
                                    changed + added > 0 -> buildString {
                                        append("Sau khi Thư ký đọc, ")
                                        if (changed > 0) append("$changed ghi chú đã được sửa")
                                        if (changed > 0 && added > 0) append(" và ")
                                        if (added > 0) append("$added ghi chú mới được góp")
                                        append(".")
                                    }
                                    else -> "Có ghi chú đã gỡ khỏi buổi sau khi Thư ký đọc."
                                } + if (sessionOpen) " Buổi còn mở nên mọi người vẫn sửa được; đóng buổi trước để chốt ổn định." else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            TextButton(
                                enabled = !acting && !running,
                                onClick = { startRun(selectedMode) },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            ) { Text("Tổng hợp lại với bản mới nhất") }
                        }
                    }
                }
                if (!masterMarkdown.isNullOrBlank()) {
                    if (review.isNotEmpty()) {
                        if (isHost && review.any { !it.ready() }) Text("Xác nhận từng điểm lệch hoặc chọn Chưa xác định trước khi công bố.")
                        IdeaCards(review, posts, if (!isHost || acting) null else { index, value ->
                            review = review.toMutableList().also { it[index] = value }
                        })
                    } else Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(Spacing.md)) {
                            Text(
                                "Xem trước Bản tổng hợp chuẩn",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(6.dp))
                            RichSessionContent(markdown = masterMarkdown, repo = repo)
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        if (isHost) {
                            Button(
                                enabled = !acting && ready,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        acting = true
                                        try {
                                            onApplyMaster(masterMarkdown, output.id, review, masterProposal?.readVersions)
                                        } catch (e: Exception) {
                                            error = friendlyError(e)
                                        } finally {
                                            acting = false
                                        }
                                    }
                                },
                            ) { Text("Công bố") }
                        }
                        OutlinedButton(
                            enabled = !acting,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    acting = true
                                    try {
                                        onSavePersonal(masterMarkdown)
                                    } catch (e: Exception) {
                                        error = friendlyError(e)
                                    } finally {
                                        acting = false
                                    }
                                }
                            },
                        ) { Text("Lưu sổ riêng") }
                    }
                    TextButton(
                        enabled = !acting && !running,
                        onClick = { startRun(selectedMode) },
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Text("Tổng hợp lại")
                    }
                }

                if (reminders.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Đề xuất nhắc lịch", style = MaterialTheme.typography.titleSmall)
                    reminders.forEach { r ->
                        ReminderRow(r) {
                            val startMs = runCatching { Instant.parse(r.at).toEpochMilli() }
                                .getOrElse { System.currentTimeMillis() + 3_600_000L }
                            val intent = Intent(Intent.ACTION_INSERT).apply {
                                data = CalendarContract.Events.CONTENT_URI
                                putExtra(CalendarContract.Events.TITLE, r.text)
                                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
                                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMs + 3_600_000L)
                            }
                            runCatching { context.startActivity(intent) }
                        }
                    }
                }
            }

            Spacer(Modifier.height(Spacing.lg))
        }
    }
}

@Composable
internal fun ReminderRow(reminder: ReminderProposal, onAddCalendar: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Column(Modifier.weight(1f)) {
            Text(reminder.text, style = MaterialTheme.typography.bodyMedium)
            Text(
                reminder.at,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onAddCalendar) { Text("Đặt lịch") }
    }
}
