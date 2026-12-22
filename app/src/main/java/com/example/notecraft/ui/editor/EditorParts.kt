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

/** Thanh trên của trình soạn: chuyển Soạn/Xem, AI, ghim, nhắc và menu thêm. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorTopBar(
    vm: NoteEditorViewModel,
    tab: Int,
    onTabChange: (Int) -> Unit,
    onClose: () -> Unit,
    onAskAi: (String?) -> Unit,
    onReminder: () -> Unit,
    onPickFolder: (() -> Unit)?,
    onLinkSession: () -> Unit,
    onOutline: () -> Unit,
    onPrint: () -> Unit,
    onExportMarkdown: () -> Unit,
    onLeave: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        navigationIcon = {
            IconButton(onClick = onClose) {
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
                        onClick = { onTabChange(1 - tab) },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    ) {
                        Text(if (tab == 0) "Xem" else "Soạn", maxLines = 1)
                    }
                } else {
                    EditorModePill(tab = tab, compact = maxWidth < (158 * scale).dp, onSelect = onTabChange)
                }
            }
        },
        actions = {
            AssistantButton(onClick = { vm.saveThen(onAskAi) })
            IconButton(onClick = vm::togglePin) {
                if (vm.pinned) Icon(Icons.Filled.Star, contentDescription = "Bỏ ghim", tint = PinnedTint)
                else Icon(Icons.Outlined.Star, contentDescription = "Ghim", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onReminder) {
                Icon(
                    Icons.Filled.Notifications,
                    contentDescription = "Nhắc nhở",
                    tint = if (vm.reminderAt != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Thêm")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (onPickFolder != null) DropdownMenuItem(
                        text = { Text("Đổi thư mục") },
                        onClick = { menuOpen = false; onPickFolder() },
                    )
                    if (vm.canShare) DropdownMenuItem(
                        text = { Text("Chia sẻ") },
                        leadingIcon = { Icon(rememberVectorPainter(NcIcons.People), null) },
                        enabled = vm.loaded,
                        onClick = { menuOpen = false; vm.openSharing() },
                    )
                    if (vm.canShare) DropdownMenuItem(
                        text = { Text("Liên kết với buổi…") },
                        leadingIcon = { Icon(rememberVectorPainter(NcIcons.People), null) },
                        enabled = vm.loaded && (vm.title.isNotBlank() || vm.content.text.isNotBlank()),
                        onClick = { menuOpen = false; onLinkSession() },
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
                        onClick = { menuOpen = false; onOutline() },
                    )
                    DropdownMenuItem(
                        text = { Text("Xuất PDF") },
                        enabled = vm.loaded && (vm.title.isNotBlank() || vm.content.text.isNotBlank()),
                        onClick = { menuOpen = false; onPrint() },
                    )
                    DropdownMenuItem(
                        text = { Text("Xuất file .md") },
                        onClick = { menuOpen = false; onExportMarkdown() },
                    )
                    if (vm.isShared) DropdownMenuItem(
                        text = { Text("Rời khỏi ghi chú") },
                        onClick = { menuOpen = false; onLeave() },
                    ) else DropdownMenuItem(
                        text = { Text("Chuyển vào thùng rác") },
                        onClick = { menuOpen = false; onDelete() },
                    )
                }
            }
        },
    )
}

/** Các dải thông báo phía trên nội dung: chia sẻ, việc được giao, gợi ý của agent. */
@Composable
internal fun EditorBanners(vm: NoteEditorViewModel) {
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
}

/** Hàng chip: thư mục, liên kết buổi (hoặc mở buổi / đối chiếu ngay), lời nhắc. */
@Composable
internal fun EditorChipsRow(
    vm: NoteEditorViewModel,
    folderName: String,
    folderColor: Int,
    linked: List<com.example.notecraft.data.remote.NotebookLink>,
    onPickFolder: () -> Unit,
    onLinkSession: () -> Unit,
    onOpenSession: (sessionId: String, compare: Boolean) -> Unit,
    onShowLinkedList: () -> Unit,
    onReminder: () -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item {
            EditorFolderChip(folder = folderName, color = folderColor, onClick = onPickFolder)
        }
        if (vm.canShare && vm.loaded && (linked.isNotEmpty() || vm.title.isNotBlank() || vm.content.text.isNotBlank())) {
            item {
                when {
                    linked.isEmpty() -> {
                        androidx.compose.material3.AssistChip(
                            onClick = onLinkSession,
                            shape = MaterialTheme.shapes.small,
                            label = { Text("Liên kết buổi", style = MaterialTheme.typography.labelMedium) },
                            leadingIcon = {
                                Icon(
                                    rememberVectorPainter(NcIcons.People),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                    linked.size == 1 -> {
                        val single = linked[0]
                        val chipText = when {
                            single.hasMaster -> "${single.title} · Đối chiếu ngay"
                            single.isClosed -> "${single.title} · Đang chờ bản chung"
                            else -> "${single.title} · ${com.example.notecraft.ui.spaces.notebookShortMode(single.visibility)}"
                        }
                        val chipIcon = if (single.hasMaster) NcIcons.Compare else NcIcons.People
                        androidx.compose.material3.AssistChip(
                            onClick = { onOpenSession(single.sessionId, single.hasMaster) },
                            shape = MaterialTheme.shapes.small,
                            colors = if (single.hasMaster) {
                                androidx.compose.material3.AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    leadingIconContentColor = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                androidx.compose.material3.AssistChipDefaults.assistChipColors()
                            },
                            label = { Text(chipText, style = MaterialTheme.typography.labelMedium) },
                            leadingIcon = {
                                Icon(
                                    rememberVectorPainter(chipIcon),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                    else -> {
                        val anyMaster = linked.any { it.hasMaster }
                        androidx.compose.material3.AssistChip(
                            onClick = onShowLinkedList,
                            shape = MaterialTheme.shapes.small,
                            colors = if (anyMaster) {
                                androidx.compose.material3.AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    leadingIconContentColor = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                androidx.compose.material3.AssistChipDefaults.assistChipColors()
                            },
                            label = {
                                Text(
                                    if (anyMaster) "${linked.size} buổi · Đối chiếu ngay"
                                    else "${linked.size} buổi đã liên kết",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    rememberVectorPainter(if (anyMaster) NcIcons.Compare else NcIcons.People),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                }
            }
        }
        vm.reminderAt?.let { at ->
            item {
                InputChip(
                    selected = true,
                    onClick = onReminder,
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

@Composable
internal fun NotificationsOffDialog(onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Thông báo đang tắt") },
        text = { Text("Lịch mới chưa được lưu. Bật thông báo Nhắc nhở trong Cài đặt rồi đặt lại lịch.") },
        confirmButton = { TextButton(onClick = onOpenSettings) { Text("Mở cài đặt") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Đóng") } },
    )
}

/** Hộp chọn buổi khi một ghi chú gắn với nhiều buổi (hoặc để gắn thêm buổi mới). */
@Composable
internal fun LinkedSessionsDialog(
    links: List<com.example.notecraft.data.remote.NotebookLink>,
    onOpenSession: (sessionId: String, compare: Boolean) -> Unit,
    onLinkAnother: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Buổi đã liên kết") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                links.forEach { link ->
                    val statusText = when {
                        link.hasMaster -> "Đã có bản chung · Chạm để đối chiếu"
                        link.isClosed -> "Buổi đã đóng · Đang chờ bản chung"
                        else -> "Đang diễn ra · ${com.example.notecraft.ui.spaces.notebookShortMode(link.visibility)}"
                    }
                    androidx.compose.material3.OutlinedCard(
                        onClick = { onOpenSession(link.sessionId, link.hasMaster) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "${link.spaceName} · ${link.title}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                statusText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (link.hasMaster) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onLinkAnother) { Text("+ Buổi khác") }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        },
    )
}

/** Hộp xác nhận thao tác nguy hiểm (rời ghi chú, chuyển vào thùng rác). */
@Composable
internal fun DestructiveConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
    )
}
