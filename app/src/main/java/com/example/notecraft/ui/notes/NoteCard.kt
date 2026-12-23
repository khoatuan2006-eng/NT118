package com.example.notecraft.ui.notes

import com.example.notecraft.ui.components.NcIcons
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.example.notecraft.ui.components.EmptyState
import com.example.notecraft.data.local.SHARED_FILTER
import com.example.notecraft.ui.components.LoadingState
import com.example.notecraft.ui.theme.Spacing
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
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
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.notecraft.R
import com.example.notecraft.data.Folder
import com.example.notecraft.data.FolderRepository
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.NoteRoom
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.components.AssistantButton
import com.example.notecraft.ui.theme.folderTone
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.CoroutineScope
import com.example.notecraft.ui.theme.PinnedTint
import kotlinx.coroutines.launch

@Composable
internal fun NoteCardItem(
    note: NoteEntity,
    compact: Boolean,
    folderOf: Map<String, Folder>,
    rooms: List<NoteRoom>,
    vm: NoteListViewModel,
    snackbar: SnackbarHostState,
    onOpenNote: (String) -> Unit,
    scope: CoroutineScope,
    onMove: () -> Unit,
) {
    NoteCard(
        note = note,
        compact = compact,
        folder = note.folderId?.let(folderOf::get),
        rooms = rooms,
        onClick = { onOpenNote(note.id) },
        onTogglePin = { vm.setPinned(note, !note.pinned) },
        onMove = onMove,
        onDelete = if (note.isShared) {
            { vm.leave(note) }
        } else { {
            scope.launch {
                val deleted = vm.delete(note)
                if (deleted == null) {
                    snackbar.showSnackbar("Ghi chú vừa thay đổi. Thử lại.")
                    return@launch
                }
                snackbar.currentSnackbarData?.dismiss()
                val result = snackbar.showSnackbar(
                    "Đã chuyển vào thùng rác",
                    actionLabel = "Hoàn tác",
                    duration = SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed && !vm.restore(deleted)) {
                    snackbar.showSnackbar("Ghi chú đã thay đổi. Hãy kiểm tra thùng rác.")
                }
            }
        } },
    )
}

/** "Nhóm mạng", "Nhóm mạng +1", hoặc "Nhóm mạng · riêng tư" khi đã gắn vào buổi mà cả phòng chưa xem được. */
internal fun roomLabel(rooms: List<NoteRoom>): String {
    val first = rooms.firstOrNull { !it.isPrivate } ?: rooms.first()
    return first.spaceName + (if (rooms.size > 1) " +${rooms.size - 1}" else "") + if (first.isPrivate) " · riêng tư" else ""
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun NoteCard(
    note: NoteEntity,
    compact: Boolean,
    folder: Folder?,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    rooms: List<NoteRoom> = emptyList(),
) {
    var menuOpen by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    val hasMath = note.content.contains("$$")
    val pinLabel = if (note.pinned) "Bỏ ghim" else "Ghim lên đầu"
    val deleteLabel = if (note.isShared) "Rời khỏi ghi chú" else "Chuyển vào thùng rác"
    val requestDelete = { if (note.isShared) confirmLeave = true else onDelete() }
    Box {
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClickLabel = "Mở ghi chú",
                    onLongClickLabel = "Tùy chọn ghi chú",
                    onClick = onClick,
                    onLongClick = { menuOpen = true },
                )
                // Nhấn giữ khó khám phá và TalkBack không biết: cung cấp các thao tác thay thế.
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(pinLabel) { onTogglePin(); true },
                        CustomAccessibilityAction("Chuyển vào thư mục") { onMove(); true },
                        CustomAccessibilityAction(deleteLabel) { requestDelete(); true },
                    )
                },
        ) {
            Column(Modifier.padding(Spacing.lg)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        NoteText.displayTitle(note.title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (note.pinned) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Filled.Star, contentDescription = "Đã ghim", tint = PinnedTint, modifier = Modifier.size(18.dp))
                    }
                }
                val snippet = NoteText.cardPreview(note.content, max = if (compact) 120 else 160)
                if (snippet.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        snippet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (compact) 4 else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (note.isShared) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(rememberVectorPainter(NcIcons.People), contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(
                                (note.sharedBy ?: "Được chia sẻ") + if (note.readOnly) " · chỉ xem" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (rooms.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(rememberVectorPainter(NcIcons.People), contentDescription = "Trong phòng",
                                tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(
                                roomLabel(rooms),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (folder != null) FolderTag(folder.name, folder.color)
                    if (hasMath) {
                        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.extraSmall) {
                            Text(
                                "∑ LaTeX",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                    }
                    note.reminderAt?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Notifications, contentDescription = "Có lịch nhắc", tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(NoteText.reviewLabel(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(NoteText.formatTime(note.updatedAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
            DropdownMenuItem(
                text = { Text(pinLabel) },
                leadingIcon = { Icon(Icons.Filled.Star, null) },
                onClick = { menuOpen = false; onTogglePin() },
            )
            DropdownMenuItem(
                text = { Text("Chuyển vào thư mục…") },
                leadingIcon = { Icon(rememberVectorPainter(NcIcons.Folder), null) },
                onClick = { menuOpen = false; onMove() },
            )
            DropdownMenuItem(
                text = { Text(deleteLabel) },
                leadingIcon = { Icon(if (note.isShared) Icons.Filled.Close else Icons.Filled.Delete, null) },
                onClick = { menuOpen = false; requestDelete() },
            )
        }
    }
    if (confirmLeave) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Rời khỏi ghi chú?") },
            text = { Text("\"${NoteText.displayTitle(note.title)}\" sẽ biến mất khỏi danh sách của bạn. Muốn xem lại, hãy nhờ ${note.sharedBy ?: "người chia sẻ"} mời lại.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { confirmLeave = false; onDelete() }) { Text("Rời khỏi") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmLeave = false }) { Text("Hủy") }
            },
        )
    }
}
