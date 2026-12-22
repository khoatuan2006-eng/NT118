package com.example.notecraft.ui.notes

import com.example.notecraft.ui.components.NcIcons
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.graphics.Color
import com.example.notecraft.ui.components.EmptyState
import com.example.notecraft.ui.theme.Spacing
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.notecraft.R
import com.example.notecraft.data.Folder
import com.example.notecraft.data.FolderRepository
import com.example.notecraft.ui.theme.FolderPalette
import com.example.notecraft.ui.theme.folderTone
import kotlinx.coroutines.launch

/** Biểu tượng thư mục tô theo màu của thư mục. */
@Composable
internal fun FolderIcon(color: Int?, modifier: Modifier = Modifier.size(22.dp)) {
    Icon(
        rememberVectorPainter(if (color == null) NcIcons.FolderOpen else NcIcons.Folder),
        contentDescription = null,
        tint = if (color == null) MaterialTheme.colorScheme.onSurfaceVariant else folderTone(color).content,
        modifier = modifier,
    )
}

/** Chip nhỏ ghi tên thư mục, dùng trên thẻ ghi chú và trong trình soạn. */
@Composable
internal fun FolderTag(name: String, color: Int, onClick: (() -> Unit)? = null) {
    val tone = folderTone(color)
    // Surface có onClick luôn giữ vùng chạm 48dp, kể cả khi tắt: chỉ dùng khi thẻ bấm được,
    // nếu không thẻ trong hàng nhãn của NoteCard bị cao hơn và lệch so với các nhãn khác.
    val content: @Composable () -> Unit = {
        Row(
            Modifier.padding(start = 6.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(rememberVectorPainter(NcIcons.Folder), null, tint = tone.content, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                name,
                style = MaterialTheme.typography.labelSmall,
                color = tone.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (onClick != null) {
        Surface(color = tone.container, shape = MaterialTheme.shapes.extraSmall, onClick = onClick, content = content)
    } else {
        Surface(color = tone.container, shape = MaterialTheme.shapes.extraSmall, content = content)
    }
}

/** Thông báo dễ hiểu cho kết quả tạo/sửa thư mục; null = thành công. */
internal fun folderError(result: FolderRepository.Result): String? = when (result) {
    is FolderRepository.Result.Ok -> null
    FolderRepository.Result.Blank -> "Nhập tên thư mục"
    FolderRepository.Result.Exists -> "Đã có thư mục tên này"
}

/**
 * Hộp thoại tạo/sửa thư mục: tên + chọn màu, có xem trước.
 * [onSave] trả về lỗi để hiện ngay dưới ô nhập (null = đã lưu, đóng hộp thoại).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FolderDialog(
    initial: Folder?,
    suggestedColor: Int,
    onDismiss: () -> Unit,
    onSave: suspend (name: String, color: Int) -> String?,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var color by remember { mutableIntStateOf(initial?.color ?: suggestedColor) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val submit = {
        if (!saving) scope.launch {
            saving = true
            error = onSave(name, color)
            saving = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        icon = { FolderIcon(color, Modifier.size(32.dp)) },
        title = { Text(if (initial == null) "Thư mục mới" else "Sửa thư mục") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(FolderRepository.MAX_NAME); error = null },
                    label = { Text("Tên thư mục") },
                    placeholder = { Text("Dự án mới, Giải tích, Cá nhân…") },
                    isError = error != null,
                    supportingText = { Text(error ?: "${name.trim().length}/${FolderRepository.MAX_NAME}") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text("Màu", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                // Vùng chạm 48dp (M3) dù chấm màu chỉ 36dp; xuống dòng khi dialog hẹp hoặc chữ to.
                FlowRow(Modifier.selectableGroup()) {
                    FolderPalette.forEachIndexed { index, tone ->
                        val picked = index == color
                        Box(
                            Modifier
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .selectable(selected = picked, role = Role.RadioButton) { color = index }
                                .semantics { contentDescription = tone.name },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .border(if (picked) 2.dp else 0.dp, if (picked) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                                    .padding(if (picked) 3.dp else 0.dp)
                                    .clip(CircleShape)
                                    .background(tone.content),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (picked) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }, enabled = name.isNotBlank() && !saving) {
                Text(if (initial == null) "Tạo" else "Lưu")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
    )
}

/**
 * Bảng chọn thư mục (trượt từ dưới lên): "Không thư mục", các thư mục, "Thư mục mới".
 * Dùng khi chuyển ghi chú sang thư mục khác, ở danh sách và trong trình soạn.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FolderPickerSheet(
    folders: List<Folder>,
    current: String?,
    onDismiss: () -> Unit,
    onPick: (folderId: String?) -> Unit,
    onCreate: suspend (name: String, color: Int) -> FolderRepository.Result,
) {
    var creating by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Text(
                "Chuyển vào thư mục",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp)) {
                item {
                    PickerRow(null, "Không thư mục", null, current == null) { onPick(null) }
                }
                items(folders, key = { it.id }) { folder ->
                    PickerRow(folder.color, folder.name, folder.count, folder.id == current) { onPick(folder.id) }
                }
                item {
                    HorizontalDivider(Modifier.padding(vertical = 6.dp, horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { creating = true }
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(rememberVectorPainter(NcIcons.FolderAdd), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(16.dp))
                        Text("Thư mục mới", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
    if (creating) {
        FolderDialog(
            initial = null,
            suggestedColor = folders.size % FolderPalette.size,
            onDismiss = { creating = false },
            onSave = { name, color ->
                val result = onCreate(name, color)
                folderError(result).also { if (result is FolderRepository.Result.Ok) { creating = false; onPick(result.id) } }
            },
        )
    }
}

@Composable
private fun PickerRow(color: Int?, name: String, count: Int?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLowest)
            .clickable(onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FolderIcon(color)
        Spacer(Modifier.width(16.dp))
        Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        if (count != null) Text("$count", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Filled.Check, "Đang chọn", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
    }
}

/** Màn quản lý thư mục: thẻ màu cho từng thư mục, mở/sửa/xóa, tạo thư mục mới. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FoldersScreen(
    folders: List<Folder>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onCreate: suspend (String, Int) -> String?,
    onEdit: suspend (Folder, String, Int) -> String?,
    onDelete: (Folder) -> Unit,
    spaceLinksByFolder: Map<String, List<com.example.notecraft.data.local.SpaceFolderLinkEntity>> = emptyMap(),
    onOpenLinkedSpaces: (Folder, List<com.example.notecraft.data.local.SpaceFolderLinkEntity>) -> Unit = { _, _ -> },
) {
    BackHandler(onBack = onBack)
    var editing by remember { mutableStateOf<Folder?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Folder?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
                },
                title = { Text("Thư mục") },
                actions = {
                    IconButton(onClick = { creating = true }) {
                        Icon(rememberVectorPainter(NcIcons.FolderAdd), "Thư mục mới")
                    }
                },
            )
        },
        floatingActionButton = {
            if (folders.isNotEmpty()) ExtendedFloatingActionButton(
                onClick = { creating = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                icon = { Icon(rememberVectorPainter(NcIcons.FolderAdd), null) },
                text = { Text("Thư mục mới", fontWeight = FontWeight.SemiBold) },
            )
        },
    ) { padding ->
        if (folders.isEmpty()) {
            EmptyState(
                icon = rememberVectorPainter(NcIcons.Folder),
                title = "Sắp xếp ghi chú theo thư mục",
                body = "Tạo thư mục cho dự án, môn học hoặc chủ đề. Nhấn giữ ghi chú để chuyển vào thư mục.",
                container = folderTone(5).container,
                tint = folderTone(5).content,
                modifier = Modifier.padding(padding),
                action = {
                    androidx.compose.material3.Button(onClick = { creating = true }) {
                        Icon(rememberVectorPainter(NcIcons.FolderAdd), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(Spacing.sm))
                        Text("Tạo thư mục đầu tiên")
                    }
                },
            )
        } else {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.xs, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                items(folders, key = { it.id }) { folder ->
                    val linkedSpaces = spaceLinksByFolder[folder.id].orEmpty()
                    FolderCard(
                        folder = folder,
                        linkedSpaces = linkedSpaces,
                        onOpen = { onOpen(folder.id) },
                        onOpenSpaces = { onOpenLinkedSpaces(folder, linkedSpaces) },
                        onEdit = { editing = folder },
                        onDelete = { deleting = folder },
                    )
                }
            }
        }
    }

    if (creating) FolderDialog(
        initial = null,
        suggestedColor = folders.size % FolderPalette.size,
        onDismiss = { creating = false },
        onSave = { name, color -> onCreate(name, color).also { if (it == null) creating = false } },
    )
    editing?.let { folder ->
        FolderDialog(
            initial = folder,
            suggestedColor = folder.color,
            onDismiss = { editing = null },
            onSave = { name, color -> onEdit(folder, name, color).also { if (it == null) editing = null } },
        )
    }
    deleting?.let { folder ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            title = { Text("Xóa thư mục \"${folder.name}\"?") },
            text = {
                Text(
                    if (folder.count == 0) "Thư mục đang trống."
                    else "${folder.count} ghi chú trong thư mục sẽ chuyển ra \"Không thư mục\". Ghi chú không bị xóa."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { onDelete(folder); deleting = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Xóa thư mục") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Hủy") } },
        )
    }
}

@Composable
private fun FolderCard(
    folder: Folder,
    linkedSpaces: List<com.example.notecraft.data.local.SpaceFolderLinkEntity> = emptyList(),
    onOpen: () -> Unit,
    onOpenSpaces: () -> Unit = {},
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val tone = folderTone(folder.color)
    var menu by remember { mutableStateOf(false) }
    Surface(
        onClick = onOpen,
        color = tone.container,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, tone.content.copy(alpha = 0.08f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.7f), shape = MaterialTheme.shapes.small) {
                FolderIcon(folder.color, Modifier.padding(9.dp).size(26.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(folder.name, style = MaterialTheme.typography.titleMedium, color = tone.content,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (folder.count == 0) "Trống" else "${folder.count} ghi chú",
                    style = MaterialTheme.typography.bodySmall, color = tone.content)
                if (linkedSpaces.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.8f),
                        onClick = onOpenSpaces,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                rememberVectorPainter(NcIcons.People),
                                contentDescription = null,
                                tint = tone.content,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                if (linkedSpaces.size == 1) linkedSpaces[0].spaceName.ifBlank { "Mở phòng" }
                                else "${linkedSpaces.size} phòng liên kết",
                                style = MaterialTheme.typography.labelSmall,
                                color = tone.content,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, "Tùy chọn thư mục ${folder.name}", tint = tone.content)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    DropdownMenuItem(text = { Text("Đổi tên và màu") }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(
                        text = { Text("Xóa thư mục", color = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
    }
}

// ---------- Preview ----------
@Preview(name = "Quản lý thư mục", showBackground = true, widthDp = 412, heightDp = 640)
@Composable
private fun FoldersScreenPreview() = PreviewSurface(padding = 0.dp) {
    FoldersScreen(PreviewData.folders, onBack = {}, onOpen = {}, onCreate = { _, _ -> null },
        onEdit = { _, _, _ -> null }, onDelete = {})
}

@Preview(name = "Quản lý thư mục – trống", showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun FoldersScreenEmptyPreview() = PreviewSurface(padding = 0.dp) {
    FoldersScreen(emptyList(), onBack = {}, onOpen = {}, onCreate = { _, _ -> null },
        onEdit = { _, _, _ -> null }, onDelete = {})
}

@ThemePreviews
@Composable
private fun FolderDialogPreview() = PreviewSurface {
    FolderDialog(initial = PreviewData.folders[0], suggestedColor = 5, onDismiss = {}, onSave = { _, _ -> null })
}

@ThemePreviews
@Composable
private fun FolderPickerRowsPreview() = PreviewSurface {
    Column {
        PickerRow(null, "Không thư mục", null, selected = false) {}
        PreviewData.folders.forEachIndexed { i, f -> PickerRow(f.color, f.name, f.count, selected = i == 0) {} }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            PreviewData.folders.forEach { FolderTag(it.name, it.color) }
        }
    }
}
