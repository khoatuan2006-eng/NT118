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
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
    onOpenSession: (sessionId: String, compare: Boolean) -> Unit = { _, _ -> },
    editorModel: NoteEditorViewModel? = null,
    active: Boolean = true,
    workspaceHeader: (@Composable () -> Unit)? = null,
    onBack: () -> Unit,
) {
    val container = appContainer()
    val vm: NoteEditorViewModel = editorModel ?: viewModel(
        factory = viewModelFactory { initializer { NoteEditorViewModel(container, createSavedStateHandle()) } }
    )
    val context = LocalContext.current
    val folders by vm.folders.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }          // 0 = Soạn, 1 = Xem trước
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
    var showLinkedList by remember { mutableStateOf(false) }
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var linked by remember(vm) { mutableStateOf(emptyList<com.example.notecraft.data.remote.NotebookLink>()) }
    LaunchedEffect(vm.currentNoteId, showSendToSession, resumeTick) {
        val id = vm.currentNoteId
        if (vm.canShare && id != null && !showSendToSession) {
            runCatching { container.spaces.notebookLinks(id) }.onSuccess { linked = it }
        }
    }
    fun prepareContribution() {
        vm.saveThen { if (it != null) showSendToSession = true }
    }
    fun openSessionSafely(sessionId: String, compare: Boolean) {
        vm.saveThen { onOpenSession(sessionId, compare) }
    }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    // Ghi chú chỉ được xem: luôn ở chế độ Xem.
    LaunchedEffect(vm.loaded, vm.readOnly) { if (vm.readOnly) tab = 1 }
    // Bị thu hồi quyền, đã rời, hoặc chủ đã xóa ghi chú: báo rồi đóng.
    LaunchedEffect(vm.gone, active) {
        if (vm.gone && active) {
            android.widget.Toast.makeText(context, "Ghi chú không còn được chia sẻ với bạn", android.widget.Toast.LENGTH_LONG).show()
            onBack()
        }
    }

    // Nhận LaTeX từ màn hình công thức
    LaunchedEffect(formulaResult, vm.loaded) {
        if (vm.loaded && formulaResult != null) {
            vm.insertLatex(formulaResult)
            onFormulaConsumed()
            tab = 0
        }
    }

    // Nhận nội dung từ chatbot AI
    LaunchedEffect(insertedText, vm.loaded) {
        if (vm.loaded && insertedText != null) {
            vm.insertText(insertedText)
            onInsertedTextConsumed()
            tab = 0
        }
    }

    val close = { vm.saveAndClose(onBack) }
    BackHandler(enabled = active, onBack = close)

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
            Column {
                EditorTopBar(
                    vm = vm,
                    tab = tab,
                    onTabChange = { tab = it },
                    onClose = close,
                    onAskAi = onAskAi,
                    onReminder = { reminderDialog = true },
                    onPickFolder = if (workspaceHeader != null) ({ categoryDialog = true }) else null,
                    onLinkSession = ::prepareContribution,
                    onOutline = showOutline,
                    onPrint = { tab = 1; printRequest = true },
                    onExportMarkdown = { exportLauncher.launch(vm.exportName()) },
                    onLeave = { confirmLeave = true },
                    onDelete = { confirmDelete = true },
                )
                workspaceHeader?.invoke()
            }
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
                EditorBanners(vm)
                val folder = folders.firstOrNull { it.id == vm.folderId }
                if (workspaceHeader == null) EditorChipsRow(
                    vm = vm,
                    folderName = folder?.name.orEmpty(),
                    folderColor = folder?.color ?: 0,
                    linked = linked,
                    onPickFolder = { categoryDialog = true },
                    onLinkSession = ::prepareContribution,
                    onOpenSession = ::openSessionSafely,
                    onShowLinkedList = { showLinkedList = true },
                    onReminder = { reminderDialog = true },
                )
            }

            if (tab == 0) {
                TextField(
                    value = vm.content,
                    onValueChange = vm::onContentChange,
                    placeholder = {
                        Text(
                            "Bắt đầu viết…",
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
                    active = active,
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
                    if (!active) Unit else if (vm.content.text.isBlank() && vm.title.isBlank()) {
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
        NotificationsOffDialog(
            onDismiss = { showSettings = false },
            onOpenSettings = {
                showSettings = false
                context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
            },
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
        DestructiveConfirmDialog(
            title = "Rời khỏi ghi chú?",
            text = "Ghi chú sẽ biến mất khỏi danh sách của bạn. Muốn xem lại, hãy nhờ ${vm.sharedBy ?: "người chia sẻ"} mời lại.",
            confirmLabel = "Rời khỏi",
            onConfirm = { confirmLeave = false; vm.leave(onBack) },
            onDismiss = { confirmLeave = false },
        )
    }

    if (confirmDelete) {
        DestructiveConfirmDialog(
            title = "Chuyển vào thùng rác?",
            text = "Bạn có thể khôi phục ghi chú từ Thùng rác trong ${TrashPolicy.DAYS} ngày, sau đó ghi chú tự xóa vĩnh viễn. Lời nhắc hiện tại sẽ bị hủy.",
            confirmLabel = "Chuyển vào thùng rác",
            onConfirm = { confirmDelete = false; vm.delete(onBack) },
            onDismiss = { confirmDelete = false },
        )
    }

    if (showLinkedList && linked.isNotEmpty()) {
        LinkedSessionsDialog(
            links = linked,
            onOpenSession = { sid, compare ->
                showLinkedList = false
                openSessionSafely(sid, compare)
            },
            onLinkAnother = {
                showLinkedList = false
                prepareContribution()
            },
            onDismiss = { showLinkedList = false },
        )
    }

    if (showSendToSession) {
        com.example.notecraft.ui.spaces.SendToSessionSheet(
            noteTitle = vm.title,
            noteFolderId = vm.folderId,
            linked = linked,
            sourceNoteId = vm.currentNoteId,
            onDismiss = { showSendToSession = false },
            onSent = { sessionId, sessionTitle ->
                showSendToSession = false
                scope.launch {
                    val res = snackbar.showSnackbar(
                        message = "Đã liên kết riêng tư với \"$sessionTitle\"",
                        actionLabel = "Mở buổi",
                        duration = SnackbarDuration.Short,
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        openSessionSafely(sessionId, false)
                    }
                }
            },
        )
    }
}

internal fun assignedDue(due: String?): String? = due?.let {
    runCatching { java.time.LocalDate.parse(it) }.getOrNull()?.let { d -> "%02d/%02d".format(d.dayOfMonth, d.monthValue) }
}
