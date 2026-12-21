package com.example.notecraft.ui.editor

import com.example.notecraft.ui.components.NcIcons
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.example.notecraft.util.TrashPolicy
import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.notecraft.ui.components.LoadingState
import com.example.notecraft.ui.theme.Spacing
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import com.example.notecraft.ui.components.AssistantButton
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.key.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.notecraft.ui.appContainer
import androidx.compose.ui.res.painterResource
import com.example.notecraft.R
import com.example.notecraft.ui.theme.PinnedTint
import com.example.notecraft.ui.theme.folderTone
import com.example.notecraft.util.NoteText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    formulaResult: String?,
    onFormulaConsumed: () -> Unit,
    onInsertFormula: (noteTitle: String?) -> Unit,
    insertedText: String?,
    onInsertedTextConsumed: () -> Unit,
    onAskAi: (String?) -> Unit,
    onBack: () -> Unit,
) {
    val container = appContainer()
    val vm: NoteEditorViewModel = viewModel(
        factory = viewModelFactory { initializer { NoteEditorViewModel(container, createSavedStateHandle()) } }
    )
    val context = LocalContext.current
    val folders by vm.folders.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var tab by remember { mutableIntStateOf(0) }          // 0 = Soạn, 1 = Xem trước
    var menuOpen by remember { mutableStateOf(false) }
    var printRequest by remember { mutableStateOf(false) }
    var outline by remember { mutableStateOf(false) }
    val showOutline = { tab = 1; outline = true }
    var diagrams by remember { mutableStateOf(false) }
    val capture = rememberCapture(vm)
    LaunchedEffect(tab) {
        if (tab == 0) {
            printRequest = false
            outline = false
        }
    }
    var reminderDialog by remember { mutableStateOf(false) }
    var categoryDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var showSendToSession by remember { mutableStateOf(false) }
    var linked by remember(vm) { mutableStateOf(emptyList<com.example.notecraft.data.remote.NotebookLink>()) }
    LaunchedEffect(vm.currentNoteId, showSendToSession) {
        val id = vm.currentNoteId
        if (vm.canShare && id != null && !showSendToSession) {
            runCatching { container.spaces.notebookLinks(id) }.onSuccess { linked = it }
        }
    }
    fun prepareContribution() {
        vm.saveThen { if (it != null) showSendToSession = true }
    }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    // Ghi chú chỉ được xem: luôn ở chế độ Xem.
    LaunchedEffect(vm.loaded, vm.readOnly) { if (vm.readOnly) tab = 1 }
    // Bị thu hồi quyền, đã rời, hoặc chủ đã xóa ghi chú: báo rồi đóng.
    LaunchedEffect(vm.gone) {
        if (vm.gone) {
            android.widget.Toast.makeText(context, "Ghi chú không còn được chia sẻ với bạn", android.widget.Toast.LENGTH_LONG).show()
            onBack()
        }
    }

    // Nhận LaTeX từ màn hình công thức
    LaunchedEffect(formulaResult) {
        if (formulaResult != null) {
            vm.insertLatex(formulaResult)
            onFormulaConsumed()
            tab = 0
        }
    }

    // Nhận nội dung từ chatbot AI
    LaunchedEffect(insertedText) {
        if (insertedText != null) {
            vm.insertText(insertedText)
            onInsertedTextConsumed()
            tab = 0
        }
    }

    val close = { vm.saveAndClose(onBack) }
    BackHandler(onBack = close)

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) vm.export(context.contentResolver, uri)
    }
    var requestedTimes by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<LongArray?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) requestedTimes?.let { vm.setReminders(it.toList()) } else showSettings = true
        requestedTimes = null
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                navigationIcon = {
                    IconButton(onClick = close) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                title = {
                    BoxWithConstraints {
                        val scale = LocalDensity.current.fontScale
                        if (vm.readOnly) {
                            Text("Chỉ xem", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        } else if (maxWidth < (85 * scale).dp) {
                            TextButton(
                                onClick = { tab = 1 - tab },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                            ) {
                                Text(if (tab == 0) "Xem" else "Soạn", maxLines = 1)
                            }
                        } else {
                            EditorModePill(tab = tab, compact = maxWidth < (158 * scale).dp, onSelect = { tab = it })
                        }
                    }
                },
                actions = {
                    AssistantButton(onClick = { vm.saveThen(onAskAi) })
                    IconButton(onClick = vm::togglePin) {
                        if (vm.pinned) Icon(Icons.Filled.Star, contentDescription = "Bỏ ghim", tint = PinnedTint)
                        else Icon(Icons.Outlined.Star, contentDescription = "Ghim", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = {
                        reminderDialog = true
                    }) {
                        Icon(
                            Icons.Filled.Notifications,
                            contentDescription = "Nhắc ôn tập",
                            tint = if (vm.reminderAt != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Thêm")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (vm.canShare) DropdownMenuItem(
                                text = { Text("Chia sẻ") },
                                leadingIcon = { Icon(rememberVectorPainter(NcIcons.People), null) },
                                enabled = vm.loaded,
                                onClick = { menuOpen = false; vm.openSharing() },
                            )
                            if (vm.canShare) DropdownMenuItem(
                                text = { Text("Liên kết với buổi…") },
                                leadingIcon = { Icon(rememberVectorPainter(NcIcons.People), null) },
                                enabled = vm.loaded && vm.content.text.isNotBlank(),
                                onClick = { menuOpen = false; prepareContribution() },
                            )
                            if (vm.canUseAgent) AgentKind.entries.forEach { kind ->
                                DropdownMenuItem(
                                    text = { Text(kind.title) },
                                    enabled = vm.loaded,
                                    onClick = { menuOpen = false; vm.openAgent(kind) },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Mục lục") },
                                enabled = vm.content.text.isNotBlank(),
                                onClick = { menuOpen = false; showOutline() },
                            )
                            DropdownMenuItem(
                                text = { Text("Xuất PDF") },
                                enabled = vm.loaded && (vm.title.isNotBlank() || vm.content.text.isNotBlank()),
                                onClick = { menuOpen = false; tab = 1; printRequest = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Xuất file .md") },
                                onClick = { menuOpen = false; exportLauncher.launch(vm.exportName()) },
                            )
                            if (vm.isShared) DropdownMenuItem(
                                text = { Text("Rời khỏi ghi chú") },
                                onClick = { menuOpen = false; confirmLeave = true },
                            ) else DropdownMenuItem(
                                text = { Text("Chuyển vào thùng rác") },
                                onClick = { menuOpen = false; confirmDelete = true },
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (!vm.loaded) {
            LoadingState("Đang mở ghi chú", Modifier.padding(padding))
            return@Scaffold
        }

        val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val titleStyle = if (imeOpen) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall

        Column(
            Modifier
                .padding(padding)
                .imePadding()
                .onPreviewKeyEvent { event ->
                    if (tab != 0 || !event.isCtrlPressed || event.type != KeyEventType.KeyDown) {
                        false
                    } else when (event.key) {
                        Key.Z, Key.Y -> {
                            vm.navigateHistory(event.key == Key.Y || event.isShiftPressed)
                            true
                        }
                        else -> false
                    }
                }
                .fillMaxSize(),
        ) {
            TextField(
                value = vm.title,
                onValueChange = vm::onTitleChange,
                placeholder = {
                    Text(
                        "Tiêu đề ghi chú",
                        style = titleStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                textStyle = titleStyle.copy(fontWeight = FontWeight.Bold),
                singleLine = true,
                readOnly = vm.readOnly,
                colors = transparentFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
            )

            // Khi mở bàn phím ảo trên màn hình nhỏ, ẩn tạm các dải thông báo và hàng chip để ưu tiên vùng viết chữ.
            if (!imeOpen) {
                if (vm.sharedWithOthers) SharedBanner(
                    text = if (vm.isShared) {
                        "Được chia sẻ bởi ${vm.sharedBy ?: "người khác"} · " + if (vm.readOnly) "chỉ xem" else "bạn được sửa"
                    } else {
                        "Đang chia sẻ với ${vm.shareUi.shares.orEmpty().size} người"
                    },
                    refreshing = vm.refreshing,
                    onRefresh = vm::refreshShared,
                )

                if (vm.assignedTasks.isNotEmpty()) SharedBanner(
                    text = "Bạn được giao: " + vm.assignedTasks.joinToString("; ") { t ->
                        t.task + (assignedDue(t.due)?.let { " (hạn $it)" } ?: "")
                    } + (vm.assignedTasks.first().assignedBy?.let { " · bởi $it" } ?: ""),
                    refreshing = false,
                    onRefresh = { vm.assignedTasks = emptyList() },
                    actionLabel = "Ẩn",
                )
                // Thẻ gợi ý: agent đã xong (hoặc đang chạy) mà bảng agent đang đóng.
                val agentState = vm.agent
                if (!vm.agentOpen && agentState !is AgentUi.Idle && agentState !is AgentUi.Failed) SharedBanner(
                    text = if (agentState is AgentUi.Running) "${vm.agentKind.title} đang làm việc…" else "${vm.agentKind.title} có gợi ý cho ghi chú này",
                    refreshing = false,
                    onRefresh = { vm.agentOpen = true },
                    actionLabel = "Xem",
                )

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item {
                        val folder = folders.firstOrNull { it.id == vm.folderId }
                        EditorFolderChip(
                            folder = folder?.name.orEmpty(),
                            color = folder?.color ?: 0,
                            onClick = { categoryDialog = true },
                        )
                    }
                    if (vm.canShare && vm.loaded && (linked.isNotEmpty() || vm.content.text.isNotBlank())) {
                        item {
                            androidx.compose.material3.AssistChip(
                                onClick = { prepareContribution() },
                                shape = MaterialTheme.shapes.small,
                                label = { Text(com.example.notecraft.ui.spaces.notebookLabel(linked), style = MaterialTheme.typography.labelMedium) },
                                leadingIcon = {
                                    Icon(
                                        rememberVectorPainter(NcIcons.People),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                            )
                        }
                    }
                    vm.reminderAt?.let { at ->
                        item {
                            InputChip(
                                selected = true,
                                onClick = { reminderDialog = true },
                                shape = MaterialTheme.shapes.small,
                                label = { Text("Nhắc: ${NoteText.formatTime(at)}", style = MaterialTheme.typography.labelMedium) },
                                leadingIcon = { Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                trailingIcon = {
                                    // Vùng chạm 32dp (≥24dp theo WCAG 2.5.8), biểu tượng vẫn 16dp.
                                    Box(
                                        Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .clickable(onClickLabel = "Tắt nhắc", role = Role.Button, onClick = vm::cancelReminder)
                                            .semantics { contentDescription = "Tắt nhắc" },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                },
                            )
                        }
                    }
                }
            }

            if (tab == 0) {
                TextField(
                    value = vm.content,
                    onValueChange = vm::onContentChange,
                    placeholder = {
                        Text(
                            "Viết ghi chú bằng Markdown.\nChèn công thức toán trong cặp \$\$...\$\$ hoặc bấm ∑ Công thức bên dưới.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    colors = transparentFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                )
                EditorToolbar(
                    vm = vm,
                    onCapture = capture,
                    onDiagram = { diagrams = true },
                    onInsertFormula = { onInsertFormula(vm.title.takeIf { it.isNotBlank() }) },
                )
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    if (vm.content.text.isBlank() && vm.title.isBlank()) {
                        Text("Chưa có nội dung", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else androidx.compose.runtime.key(vm.title, vm.content.text, vm.owner) {
                        NoteReader(vm.title, vm.content.text, vm.owner, printRequest,
                            onPrinted = { printRequest = false }, modifier = Modifier.fillMaxSize(),
                            showOutline = outline, onDismissOutline = { outline = false })
                    }
                }
            }
        }
    }

    if (diagrams) DiagramPicker(
        onDismiss = { diagrams = false },
        onInsert = { code ->
            vm.insertText("```mermaid\n$code\n```")
            diagrams = false
        },
    )
    if (categoryDialog) {
        com.example.notecraft.ui.notes.FolderPickerSheet(
            folders = folders,
            current = vm.folderId,
            onDismiss = { categoryDialog = false },
            onPick = { vm.onFolderChange(it); categoryDialog = false },
            onCreate = { name, color -> vm.createFolder(name, color) },
        )
    }

    if (showSettings) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Thông báo đang tắt") },
            text = { Text("Lịch mới chưa được lưu. Bật thông báo Nhắc ôn tập trong Cài đặt rồi đặt lại lịch.") },
            confirmButton = {
                TextButton(onClick = {
                    showSettings = false
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("Mở cài đặt") }
            },
            dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Đóng") } },
        )
    }
    if (reminderDialog) {
        ReminderDialog(
            reminderAt = vm.reminderAt,
            onDismiss = { reminderDialog = false },
            onPick = { times ->
                reminderDialog = false
                val manager = context.getSystemService(android.app.NotificationManager::class.java)
                val channel = manager.getNotificationChannel(com.example.notecraft.reminder.ReminderWorker.CHANNEL_ID)
                when {
                    Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED -> {
                            requestedTimes = times.toLongArray()
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    !manager.areNotificationsEnabled() || channel?.importance == android.app.NotificationManager.IMPORTANCE_NONE -> showSettings = true
                    else -> vm.setReminders(times)
                }
            },
            onCancelReminder = { reminderDialog = false; vm.cancelReminder() },
        )
    }

    if (vm.agentOpen) {
        AgentSheet(
            kind = vm.agentKind,
            noteId = vm.currentNoteId,
            state = vm.agent,
            onStart = vm::startAgent,
            onAccept = { output, approval -> vm.acceptAgent(output, approval) },
            onDismissOutput = { vm.dismissAgent(it) },
            onClose = { vm.agentOpen = false },
        )
    }

    if (vm.shareUi.open) {
        ShareDialog(
            state = vm.shareUi,
            onInvite = vm::invite,
            onChangeRole = { share, edit -> vm.changeRole(share, edit) },
            onRemove = vm::unshare,
            onDismiss = { vm.shareUi.open = false },
        )
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Rời khỏi ghi chú?") },
            text = { Text("Ghi chú sẽ biến mất khỏi danh sách của bạn. Muốn xem lại, hãy nhờ ${vm.sharedBy ?: "người chia sẻ"} mời lại.") },
            confirmButton = {
                TextButton(
                    onClick = { confirmLeave = false; vm.leave(onBack) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Rời khỏi") }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Hủy") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Chuyển vào thùng rác?") },
            text = { Text("Bạn có thể khôi phục ghi chú từ Thùng rác trong ${TrashPolicy.DAYS} ngày, sau đó ghi chú tự xóa vĩnh viễn. Lời nhắc hiện tại sẽ bị hủy.") },
            confirmButton = {
                TextButton(
                    onClick = { confirmDelete = false; vm.delete(onBack) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Chuyển vào thùng rác") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Hủy") }
            },
        )
    }

    if (showSendToSession) {
        com.example.notecraft.ui.spaces.SendToSessionSheet(
            noteTitle = vm.title,
            linked = linked,
            sourceNoteId = vm.currentNoteId,
            onDismiss = { showSendToSession = false },
            onSent = { sessionTitle ->
                showSendToSession = false
                scope.launch { snackbar.showSnackbar("Đã liên kết riêng tư với \"$sessionTitle\"") }
            },
        )
    }
}

/** Dải chia sẻ: ai chia sẻ / đang chia sẻ cho bao nhiêu người, kèm nút nhận bản mới nhất. */
@Composable
private fun SharedBanner(text: String, refreshing: Boolean, onRefresh: () -> Unit, actionLabel: String? = null) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (actionLabel == null) {
                Icon(rememberVectorPainter(NcIcons.People), null, tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            if (refreshing) {
                androidx.compose.material3.CircularProgressIndicator(
                    Modifier.padding(horizontal = 14.dp).size(18.dp), strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            } else {
                TextButton(onClick = onRefresh) {
                    if (actionLabel == null) {
                        Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(actionLabel ?: "Cập nhật")
                }
            }
        }
    }
}

/** Nút gạt Soạn / Xem trước: TalkBack đọc là thẻ (tab) kèm trạng thái đã chọn. */
@Composable
private fun EditorModePill(tab: Int, compact: Boolean, onSelect: (Int) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(
            Modifier.padding(3.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            listOf("Soạn", if (compact) "Xem" else "Xem trước").forEachIndexed { index, label ->
                val selected = tab == index
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.surfaceContainerLowest else Color.Transparent,
                    shape = MaterialTheme.shapes.medium,
                    shadowElevation = if (selected) 1.dp else 0.dp,
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .selectable(selected = selected, role = Role.Tab) { onSelect(index) },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = if (compact) 6.dp else Spacing.md, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorFolderChip(folder: String, color: Int, onClick: () -> Unit) {
    val blank = folder.isBlank()
    val tone = folderTone(color)
    Surface(
        onClick = onClick,
        color = if (blank) MaterialTheme.colorScheme.surfaceContainer else tone.container,
        shape = MaterialTheme.shapes.small,
        border = if (blank) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
    ) {
        Row(
            Modifier.heightIn(min = 32.dp).padding(start = 10.dp, end = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                rememberVectorPainter(if (blank) NcIcons.FolderAdd else NcIcons.Folder),
                contentDescription = null,
                tint = if (blank) MaterialTheme.colorScheme.onSurfaceVariant else tone.content,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (blank) "Chọn thư mục" else folder,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = if (blank) MaterialTheme.colorScheme.onSurfaceVariant else tone.content,
                maxLines = 1,
            )
        }
    }
}

/**
 * Thanh định dạng dưới đáy (kiểu Material 3): cuộn ngang, nằm ngay trên bàn phím.
 * Nhóm: lịch sử | chèn (công thức, ảnh, sơ đồ, giọng nói) | định dạng chữ | khối.
 * Nhấn giữ một nút để xem tên của nó.
 */
@Composable
private fun EditorToolbar(
    vm: NoteEditorViewModel,
    onCapture: () -> Unit,
    onDiagram: () -> Unit,
    onInsertFormula: () -> Unit,
) {
    val scrollState = rememberScrollState()
    val bgColor = MaterialTheme.colorScheme.background
    Surface(color = bgColor, modifier = Modifier.fillMaxWidth()) {
        Column {
            androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(scrollState)
                        .padding(start = 6.dp, end = 24.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Tool(NcIcons.Undo, "Hoàn tác", enabled = vm.canUndo) { vm.navigateHistory(false) }
                    Tool(NcIcons.Redo, "Làm lại", enabled = vm.canRedo) { vm.navigateHistory(true) }
                    ToolDivider()
                    Tool(NcIcons.Formula, "Công thức toán", highlight = true, onClick = onInsertFormula)
                    Tool(NcIcons.Checklist, "Việc cần làm", onClick = vm::checklist)
                    Tool(NcIcons.Bold, "In đậm", onClick = vm::bold)
                    Tool(NcIcons.Camera, "Chụp ảnh", onClick = onCapture)
                    VoiceRecorder(enabled = vm.loaded, owner = vm.owner, onInsert = vm::attachAudio)
                    VoiceInput(enabled = vm.loaded, onInsert = vm::insertSpeech)
                    ToolDivider()
                    Tool(NcIcons.Heading, "Tiêu đề", onClick = vm::heading)
                    Tool(NcIcons.Italic, "In nghiêng", onClick = vm::italic)
                    Tool(NcIcons.Bullet, "Danh sách chấm", onClick = vm::bullet)
                    Tool(NcIcons.Numbered, "Danh sách số", onClick = vm::numbered)
                    Tool(NcIcons.Diagram, "Sơ đồ", onClick = onDiagram)
                    Tool(NcIcons.Link, "Liên kết", onClick = vm::link)
                    Tool(NcIcons.Strike, "Gạch ngang", onClick = vm::strike)
                    ToolDivider()
                    Tool(NcIcons.Quote, "Trích dẫn", onClick = vm::quote)
                    Tool(NcIcons.Code, "Mã", onClick = vm::code)
                    Tool(NcIcons.Table, "Bảng", onClick = vm::table)
                    Tool(NcIcons.Divider, "Đường kẻ", onClick = vm::divider)
                }
                if (scrollState.canScrollForward) {
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .width(28.dp)
                            .height(44.dp)
                            .background(
                                androidx.compose.ui.graphics.Brush.horizontalGradient(
                                    listOf(Color.Transparent, bgColor),
                                ),
                            ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Tool(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    highlight: Boolean = false,
    onClick: () -> Unit,
) {
    androidx.compose.material3.TooltipBox(
        positionProvider = androidx.compose.material3.TooltipDefaults.rememberTooltipPositionProvider(androidx.compose.material3.TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = androidx.compose.material3.rememberTooltipState(),
    ) {
        if (highlight) {
            androidx.compose.material3.FilledTonalIconButton(
                onClick = onClick,
                enabled = enabled,
                colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.primary,
                ),
            ) { Icon(icon, label, Modifier.size(22.dp)) }
        } else {
            IconButton(onClick = onClick, enabled = enabled) {
                Icon(icon, label, Modifier.size(22.dp),
                    tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
            }
        }
    }
}

@Composable
private fun ToolDivider() {
    Box(Modifier.padding(horizontal = 4.dp).size(width = 1.dp, height = 24.dp).background(MaterialTheme.colorScheme.outlineVariant))
}

@Composable
private fun transparentFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
)

// ---------- Preview ----------
@Preview(name = "Nút gạt Soạn / Xem", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun EditorModePillPreview() = PreviewSurface {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        EditorModePill(tab = 0, compact = false) {}
        EditorModePill(tab = 1, compact = false) {}
        EditorModePill(tab = 0, compact = true) {}
    }
}

@ThemePreviews
@Composable
private fun EditorFolderChipPreview() = PreviewSurface {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        EditorFolderChip(folder = "", color = 0) {}
        EditorFolderChip(folder = PreviewData.folders[0].name, color = PreviewData.folders[0].color) {}
    }
}

@Preview(name = "Nút thanh định dạng", showBackground = true, backgroundColor = 0xFFF8FAFC)
@Composable
private fun ToolPreview() = PreviewSurface {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Tool(NcIcons.Undo, "Hoàn tác", enabled = false) {}
        Tool(NcIcons.Formula, "Công thức toán", highlight = true) {}
        Tool(NcIcons.Bold, "In đậm") {}
        ToolDivider()
        Tool(NcIcons.Checklist, "Việc cần làm") {}
    }
}

private fun assignedDue(due: String?): String? = due?.let {
    runCatching { java.time.LocalDate.parse(it) }.getOrNull()?.let { d -> "%02d/%02d".format(d.dayOfMonth, d.monthValue) }
}
