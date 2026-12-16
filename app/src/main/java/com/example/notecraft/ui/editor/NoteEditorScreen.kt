package com.example.notecraft.ui.editor

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import com.example.notecraft.ui.components.AssistantButton
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.key.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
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
import com.example.notecraft.ui.theme.Amber
import com.example.notecraft.ui.theme.Indigo600
import com.example.notecraft.ui.theme.PureWhite
import com.example.notecraft.ui.theme.Slate100
import com.example.notecraft.ui.theme.Slate200
import com.example.notecraft.ui.theme.Slate500
import com.example.notecraft.ui.theme.Slate900
import com.example.notecraft.ui.theme.categoryColors
import com.example.notecraft.util.NoteText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    formulaResult: String?,
    onFormulaConsumed: () -> Unit,
    onInsertFormula: () -> Unit,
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
    val categories by vm.categories.collectAsStateWithLifecycle()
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

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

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
        containerColor = PureWhite,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = PureWhite),
                navigationIcon = {
                    IconButton(onClick = close) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                title = {
                    BoxWithConstraints {
                        val scale = LocalDensity.current.fontScale
                        if (maxWidth < (85 * scale).dp) {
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
                        if (vm.pinned) Icon(Icons.Filled.Star, contentDescription = "Bỏ ghim", tint = Amber)
                        else Icon(Icons.Outlined.Star, contentDescription = "Ghim", tint = Slate500)
                    }
                    IconButton(onClick = {
                        reminderDialog = true
                    }) {
                        Icon(
                            Icons.Filled.Notifications,
                            contentDescription = "Nhắc ôn tập",
                            tint = if (vm.reminderAt != null) Indigo600 else Slate500,
                        )
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Thêm")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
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
                            DropdownMenuItem(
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
        if (!vm.loaded) return@Scaffold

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
                        style = MaterialTheme.typography.headlineSmall,
                        color = Slate500.copy(alpha = 0.6f),
                    )
                },
                textStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                singleLine = true,
                colors = transparentFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item {
                    CategoryChip(
                        category = vm.category,
                        onClick = { categoryDialog = true },
                    )
                }
                vm.reminderAt?.let { at ->
                    item {
                        InputChip(
                            selected = true,
                            onClick = { reminderDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            label = { Text("Nhắc: ${NoteText.formatTime(at)}", style = MaterialTheme.typography.labelMedium) },
                            leadingIcon = { Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            trailingIcon = {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Tắt nhắc",
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable(onClick = vm::cancelReminder),
                                )
                            },
                        )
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
                            color = Slate500.copy(alpha = 0.65f),
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    colors = transparentFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(enabled = vm.canUndo, onClick = { vm.navigateHistory(false) }) {
                        Icon(painterResource(R.drawable.ic_note_undo), "Hoàn tác")
                    }
                    IconButton(enabled = vm.canRedo, onClick = { vm.navigateHistory(true) }) {
                        Icon(painterResource(R.drawable.ic_note_redo), "Làm lại")
                    }
                    VoiceInput(enabled = vm.loaded, onInsert = vm::insertSpeech)
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    TextButton(onClick = showOutline, enabled = vm.content.text.isNotBlank()) {
                        Text("Mục lục")
                    }
                }
                MarkdownToolbar(
                    vm = vm,
                    onCapture = capture,
                    onDiagram = { diagrams = true },
                    onInsertFormula = onInsertFormula,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                )
            } else {
                Surface(
                    color = PureWhite,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    if (vm.content.text.isBlank() && vm.title.isBlank()) {
                        Text("Chưa có nội dung", Modifier.padding(20.dp), color = Slate500)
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
        CategoryDialog(
            initial = vm.category,
            suggestions = categories,
            onDismiss = { categoryDialog = false },
            onSave = {
                vm.onCategoryChange(it)
                categoryDialog = false
            },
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

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Chuyển vào thùng rác?") },
            text = { Text("Bạn có thể khôi phục ghi chú từ Thùng rác. Lời nhắc hiện tại sẽ bị hủy.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.delete(onBack) }) { Text("Xóa") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Hủy") }
            },
        )
    }
}

@Composable
private fun EditorModePill(tab: Int, compact: Boolean, onSelect: (Int) -> Unit) {
    Surface(
        color = Slate100,
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf("Soạn", if (compact) "Xem" else "Xem trước").forEachIndexed { index, label ->
                val selected = tab == index
                Surface(
                    onClick = { onSelect(index) },
                    color = if (selected) PureWhite else Color.Transparent,
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = if (selected) 1.dp else 0.dp,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) Slate900 else Slate500,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = if (compact) 4.dp else 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryChip(category: String, onClick: () -> Unit) {
    val blank = category.isBlank()
    val (bg, fg) = if (blank) Slate100 to Slate500 else categoryColors(category)
    Surface(
        onClick = onClick,
        color = bg,
        shape = RoundedCornerShape(12.dp),
        border = if (blank) BorderStroke(1.dp, Slate200) else null,
    ) {
        Text(
            if (blank) "+ Danh mục" else category,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = fg,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryDialog(
    initial: String,
    suggestions: List<String>,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Danh mục ghi chú") },
        text = {
            Column {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("Tên danh mục") },
                    placeholder = { Text("VD: Giải tích, Mạng máy tính") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (suggestions.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("Gợi ý có sẵn", style = MaterialTheme.typography.labelMedium, color = Slate500)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        suggestions.forEach { name ->
                            AssistChip(
                                onClick = { onSave(name) },
                                label = { Text(name) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft) }) { Text("Lưu") }
        },
        dismissButton = {
            Row {
                if (initial.isNotBlank()) {
                    TextButton(onClick = { onSave("") }) { Text("Bỏ") }
                }
                TextButton(onClick = onDismiss) { Text("Hủy") }
            }
        },
    )
}

@Composable
private fun MarkdownToolbar(
    vm: NoteEditorViewModel,
    onCapture: () -> Unit,
    onDiagram: () -> Unit,
    onInsertFormula: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, Slate200),
        shadowElevation = 3.dp,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Button(
                onClick = onInsertFormula,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Indigo600, contentColor = PureWhite),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.height(34.dp),
            ) {
                Text("∑ Công thức", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            TextButton(onClick = onCapture) {
                Icon(painterResource(R.drawable.ic_note_camera), null, Modifier.size(20.dp))
                Text(" Chụp ảnh")
            }
            TextButton(onClick = onDiagram) {
                Icon(painterResource(R.drawable.ic_note_diagram), null, Modifier.size(20.dp))
                Text(" Sơ đồ")
            }
            ToolButton("B", vm::bold, weight = FontWeight.Bold)
            ToolButton("I", vm::italic, italic = true)
            ToolButton("H", vm::heading, weight = FontWeight.Bold)
            ToolButton("•", vm::bullet)
            ToolButton("☐", vm::checklist)
            ToolButton("❝", vm::quote)
            ToolButton("</>", vm::code, mono = true)
        }
    }
}

@Composable
private fun ToolButton(
    label: String,
    onClick: () -> Unit,
    weight: FontWeight = FontWeight.Normal,
    italic: Boolean = false,
    mono: Boolean = false,
) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 10.dp)) {
        Text(
            label,
            fontWeight = weight,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            color = Slate900,
        )
    }
}

@Composable
private fun transparentFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
)
