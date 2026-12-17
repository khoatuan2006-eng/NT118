package com.example.notecraft.ui.notes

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
import com.example.notecraft.ui.theme.Indigo600
import com.example.notecraft.ui.theme.PureWhite
import com.example.notecraft.ui.theme.Slate100
import com.example.notecraft.ui.theme.Slate200
import com.example.notecraft.ui.theme.Slate50
import com.example.notecraft.ui.theme.Slate500
import com.example.notecraft.ui.theme.Slate900
import com.example.notecraft.ui.theme.folderTone
import kotlinx.coroutines.launch

/** Biểu tượng thư mục tô theo màu của thư mục. */
@Composable
internal fun FolderIcon(color: Int?, modifier: Modifier = Modifier.size(22.dp)) {
    Icon(
        painterResource(if (color == null) R.drawable.ic_folder_open else R.drawable.ic_folder),
        contentDescription = null,
        tint = if (color == null) Slate500 else folderTone(color).content,
        modifier = modifier,
    )
}

/** Chip nhỏ ghi tên thư mục, dùng trên thẻ ghi chú và trong trình soạn. */
@Composable
internal fun FolderTag(name: String, color: Int, onClick: (() -> Unit)? = null) {
    val tone = folderTone(color)
    Surface(
        color = tone.container,
        shape = RoundedCornerShape(8.dp),
        onClick = onClick ?: {},
        enabled = onClick != null,
    ) {
        Row(
            Modifier.padding(start = 6.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_folder), null, tint = tone.content, modifier = Modifier.size(13.dp))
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
        containerColor = PureWhite,
        icon = { FolderIcon(color, Modifier.size(32.dp)) },
        title = { Text(if (initial == null) "Thư mục mới" else "Sửa thư mục") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(FolderRepository.MAX_NAME); error = null },
                    label = { Text("Tên thư mục") },
                    placeholder = { Text("Giải tích, Mạng máy tính…") },
                    isError = error != null,
                    supportingText = { Text(error ?: "${name.trim().length}/${FolderRepository.MAX_NAME}") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text("Màu", style = MaterialTheme.typography.labelLarge, color = Slate500)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FolderPalette.forEachIndexed { index, tone ->
                        val picked = index == color
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(tone.content)
                                .border(if (picked) 3.dp else 0.dp, if (picked) Slate900.copy(alpha = 0.25f) else tone.content, CircleShape)
                                .clickable(role = Role.RadioButton) { color = index }
                                .semantics { contentDescription = tone.name; selected = picked },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (picked) Icon(Icons.Filled.Check, null, tint = PureWhite, modifier = Modifier.size(18.dp))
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
        containerColor = PureWhite,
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
                    HorizontalDivider(Modifier.padding(vertical = 6.dp, horizontal = 12.dp), color = Slate200)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { creating = true }
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_folder_add), null, tint = Indigo600, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(16.dp))
                        Text("Thư mục mới", color = Indigo600, fontWeight = FontWeight.Medium)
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
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Slate100 else PureWhite)
            .clickable(onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FolderIcon(color)
        Spacer(Modifier.width(16.dp))
        Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        if (count != null) Text("$count", style = MaterialTheme.typography.labelMedium, color = Slate500)
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Filled.Check, "Đang chọn", tint = Indigo600, modifier = Modifier.size(20.dp))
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
) {
    BackHandler(onBack = onBack)
    var editing by remember { mutableStateOf<Folder?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Folder?>(null) }

    Scaffold(
        containerColor = Slate50,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Slate50),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
                },
                title = { Text("Thư mục") },
                actions = {
                    IconButton(onClick = { creating = true }) {
                        Icon(painterResource(R.drawable.ic_folder_add), "Thư mục mới")
                    }
                },
            )
        },
        floatingActionButton = {
            if (folders.isNotEmpty()) ExtendedFloatingActionButton(
                onClick = { creating = true },
                containerColor = Indigo600,
                contentColor = PureWhite,
                shape = RoundedCornerShape(16.dp),
                icon = { Icon(painterResource(R.drawable.ic_folder_add), null) },
                text = { Text("Thư mục mới", fontWeight = FontWeight.SemiBold) },
            )
        },
    ) { padding ->
        if (folders.isEmpty()) {
            Column(
                Modifier.padding(padding).fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Surface(color = folderTone(5).container, shape = RoundedCornerShape(24.dp)) {
                    FolderIcon(5, Modifier.padding(18.dp).size(36.dp))
                }
                Spacer(Modifier.height(16.dp))
                Text("Sắp xếp ghi chú theo môn học", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Tạo thư mục như Giải tích, Tiếng Anh… rồi chuyển ghi chú vào bằng cách nhấn giữ ghi chú.",
                    style = MaterialTheme.typography.bodyMedium, color = Slate500, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                androidx.compose.material3.Button(
                    onClick = { creating = true },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Indigo600),
                ) {
                    Icon(painterResource(R.drawable.ic_folder_add), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Tạo thư mục đầu tiên")
                }
            }
        } else {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(folders, key = { it.id }) { folder ->
                    FolderCard(folder, onOpen = { onOpen(folder.id) },
                        onEdit = { editing = folder }, onDelete = { deleting = folder })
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
            containerColor = PureWhite,
            title = { Text("Xóa thư mục \"${folder.name}\"?") },
            text = {
                Text(
                    if (folder.count == 0) "Thư mục đang trống."
                    else "${folder.count} ghi chú trong thư mục sẽ chuyển ra \"Không thư mục\". Ghi chú không bị xóa."
                )
            },
            confirmButton = {
                TextButton(onClick = { onDelete(folder); deleting = null }) { Text("Xóa thư mục") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Hủy") } },
        )
    }
}

@Composable
private fun FolderCard(folder: Folder, onOpen: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val tone = folderTone(folder.color)
    var menu by remember { mutableStateOf(false) }
    Surface(
        onClick = onOpen,
        color = tone.container,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, tone.content.copy(alpha = 0.08f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = PureWhite.copy(alpha = 0.7f), shape = RoundedCornerShape(12.dp)) {
                FolderIcon(folder.color, Modifier.padding(9.dp).size(26.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(folder.name, style = MaterialTheme.typography.titleMedium, color = tone.content,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (folder.count == 0) "Trống" else "${folder.count} ghi chú",
                    style = MaterialTheme.typography.bodySmall, color = tone.content.copy(alpha = 0.75f))
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, "Tùy chọn thư mục ${folder.name}", tint = tone.content)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = PureWhite) {
                    DropdownMenuItem(text = { Text("Đổi tên và màu") }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text("Xóa thư mục") }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}
