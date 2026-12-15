package com.example.notecraft.ui.notes

import com.example.notecraft.ui.components.AssistantButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.theme.Amber
import com.example.notecraft.ui.theme.Indigo50
import com.example.notecraft.ui.theme.Indigo600
import com.example.notecraft.ui.theme.Indigo900
import com.example.notecraft.ui.theme.PureWhite
import com.example.notecraft.ui.theme.Slate100
import com.example.notecraft.ui.theme.Slate200
import com.example.notecraft.ui.theme.Slate50
import com.example.notecraft.ui.theme.Slate500
import com.example.notecraft.ui.theme.categoryColors
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteListScreen(
    onOpenNote: (String) -> Unit,
    onNewNote: () -> Unit,
    onAccount: () -> Unit,
    onChat: () -> Unit,
) {
    val container = appContainer()
    val vm: NoteListViewModel = viewModel(factory = viewModelFactory { initializer { NoteListViewModel(container) } })
    val notes by vm.notes.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val category by vm.category.collectAsStateWithLifecycle()
    val user by vm.user.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }
    var isGrid by rememberSaveable { mutableStateOf(true) }
    var showTrash by rememberSaveable { mutableStateOf(false) }

    // Nhập một hoặc nhiều file .md
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.import(context.contentResolver, uris)
    }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    // Danh mục đang lọc không còn ghi chú nào thì quay về "Tất cả"
    LaunchedEffect(categories) {
        if (category != null && category !in categories) vm.category.value = null
    }

    if (showTrash) {
        androidx.compose.runtime.key(user?.uid) {
            TrashScreen(vm, user?.uid.orEmpty(), onBack = { showTrash = false })
        }
        return
    }

    Scaffold(
        containerColor = Slate50,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Slate50),
                    title = {
                        Column {
                            Text("NoteCraft", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                user?.email ?: "Offline · Lưu trên thiết bị",
                                style = MaterialTheme.typography.bodySmall,
                                color = Slate500,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    actions = {
                        AssistantButton(onClick = onChat)
                        IconButton(onClick = { isGrid = !isGrid }) {
                            Text(
                                if (isGrid) "☰" else "⊞",
                                fontSize = 18.sp,
                                color = Slate500,
                            )
                        }
                        IconButton(onClick = onAccount) {
                            Icon(Icons.Filled.AccountCircle, contentDescription = "Tài khoản")
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Thêm")
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("Thùng rác") },
                                    onClick = { menuOpen = false; showTrash = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("Nhập file .md") },
                                    onClick = {
                                        menuOpen = false
                                        importLauncher.launch(arrayOf("text/*", "application/octet-stream"))
                                    },
                                )
                            }
                        }
                    },
                )
                if (sync.running) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewNote,
                shape = RoundedCornerShape(16.dp),
                containerColor = Indigo600,
                contentColor = PureWhite,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Ghi chú mới", fontWeight = FontWeight.SemiBold) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            TextField(
                value = query,
                onValueChange = { vm.query.value = it },
                placeholder = { Text("Tìm kiếm ghi chú, công thức...", color = Slate500) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Slate500) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { vm.query.value = "" }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Xóa tìm kiếm", tint = Slate500)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Slate100,
                    unfocusedContainerColor = Slate100,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )

            if (categories.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = category == null,
                            onClick = { vm.category.value = null },
                            label = { Text("Tất cả") },
                            shape = RoundedCornerShape(20.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Indigo50,
                                selectedLabelColor = Indigo900,
                            ),
                        )
                    }
                    items(categories) { name ->
                        FilterChip(
                            selected = category == name,
                            onClick = { vm.category.value = if (category == name) null else name },
                            label = { Text(name) },
                            shape = RoundedCornerShape(20.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Indigo50,
                                selectedLabelColor = Indigo900,
                            ),
                        )
                    }
                }
            }

            if (notes.isEmpty()) {
                EmptyState(searching = query.isNotBlank() || category != null)
            } else if (isGrid) {
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(2),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalItemSpacing = 10.dp,
                ) {
                    items(notes, key = { it.id }) { note ->
                        NoteCardItem(note = note, compact = true, vm = vm, snackbar = snackbar, onOpenNote = onOpenNote, scope = scope)
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(notes, key = { it.id }) { note ->
                        NoteCardItem(note = note, compact = false, vm = vm, snackbar = snackbar, onOpenNote = onOpenNote, scope = scope)
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteCardItem(
    note: NoteEntity,
    compact: Boolean,
    vm: NoteListViewModel,
    snackbar: SnackbarHostState,
    onOpenNote: (String) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    NoteCard(
        note = note,
        compact = compact,
        onClick = { onOpenNote(note.id) },
        onTogglePin = { vm.setPinned(note, !note.pinned) },
        onDelete = {
            scope.launch {
                val deleted = vm.delete(note) ?: return@launch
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
        },
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun NoteCard(
    note: NoteEntity,
    compact: Boolean,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val hasMath = note.content.contains("$$")
    Box {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = PureWhite),
            border = BorderStroke(1.dp, Slate200),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = { menuOpen = true }),
        ) {
            Column(Modifier.padding(14.dp)) {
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
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = "Đã ghim",
                            tint = Amber,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                val snippet = NoteText.snippet(note.content, max = if (compact) 120 else 160)
                if (snippet.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        snippet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Slate500,
                        maxLines = if (compact) 4 else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (note.category.isNotBlank()) {
                        val (bg, fg) = categoryColors(note.category)
                        Surface(
                            color = bg,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                note.category,
                                style = MaterialTheme.typography.labelSmall,
                                color = fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    if (hasMath) {
                        Surface(
                            color = Indigo50,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                "∑ LaTeX",
                                style = MaterialTheme.typography.labelSmall,
                                color = Indigo900,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                    }
                    note.reminderAt?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Notifications,
                                contentDescription = "Có nhắc ôn tập",
                                tint = Indigo600,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                NoteText.formatTime(it),
                                style = MaterialTheme.typography.labelSmall,
                                color = Indigo600,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    NoteText.formatTime(note.updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = Slate500,
                )
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(if (note.pinned) "Bỏ ghim" else "Ghim lên đầu") },
                onClick = { menuOpen = false; onTogglePin() },
            )
            DropdownMenuItem(
                text = { Text("Xóa") },
                onClick = { menuOpen = false; onDelete() },
            )
        }
    }
}

@Composable
private fun EmptyState(searching: Boolean) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                color = Indigo50,
                shape = RoundedCornerShape(20.dp),
            ) {
                Text(
                    if (searching) "🔍" else "📝",
                    fontSize = 28.sp,
                    modifier = Modifier.padding(16.dp),
                )
            }
            Text(
                if (searching) "Không tìm thấy ghi chú phù hợp" else "Chưa có ghi chú nào",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                if (searching) "Thử từ khóa khác hoặc bỏ lọc danh mục."
                else "Bấm \"Ghi chú mới\" để bắt đầu viết Markdown và công thức toán.",
                style = MaterialTheme.typography.bodyMedium,
                color = Slate500,
                textAlign = TextAlign.Center,
            )
        }
    }
}
