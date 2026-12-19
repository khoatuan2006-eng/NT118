package com.example.notecraft.ui.spaces

import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.notecraft.R
import com.example.notecraft.data.AgentEvent
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.AgentRun
import com.example.notecraft.data.remote.PostCommentDto
import com.example.notecraft.data.remote.ReminderProposal
import com.example.notecraft.data.remote.SessionDetailResponse
import com.example.notecraft.data.remote.SpacePostDto
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.components.AssistantButton
import com.example.notecraft.ui.components.EmptyState
import com.example.notecraft.ui.components.LoadingState
import com.example.notecraft.ui.components.MarkdownText
import com.example.notecraft.ui.theme.Spacing
import com.example.notecraft.util.NoteText
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionFeedScreen(
    sessionId: String,
    formulaResult: String?,
    onFormulaConsumed: () -> Unit,
    onInsertFormula: (contextTitle: String?) -> Unit,
    onOpenNote: (String) -> Unit,
    onBack: () -> Unit,
) {
    val container = appContainer()
    val repo = container.spaces
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var detail by remember { mutableStateOf<SessionDetailResponse?>(null) }
    var loading by remember { mutableStateOf(true) }
    var showCreatePost by rememberSaveable { mutableStateOf(false) }
    var draftTitle by rememberSaveable { mutableStateOf("") }
    var draftContent by rememberSaveable { mutableStateOf("") }
    var showEditMaster by remember { mutableStateOf(false) }
    var showAgentSheet by remember { mutableStateOf(false) }
    var commentPost by remember { mutableStateOf<SpacePostDto?>(null) }
    var reportTargetId by remember { mutableStateOf<String?>(null) }

    suspend fun fetchQuietly(showSpinner: Boolean) {
        if (showSpinner) loading = true
        try {
            detail = repo.getSession(sessionId)
        } catch (e: Exception) {
            if (showSpinner || detail == null) snackbar.showSnackbar(friendlyError(e))
        } finally {
            if (showSpinner) loading = false
        }
    }

    // Tự làm mới nhẹ mỗi 15 giây khi đang mở Buổi (thuần REST, khớp HTTPS LAN).
    LaunchedEffect(sessionId) {
        fetchQuietly(showSpinner = true)
        while (true) {
            delay(15_000L)
            fetchQuietly(showSpinner = false)
        }
    }

    // Nhận LaTeX từ màn hình quét công thức (FormulaScreen) chèn thẳng vào nháp thẻ mới.
    LaunchedEffect(formulaResult) {
        val latex = formulaResult ?: return@LaunchedEffect
        val block = "$$$latex$$"
        draftContent = if (draftContent.isBlank()) block else "$draftContent\n$block"
        showCreatePost = true
        onFormulaConsumed()
    }

    val current = detail
    val isHost = current?.myRole == "host"
    val writable = current != null && !current.session.isArchived && !current.session.isLocked

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                title = {
                    Column {
                        Text(
                            current?.session?.title ?: "Buổi học / họp",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (current != null) {
                            Text(
                                current.spaceName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    if (current != null && current.posts.isNotEmpty()) {
                        AssistantButton(onClick = { showAgentSheet = true })
                    }
                    IconButton(
                        onClick = { scope.launch { fetchQuietly(showSpinner = true) } },
                        enabled = !loading,
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Làm mới")
                    }
                },
            )
        },
        floatingActionButton = {
            if (writable) {
                ExtendedFloatingActionButton(
                    onClick = { showCreatePost = true },
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text("Thả thẻ", fontWeight = FontWeight.SemiBold) },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            when {
                loading && current == null -> LoadingState("Đang tải buổi")
                current == null -> EmptyState(
                    icon = painterResource(R.drawable.ic_notes_all),
                    title = "Không tải được buổi này",
                    body = "Kiểm tra kết nối mạng hoặc thử tải lại.",
                    action = {
                        FilledTonalButton(onClick = { scope.launch { fetchQuietly(true) } }) {
                            Text("Thử lại")
                        }
                    },
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(
                        start = Spacing.lg,
                        end = Spacing.lg,
                        top = Spacing.sm,
                        bottom = 96.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    item(key = "master") {
                        MasterNoteCard(
                            markdown = current.session.masterMarkdown,
                            isHost = isHost && writable,
                            canSummarize = current.posts.isNotEmpty(),
                            onEdit = { showEditMaster = true },
                            onSummarizeAi = { showAgentSheet = true },
                            onFork = {
                                scope.launch {
                                    try {
                                        val forked = repo.forkMaster(sessionId)
                                        val res = snackbar.showSnackbar(
                                            "Đã lưu bản tổng hợp về sổ riêng",
                                            actionLabel = "Mở ngay",
                                            duration = SnackbarDuration.Short,
                                        )
                                        if (res == SnackbarResult.ActionPerformed) onOpenNote(forked.noteId)
                                    } catch (e: Exception) {
                                        snackbar.showSnackbar(friendlyError(e))
                                    }
                                }
                            },
                        )
                    }

                    if (current.posts.isEmpty()) {
                        item(key = "empty") {
                            Card(
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    Modifier.padding(Spacing.xl).fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text("Chưa có thẻ ghi chú nào", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "Bấm \"Thả thẻ\" để góp ý chính hoặc quét công thức lên buổi này.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else {
                        items(current.posts, key = { it.id }) { post ->
                            PostCard(
                                post = post,
                                canDelete = post.authorUid == repo.currentUid || isHost,
                                onToggleVote = {
                                    scope.launch {
                                        try {
                                            val result = repo.toggleVote(post.id)
                                            detail = detail?.copy(
                                                posts = detail!!.posts.map {
                                                    if (it.id == post.id) {
                                                        it.copy(upvoteCount = result.upvoteCount, votedByMe = result.voted)
                                                    } else it
                                                }.sortedByDescending { it.upvoteCount },
                                            )
                                        } catch (e: Exception) {
                                            snackbar.showSnackbar(friendlyError(e))
                                        }
                                    }
                                },
                                onComment = { commentPost = post },
                                onFork = {
                                    scope.launch {
                                        try {
                                            val forked = repo.forkPost(post.id)
                                            val res = snackbar.showSnackbar(
                                                "Đã lưu về sổ riêng",
                                                actionLabel = "Mở ngay",
                                                duration = SnackbarDuration.Short,
                                            )
                                            if (res == SnackbarResult.ActionPerformed) onOpenNote(forked.noteId)
                                        } catch (e: Exception) {
                                            snackbar.showSnackbar(friendlyError(e))
                                        }
                                    }
                                },
                                onDelete = {
                                    scope.launch {
                                        try {
                                            repo.deletePost(post.id)
                                            fetchQuietly(showSpinner = false)
                                        } catch (e: Exception) {
                                            snackbar.showSnackbar(friendlyError(e))
                                        }
                                    }
                                },
                                onReport = { reportTargetId = post.id },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreatePost) {
        CreatePostDialog(
            title = draftTitle,
            content = draftContent,
            onTitleChange = { draftTitle = it },
            onContentChange = { draftContent = it },
            onScanFormula = { onInsertFormula(current?.session?.title) },
            onDismiss = { showCreatePost = false },
            onSubmit = {
                try {
                    repo.createPost(sessionId, draftTitle, draftContent)
                    draftTitle = ""
                    draftContent = ""
                    showCreatePost = false
                    fetchQuietly(showSpinner = false)
                    null
                } catch (e: Exception) {
                    friendlyError(e)
                }
            },
        )
    }

    if (showEditMaster && current != null) {
        EditMasterDialog(
            initial = current.session.masterMarkdown.orEmpty(),
            onDismiss = { showEditMaster = false },
            onSubmit = { markdown ->
                try {
                    repo.updateMaster(sessionId, markdown)
                    showEditMaster = false
                    fetchQuietly(showSpinner = false)
                    null
                } catch (e: Exception) {
                    friendlyError(e)
                }
            },
        )
    }

    commentPost?.let { post ->
        CommentsSheet(
            post = post,
            onDismiss = { commentPost = null },
            onLoad = { repo.listComments(post.id) },
            onSend = { text ->
                val created = repo.createComment(post.id, text)
                fetchQuietly(showSpinner = false)
                created
            },
        )
    }

    reportTargetId?.let { targetId ->
        ReportDialog(
            onDismiss = { reportTargetId = null },
            onSubmit = { reason ->
                try {
                    repo.report("post", targetId, reason)
                    reportTargetId = null
                    scope.launch { snackbar.showSnackbar("Đã gửi báo cáo cho quản trị viên.") }
                    null
                } catch (e: Exception) {
                    friendlyError(e)
                }
            },
        )
    }

    if (showAgentSheet && current != null) {
        SessionAgentSheet(
            sessionId = sessionId,
            sessionTitle = current.session.title,
            isHost = isHost && writable,
            onDismiss = { showAgentSheet = false },
            onApplyMaster = { masterMarkdown, outputId ->
                repo.updateMaster(sessionId, masterMarkdown)
                if (outputId != null) {
                    runCatching { container.agents.decide(outputId, accepted = true) }
                }
                showAgentSheet = false
                fetchQuietly(showSpinner = false)
                snackbar.showSnackbar("Đã ghim bản tổng hợp chuẩn lên đầu buổi.")
            },
            onSavePersonal = { masterMarkdown ->
                val saved = container.notes.save(
                    NoteEntity(
                        userId = container.auth.uid,
                        title = "${current.session.title} (AI tổng hợp)",
                        content = masterMarkdown,
                    ),
                )
                showAgentSheet = false
                val res = snackbar.showSnackbar(
                    "Đã lưu bản tổng hợp về sổ riêng",
                    actionLabel = "Mở ngay",
                    duration = SnackbarDuration.Short,
                )
                if (res == SnackbarResult.ActionPerformed) onOpenNote(saved.id)
            },
        )
    }
}

@Composable
private fun MasterNoteCard(
    markdown: String?,
    isHost: Boolean,
    canSummarize: Boolean,
    onEdit: () -> Unit,
    onSummarizeAi: () -> Unit,
    onFork: () -> Unit,
) {
    val hasContent = !markdown.isNullOrBlank()
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Spacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Bản tổng hợp chuẩn",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f),
                )
                if (isHost) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Edit, contentDescription = "Sửa bản tổng hợp", modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (hasContent) {
                Spacer(Modifier.height(6.dp))
                MarkdownText(markdown = markdown!!, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    TextButton(onClick = onFork) { Text("Fork về sổ riêng") }
                    if (canSummarize) {
                        TextButton(onClick = onSummarizeAi) { Text("Tổng hợp lại bằng AI") }
                    }
                }
            } else {
                Spacer(Modifier.height(4.dp))
                Text(
                    if (isHost) "Chưa có bản chốt. Bấm bút để tự viết hoặc dùng AI gom từ các thẻ bên dưới."
                    else "Chủ phòng chưa ghim bản tổng hợp chuẩn cho buổi này.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                if (canSummarize) {
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = onSummarizeAi) {
                        Text("✨ Tổng hợp buổi bằng AI")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionAgentSheet(
    sessionId: String,
    sessionTitle: String,
    isHost: Boolean,
    onDismiss: () -> Unit,
    onApplyMaster: suspend (masterMarkdown: String, outputId: String?) -> Unit,
    onSavePersonal: suspend (masterMarkdown: String) -> Unit,
) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val steps = remember { mutableStateListOf<String>() }
    var running by remember { mutableStateOf(true) }
    var finishedRun by remember { mutableStateOf<AgentRun?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var acting by remember { mutableStateOf(false) }

    LaunchedEffect(sessionId) {
        steps.clear()
        error = null
        running = true
        try {
            container.agents.runSession(sessionId).collect { ev ->
                when (ev) {
                    is AgentEvent.Started -> steps += "Đã giao việc cho Thư ký buổi học / họp"
                    is AgentEvent.Step -> {
                        val label = when {
                            ev.step.kind == "tool" && ev.step.tool == "read_session_posts" -> "Đọc toàn bộ thẻ ghi chú trong buổi"
                            ev.step.kind == "tool" && ev.step.tool == "search_notes" -> "Đối chiếu với ghi chú cũ liên quan"
                            ev.step.kind == "tool" && ev.step.tool == "propose_session_master" -> "Soạn bản tổng hợp chuẩn & kiểm tra lệch thông tin"
                            ev.step.kind == "tool" && ev.step.tool == "create_reminder" -> "Đề xuất lịch nhắc hạn chót"
                            ev.step.kind == "model" -> "Đang phân tích (bước ${ev.step.seq})..."
                            else -> return@collect
                        }
                        steps += label
                    }
                    is AgentEvent.Finished -> {
                        finishedRun = ev.run
                        if (ev.run.status != "done" || ev.run.output == null) {
                            error = "Agent chưa hoàn tất tổng hợp (${ev.run.reason ?: ev.run.status})."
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

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text("Thư ký AI — $sessionTitle", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            if (steps.isNotEmpty()) {
                steps.forEach { step ->
                    Text("• $step", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (running) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Đang tổng hợp thẻ và đối chiếu mâu thuẫn...", style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (error != null) {
                Text(error!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }

            val output = finishedRun?.output
            val content = output?.content
            val masterProposal = content?.sessionMasters?.firstOrNull()
            val masterMarkdown = masterProposal?.masterMarkdown ?: content?.masterMarkdown
            val conflicts = (masterProposal?.conflicts ?: content?.conflicts).orEmpty()
            val reminders = content?.reminders.orEmpty()

            if (output != null && content != null) {
                if (!content.summary.isNullOrBlank()) {
                    Text(content.summary, style = MaterialTheme.typography.bodyMedium)
                }

                if (conflicts.isNotEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "⚠️ Phát hiện thông tin ghi lệch nhau (${conflicts.size})",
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

                if (!masterMarkdown.isNullOrBlank()) {
                    Card(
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
                            MarkdownText(markdown = masterMarkdown, modifier = Modifier.fillMaxWidth())
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        if (isHost) {
                            Button(
                                enabled = !acting,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        acting = true
                                        try {
                                            onApplyMaster(masterMarkdown, output.id)
                                        } catch (e: Exception) {
                                            error = friendlyError(e)
                                        } finally {
                                            acting = false
                                        }
                                    }
                                },
                            ) { Text("Duyệt & Ghim") }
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
private fun ReminderRow(reminder: ReminderProposal, onAddCalendar: () -> Unit) {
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

@Composable
private fun PostCard(
    post: SpacePostDto,
    canDelete: Boolean,
    onToggleVote: () -> Unit,
    onComment: () -> Unit,
    onFork: () -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Spacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(post.authorName, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    post.createdAt?.let {
                        Text(
                            NoteText.formatTime(it),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Tùy chọn thẻ")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Báo cáo nội dung") },
                            onClick = { menuOpen = false; onReport() },
                        )
                        if (canDelete) {
                            DropdownMenuItem(
                                text = { Text("Xóa thẻ") },
                                leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                onClick = { menuOpen = false; onDelete() },
                            )
                        }
                    }
                }
            }
            if (post.title.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(post.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            MarkdownText(markdown = post.content, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(onClick = onToggleVote) {
                    Icon(
                        Icons.Filled.ThumbUp,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (post.votedByMe) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("${post.upvoteCount}")
                }
                TextButton(onClick = onComment) {
                    Text("Bình luận (${post.commentCount})")
                }
                TextButton(onClick = onFork) {
                    Text("Fork")
                }
            }
        }
    }
}

@Composable
private fun CreatePostDialog(
    title: String,
    content: String,
    onTitleChange: (String) -> Unit,
    onContentChange: (String) -> Unit,
    onScanFormula: () -> Unit,
    onDismiss: () -> Unit,
    onSubmit: suspend () -> String?,
) {
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Thả thẻ ghi chú") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = onTitleChange,
                    label = { Text("Tiêu đề (tùy chọn)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { onContentChange(it); error = null },
                    label = { Text("Nội dung Markdown / LaTeX") },
                    placeholder = { Text("Ghi nhanh ý chính, công thức bọc trong $$...$$") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = onScanFormula) {
                    Icon(painterResource(R.drawable.ic_formula), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Quét công thức chèn vào thẻ")
                }
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    scope.launch {
                        saving = true
                        error = onSubmit()
                        saving = false
                    }
                },
            ) { Text("Đăng") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
    )
}

@Composable
private fun EditMasterDialog(
    initial: String,
    onDismiss: () -> Unit,
    onSubmit: suspend (String) -> String?,
) {
    var text by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bản tổng hợp chuẩn") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    label = { Text("Markdown / LaTeX") },
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    scope.launch {
                        saving = true
                        error = onSubmit(text)
                        saving = false
                    }
                },
            ) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommentsSheet(
    post: SpacePostDto,
    onDismiss: () -> Unit,
    onLoad: suspend () -> List<PostCommentDto>,
    onSend: suspend (String) -> PostCommentDto,
) {
    var comments by remember { mutableStateOf<List<PostCommentDto>>(emptyList()) }
    var input by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(post.id) {
        loading = true
        try {
            comments = onLoad()
        } catch (e: Exception) {
            error = friendlyError(e)
        } finally {
            loading = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm)) {
            Text(
                post.title.ifBlank { "Hỏi đáp trên thẻ" },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Spacing.sm))
            if (loading) {
                Text("Đang tải bình luận...", style = MaterialTheme.typography.bodySmall)
            } else if (comments.isEmpty()) {
                Text(
                    "Chưa có bình luận nào. Hỏi ngay chỗ chưa hiểu nhé.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                comments.forEach { c ->
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(c.authorName, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Text(c.content, style = MaterialTheme.typography.bodyMedium)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            if (error != null) {
                Spacer(Modifier.height(4.dp))
                Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(Spacing.sm))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; error = null },
                    placeholder = { Text("Viết câu hỏi hoặc góp ý...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = !sending && input.isNotBlank(),
                    onClick = {
                        scope.launch {
                            sending = true
                            try {
                                val created = onSend(input)
                                comments = comments + created
                                input = ""
                            } catch (e: Exception) {
                                error = friendlyError(e)
                            } finally {
                                sending = false
                            }
                        }
                    },
                ) { Text("Gửi") }
            }
            Spacer(Modifier.height(Spacing.lg))
        }
    }
}

@Composable
private fun ReportDialog(
    onDismiss: () -> Unit,
    onSubmit: suspend (String) -> String?,
) {
    var reason by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Báo cáo nội dung") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it; error = null },
                    label = { Text("Lý do báo cáo") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    scope.launch {
                        saving = true
                        error = onSubmit(reason)
                        saving = false
                    }
                },
            ) { Text("Gửi") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
    )
}
