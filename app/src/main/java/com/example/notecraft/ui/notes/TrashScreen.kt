package com.example.notecraft.ui.notes

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.ui.components.EmptyState
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import com.example.notecraft.ui.theme.Spacing
import com.example.notecraft.util.NoteText
import com.example.notecraft.util.TrashPolicy
import kotlinx.coroutines.launch

@Composable
internal fun TrashScreen(vm: NoteListViewModel, uid: String, onBack: () -> Unit) {
    val notes by remember(vm, uid) { vm.trash(uid) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    fun report(message: String) = scope.launch {
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(message)
    }
    TrashContent(
        notes = notes,
        snackbar = snackbar,
        onBack = onBack,
        onRestore = { picked ->
            scope.launch {
                val done = vm.restore(picked)
                report(
                    when {
                        done == picked.size -> "Đã khôi phục $done ghi chú"
                        done == 0 -> "Ghi chú đã thay đổi ở máy khác, chưa khôi phục"
                        else -> "Đã khôi phục $done/${picked.size} ghi chú, số còn lại vừa thay đổi ở máy khác"
                    },
                )
            }
        },
        onPurge = { picked ->
            scope.launch {
                val done = vm.purge(picked)
                report(
                    if (done == picked.size) "Đã xóa vĩnh viễn $done ghi chú"
                    else "Đã xóa vĩnh viễn $done/${picked.size} ghi chú, số còn lại vừa thay đổi ở máy khác",
                )
            }
        },
    )
}

private val IdSetSaver = Saver<Set<String>, ArrayList<String>>(save = { ArrayList(it) }, restore = { it.toSet() })

/**
 * Thùng rác không phụ thuộc ViewModel (để preview được).
 * Chạm hoặc nhấn giữ một ghi chú để chọn; khi đã chọn, chạm để chọn/bỏ chọn thêm.
 * Mọi thao tác xóa vĩnh viễn đều qua dialog xác nhận có ghi số lượng.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrashContent(
    notes: List<NoteEntity>,
    onBack: () -> Unit,
    onRestore: (List<NoteEntity>) -> Unit,
    onPurge: (List<NoteEntity>) -> Unit,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    now: Long = remember { System.currentTimeMillis() },
    initialSelection: Set<String> = emptySet(),
) {
    var selected by rememberSaveable(stateSaver = IdSetSaver) { mutableStateOf(initialSelection) }
    var confirmIds by rememberSaveable(stateSaver = IdSetSaver) { mutableStateOf(emptySet()) }
    var menuOpen by remember { mutableStateOf(false) }

    // Ghi chú vừa bị khôi phục/xóa (kể cả từ máy khác) thì bỏ khỏi lựa chọn.
    LaunchedEffect(notes) {
        val ids = notes.mapTo(HashSet()) { it.id }
        selected = selected intersect ids
        confirmIds = confirmIds intersect ids
    }
    val selecting = selected.isNotEmpty()
    val picked = notes.filter { it.id in selected }
    fun toggle(id: String) { selected = if (id in selected) selected - id else selected + id }

    BackHandler { if (selecting) selected = emptySet() else onBack() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (selecting) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    title = { Text("Đã chọn ${selected.size}") },
                    navigationIcon = {
                        IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Filled.Close, "Bỏ chọn") }
                    },
                    actions = {
                        val all = selected.size == notes.size
                        TextButton(onClick = { selected = if (all) emptySet() else notes.mapTo(HashSet()) { it.id } }) {
                            Text(if (all) "Bỏ chọn tất cả" else "Chọn tất cả")
                        }
                    },
                )
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    title = { Text("Thùng rác (${notes.size})") },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
                    },
                    actions = {
                        if (notes.isNotEmpty()) Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, "Tùy chọn thùng rác") }
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Chọn tất cả") },
                                    onClick = { menuOpen = false; selected = notes.mapTo(HashSet()) { it.id } },
                                )
                                DropdownMenuItem(
                                    text = { Text("Xóa vĩnh viễn tất cả", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                    onClick = { menuOpen = false; confirmIds = notes.mapTo(HashSet()) { it.id } },
                                )
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (selecting) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Spacing.lg, vertical = Spacing.md),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        OutlinedButton(
                            onClick = { onRestore(picked); selected = emptySet() },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text("Khôi phục") }
                        Button(
                            onClick = { confirmIds = selected },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text("Xóa vĩnh viễn") }
                    }
                }
            }
        },
    ) { padding ->
        if (notes.isEmpty()) {
            EmptyState(
                icon = rememberVectorPainter(Icons.Filled.Delete),
                title = "Thùng rác trống",
                body = "Ghi chú bạn xóa sẽ nằm ở đây ${TrashPolicy.DAYS} ngày để có thể khôi phục.",
                modifier = Modifier.padding(padding),
            )
        } else LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item {
                Text(
                    "Ghi chú tự xóa vĩnh viễn sau ${TrashPolicy.DAYS} ngày trong thùng rác. " +
                        "Chạm vào ghi chú để chọn nhiều. Khi khôi phục, bạn cần đặt lại lời nhắc nếu có.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(notes, key = { it.id }) { note ->
                TrashCard(
                    note = note,
                    now = now,
                    selecting = selecting,
                    checked = note.id in selected,
                    onToggle = { toggle(note.id) },
                    onRestore = { onRestore(listOf(note)) },
                    onPurge = { confirmIds = setOf(note.id) },
                )
            }
        }
    }

    val toPurge = notes.filter { it.id in confirmIds }
    if (toPurge.isNotEmpty()) {
        ConfirmPurgeDialog(
            notes = toPurge,
            onDismiss = { confirmIds = emptySet() },
            onConfirm = {
                onPurge(toPurge)
                confirmIds = emptySet()
                selected = emptySet()
            },
        )
    }
}

@Composable
private fun TrashCard(
    note: NoteEntity,
    now: Long,
    selecting: Boolean,
    checked: Boolean,
    onToggle: () -> Unit,
    onRestore: () -> Unit,
    onPurge: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (checked) colors.primaryContainer else colors.surfaceContainerLowest,
        border = if (checked) BorderStroke(2.dp, colors.primary) else BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() }),
    ) {
        Column(Modifier.padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.lg, bottom = Spacing.xs)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    NoteText.displayTitle(note.title), style = MaterialTheme.typography.titleMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = Spacing.sm),
                )
                // Ô chọn chỉ để hiển thị: cả thẻ mới là vùng chạm (toggleable ở trên).
                if (selecting) Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(end = Spacing.sm))
            }
            val snippet = NoteText.cardPreview(note.content, max = 160)
            if (snippet.isNotEmpty()) Text(
                snippet,
                maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.xs, end = Spacing.sm),
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
                Column(Modifier.weight(1f).padding(vertical = Spacing.sm)) {
                    Text(
                        DateFormat.format("dd/MM/yyyy · HH:mm", note.updatedAt).toString(),
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                    )
                    val soon = TrashPolicy.daysLeft(note.updatedAt, now) <= 3
                    Text(
                        TrashPolicy.daysLeftLabel(note.updatedAt, now),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (soon) colors.error else colors.onSurfaceVariant,
                    )
                }
                if (!selecting) {
                    TextButton(onClick = onRestore) { Text("Khôi phục") }
                    IconButton(onClick = onPurge) {
                        Icon(Icons.Filled.Delete, "Xóa vĩnh viễn", tint = colors.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfirmPurgeDialog(notes: List<NoteEntity>, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val count = notes.size
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text("Xóa vĩnh viễn $count ghi chú?") },
        text = {
            Text(
                if (count == 1) "Ghi chú \"${NoteText.displayTitle(notes.first().title)}\" sẽ bị xóa khỏi máy này và tài khoản đồng bộ. Không thể khôi phục lại."
                else "$count ghi chú đã chọn sẽ bị xóa khỏi máy này và tài khoản đồng bộ. Không thể khôi phục lại.",
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Xóa $count ghi chú") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
    )
}

// ---------- Preview ----------
private const val PREVIEW_NOW = 1_797_000_000_000L
private val previewTrash = PreviewData.notes.mapIndexed { i, n ->
    n.copy(isDeleted = true, updatedAt = PREVIEW_NOW - longArrayOf(1, 12, 28)[i] * 86_400_000L)
}

@ThemePreviews
@Composable
private fun TrashPreview() = PreviewSurface(padding = 0.dp) {
    TrashContent(previewTrash, onBack = {}, onRestore = {}, onPurge = {}, now = PREVIEW_NOW)
}

@Preview(name = "Thùng rác – đang chọn", showBackground = true, widthDp = 360, heightDp = 720)
@Composable
private fun TrashSelectingPreview() = PreviewSurface(padding = 0.dp) {
    TrashContent(
        previewTrash, onBack = {}, onRestore = {}, onPurge = {}, now = PREVIEW_NOW,
        initialSelection = setOf(previewTrash[0].id, previewTrash[2].id),
    )
}

@Preview(name = "Xác nhận xóa nhiều", showBackground = true, widthDp = 360)
@Composable
private fun ConfirmPurgePreview() = PreviewSurface { ConfirmPurgeDialog(previewTrash, onDismiss = {}, onConfirm = {}) }

@Preview(name = "Thùng rác – trống", showBackground = true, widthDp = 360, heightDp = 400)
@Composable
private fun TrashEmptyPreview() = PreviewSurface(padding = 0.dp) {
    TrashContent(emptyList(), onBack = {}, onRestore = {}, onPurge = {})
}
