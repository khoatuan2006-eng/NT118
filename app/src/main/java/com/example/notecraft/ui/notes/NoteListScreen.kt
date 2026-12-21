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
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.components.AssistantButton
import com.example.notecraft.ui.theme.folderTone
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.CoroutineScope
import com.example.notecraft.ui.theme.PinnedTint
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteListScreen(
    onOpenNote: (String) -> Unit,
    onNewNote: (folder: String?) -> Unit,
    onAccount: () -> Unit,
    onChat: () -> Unit,
    onSpaces: () -> Unit = {},
) {
    val container = appContainer()
    val vm: NoteListViewModel = viewModel(factory = viewModelFactory { initializer { NoteListViewModel(container) } })
    val loadedNotes by vm.notes.collectAsStateWithLifecycle()
    val notes = loadedNotes.orEmpty()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val total by vm.total.collectAsStateWithLifecycle()
    val sharedCount by vm.sharedCount.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val category by vm.category.collectAsStateWithLifecycle()
    val user by vm.user.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    var menuOpen by remember { mutableStateOf(false) }
    var isGrid by rememberSaveable { mutableStateOf(true) }
    var showTrash by rememberSaveable { mutableStateOf(false) }
    var showFolders by rememberSaveable { mutableStateOf(false) }
    var showAsk by rememberSaveable { mutableStateOf(false) }
    val askVm: com.example.notecraft.ui.agent.AgentAskViewModel = viewModel(
        factory = viewModelFactory { initializer { com.example.notecraft.ui.agent.AgentAskViewModel(container) } },
    )
    var creatingFolder by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<NoteEntity?>(null) }

    if (showAsk) com.example.notecraft.ui.agent.AgentAskSheet(askVm, onClose = { showAsk = false }, onOpenNote = onOpenNote)
    androidx.compose.runtime.LaunchedEffect(askVm.message) {
        askVm.message?.let { snackbar.showSnackbar(it); askVm.message = null }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.import(context.contentResolver, uris)
    }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    // Thư mục đang xem bị xóa/đổi tên ở máy khác thì quay về "Tất cả ghi chú".
    LaunchedEffect(folders) {
        val current = category
        if (current != null && current != SHARED_FILTER && folders.none { it.id == current }) vm.category.value = null
    }
    val showingShared = category == SHARED_FILTER
    // Ghi chú mới tạo khi đang xem "Được chia sẻ" thì không thuộc thư mục nào.
    val newNoteFolder = category.takeUnless { showingShared }
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    BackHandler(enabled = !drawer.isOpen && category != null && query.isEmpty()) { vm.category.value = null }

    if (showTrash) {
        androidx.compose.runtime.key(user?.uid) {
            TrashScreen(vm, user?.uid.orEmpty(), onBack = { showTrash = false })
        }
        return
    }
    if (showFolders) {
        FoldersScreen(
            folders = folders,
            onBack = { showFolders = false },
            onOpen = { vm.category.value = it; showFolders = false },
            onCreate = { name, color -> folderError(vm.createFolder(name, color)) },
            onEdit = { folder, name, color -> folderError(vm.editFolder(folder.id, name, color)) },
            onDelete = { vm.deleteFolder(it) },
        )
        return
    }

    val folderOf = remember(folders) { folders.associateBy { it.id } }
    val current = category?.let(folderOf::get)
    val closeThen = { action: () -> Unit -> scope.launch { drawer.close() }; action() }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            // Ngăn kéo hẹp (~3/4 màn hình) để vẫn thấy danh sách phía sau.
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.background,
                drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                modifier = Modifier.width(280.dp),
            ) {
                DrawerContent(
                    email = user?.email,
                    name = user?.let { it.name?.takeIf(String::isNotBlank) ?: it.email?.substringBefore('@') },
                    total = total,
                    sharedCount = sharedCount,
                    folders = folders,
                    selected = category,
                    onAll = { closeThen { vm.category.value = null } },
                    onShared = { closeThen { vm.category.value = SHARED_FILTER } },
                    onSpaces = { closeThen(onSpaces) },
                    onFolder = { id -> closeThen { vm.category.value = id } },
                    onNewFolder = { closeThen { creatingFolder = true } },
                    onManage = { closeThen { showFolders = true } },
                    onTrash = { closeThen { showTrash = true } },
                    onAccount = { closeThen(onAccount) },
                )
            }
        },
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Column {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                        navigationIcon = {
                            IconButton(onClick = { scope.launch { drawer.open() } }) {
                                Icon(Icons.Filled.Menu, contentDescription = "Mở thư mục và menu")
                            }
                        },
                        title = {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (current != null) {
                                        FolderIcon(current.color, Modifier.size(20.dp))
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(
                                        current?.name ?: if (showingShared) "Được chia sẻ với tôi" else "Tất cả ghi chú",
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    buildString {
                                        if (loadedNotes != null) append("${notes.size} ghi chú")
                                        if (user == null) {
                                            if (isNotEmpty()) append(" · ")
                                            append("Lưu trên máy")
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        actions = {
                            AssistantButton(onClick = onChat)
                            IconButton(onClick = { isGrid = !isGrid }) {
                                Icon(
                                    rememberVectorPainter(if (isGrid) NcIcons.ViewList else NcIcons.ViewGrid),
                                    contentDescription = if (isGrid) "Xem dạng danh sách" else "Xem dạng lưới",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = "Thêm")
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                                    if (!user?.uid.isNullOrEmpty()) DropdownMenuItem(
                                        text = { Text("Hỏi agent") },
                                        onClick = { menuOpen = false; showAsk = true },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Nhập file .md") },
                                        leadingIcon = { Icon(rememberVectorPainter(NcIcons.UploadFile), null) },
                                        onClick = {
                                            menuOpen = false
                                            importLauncher.launch(arrayOf("text/*", "application/octet-stream"))
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Quản lý thư mục") },
                                        leadingIcon = { Icon(rememberVectorPainter(NcIcons.Folder), null) },
                                        onClick = { menuOpen = false; showFolders = true },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Thùng rác") },
                                        leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                        onClick = { menuOpen = false; showTrash = true },
                                    )
                                }
                            }
                        },
                    )
                    if (sync.running && !refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = { onNewNote(newNoteFolder) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Ghi chú mới", fontWeight = FontWeight.SemiBold) },
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                SearchField(query, onChange = { vm.query.value = it })

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item(key = "spaces-entry") {
                        androidx.compose.material3.AssistChip(
                            onClick = onSpaces,
                            shape = MaterialTheme.shapes.small,
                            colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                leadingIconContentColor = MaterialTheme.colorScheme.primary,
                            ),
                            border = null,
                            leadingIcon = {
                                Icon(
                                    rememberVectorPainter(NcIcons.People),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = {
                                Text(
                                    "Phòng nhóm",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            },
                        )
                    }
                    if (folders.isNotEmpty()) {
                        item(key = "spaces-divider") {
                            Box(
                                Modifier
                                    .size(width = 1.dp, height = 22.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant),
                            )
                        }
                        item(key = "all-folders") {
                            FolderFilterChip("Tất cả", null, selected = category == null) { vm.category.value = null }
                        }
                        items(folders, key = { it.id }) { folder ->
                            FolderFilterChip(folder.name, folder.color, selected = category == folder.id) {
                                vm.category.value = if (category == folder.id) null else folder.id
                            }
                        }
                    }
                }

                val list: @Composable () -> Unit = {
                when {
                    loadedNotes == null -> LoadingState("Đang tải ghi chú")
                    notes.isEmpty() && showingShared && query.isBlank() -> PullableEmpty {
                        EmptyState(
                            icon = rememberVectorPainter(NcIcons.People),
                            title = "Chưa có ghi chú nào được chia sẻ",
                            body = "Khi ai đó chia sẻ ghi chú cho email của bạn, kéo xuống để cập nhật.",
                        )
                    }
                    notes.isEmpty() && showingShared -> PullableEmpty {
                        NotesEmptyState(searching = true, folder = null, onNew = {})
                    }
                    notes.isEmpty() -> NotesEmptyState(
                        searching = query.isNotBlank(),
                        folder = current?.name,
                        onNew = { onNewNote(newNoteFolder) },
                    )
                    // Cột tự thích ứng (tối thiểu 150dp): 2 cột trên điện thoại từ 360dp, 3–5 cột trên máy tính bảng/màn ngang.
                    isGrid -> LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Adaptive(150.dp),
                        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm, bottom = 96.dp),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                        verticalItemSpacing = Spacing.md,
                    ) {
                        items(notes, key = { it.id }) { note ->
                            NoteCardItem(note, compact = true, folderOf, vm, snackbar, onOpenNote, scope) { moving = note }
                        }
                    }
                    else -> LazyColumn(
                        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        items(notes, key = { it.id }) { note ->
                            NoteCardItem(note, compact = false, folderOf, vm, snackbar, onOpenNote, scope) { moving = note }
                        }
                    }
                }
                }
                // Chỉ mục "Được chia sẻ với tôi" kéo xuống để cập nhật; các mục khác đồng bộ nền như cũ.
                if (showingShared) {
                    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                        isRefreshing = refreshing,
                        onRefresh = vm::refreshShared,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) { list() }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth()) { list() }
                }
            }
        }
    }

    if (creatingFolder) FolderDialog(
        initial = null,
        suggestedColor = folders.size % com.example.notecraft.ui.theme.FolderPalette.size,
        onDismiss = { creatingFolder = false },
        onSave = { name, color ->
            val result = vm.createFolder(name, color)
            folderError(result).also {
                if (result is FolderRepository.Result.Ok) { creatingFolder = false; vm.category.value = result.id }
            }
        },
    )
    moving?.let { note ->
        FolderPickerSheet(
            folders = folders,
            current = note.folderId,
            onDismiss = { moving = null },
            onPick = { folder -> moving = null; vm.moveNote(note, folder) },
            onCreate = { name, color -> vm.createFolder(name, color) },
        )
    }
}

/** Trạng thái trống vẫn kéo xuống được để cập nhật (PullToRefreshBox cần nội dung cuộn được). */
@Composable
private fun PullableEmpty(content: @Composable () -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) { item { Box(Modifier.fillParentMaxSize()) { content() } } }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text("Tìm ghi chú, công thức…", color = MaterialTheme.colorScheme.onSurfaceVariant) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Filled.Clear, contentDescription = "Xóa tìm kiếm", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.extraLarge,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = 6.dp),
    )
}

@Composable
private fun FolderFilterChip(label: String, color: Int?, selected: Boolean, onClick: () -> Unit) {
    val tone = color?.let(::folderTone)
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        leadingIcon = if (tone != null) {
            { Box(Modifier.size(10.dp).clip(CircleShape).background(tone.content)) }
        } else null,
        shape = MaterialTheme.shapes.small,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            selectedContainerColor = tone?.container ?: MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = tone?.content ?: MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true, selected = selected, borderColor = MaterialTheme.colorScheme.outlineVariant, selectedBorderColor = Color.Transparent,
        ),
    )
}

/** Ngăn kéo bên trái: tất cả ghi chú, thư mục (thu gọn được), thùng rác, tài khoản. */
@Composable
private fun DrawerContent(
    email: String?,
    name: String?,
    total: Int,
    sharedCount: Int,
    folders: List<Folder>,
    selected: String?,
    onAll: () -> Unit,
    onShared: () -> Unit,
    onFolder: (String) -> Unit,
    onNewFolder: () -> Unit,
    onManage: () -> Unit,
    onTrash: () -> Unit,
    onAccount: () -> Unit,
    onSpaces: () -> Unit = {},
) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    val arrow by animateFloatAsState(if (expanded) 0f else -90f, label = "folders-arrow")
    val itemColors = NavigationDrawerItemDefaults.colors(
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedIconColor = MaterialTheme.colorScheme.primary,
        unselectedContainerColor = Color.Transparent,
    )
    val itemPadding = Modifier.padding(horizontal = 12.dp)

    Column(Modifier.fillMaxSize()) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(start = 24.dp, end = 16.dp, top = 24.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(12.dp)) {
                Icon(rememberVectorPainter(NcIcons.Reminder), null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(8.dp).size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("NoteCraft", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(email ?: "Chưa đăng nhập · lưu trên máy", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        NavigationDrawerItem(
            label = { Text("Tất cả ghi chú") },
            icon = { Icon(rememberVectorPainter(NcIcons.Notes), null) },
            badge = { Text("$total", style = MaterialTheme.typography.labelMedium) },
            selected = selected == null,
            onClick = onAll,
            colors = itemColors,
            modifier = itemPadding,
        )
        if (sharedCount > 0 || selected == SHARED_FILTER) NavigationDrawerItem(
            label = { Text("Được chia sẻ với tôi") },
            icon = { Icon(rememberVectorPainter(NcIcons.People), null) },
            badge = { Text("$sharedCount", style = MaterialTheme.typography.labelMedium) },
            selected = selected == SHARED_FILTER,
            onClick = onShared,
            colors = itemColors,
            modifier = itemPadding,
        )
        NavigationDrawerItem(
            label = { Text("Phòng nhóm") },
            icon = { Icon(rememberVectorPainter(NcIcons.People), null) },
            selected = false,
            onClick = onSpaces,
            colors = itemColors,
            modifier = itemPadding,
        )
        NavigationDrawerItem(
            label = { Text("Thùng rác") },
            icon = { Icon(Icons.Filled.Delete, null) },
            selected = false,
            onClick = onTrash,
            colors = itemColors,
            modifier = itemPadding,
        )

        HorizontalDivider(Modifier.padding(horizontal = 28.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

        Row(
            Modifier
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(28.dp))
                .clickable { expanded = !expanded }
                .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.KeyboardArrowDown, if (expanded) "Thu gọn thư mục" else "Mở rộng thư mục",
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.rotate(arrow))
            Spacer(Modifier.width(12.dp))
            Text("Thư mục", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("${folders.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onClick = onNewFolder) {
                Icon(rememberVectorPainter(NcIcons.FolderAdd), "Thư mục mới", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
        }
        AnimatedVisibility(expanded) {
            Column {
                if (folders.isEmpty()) {
                    Text(
                        "Chưa có thư mục. Bấm + để tạo thư mục cho từng môn học.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
                    )
                }
                folders.forEach { folder ->
                    NavigationDrawerItem(
                        label = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        icon = { FolderIcon(folder.color) },
                        badge = { Text("${folder.count}", style = MaterialTheme.typography.labelMedium) },
                        selected = selected == folder.id,
                        onClick = { onFolder(folder.id) },
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = folderTone(folder.color).container,
                            selectedTextColor = folderTone(folder.color).content,
                            unselectedContainerColor = Color.Transparent,
                        ),
                        modifier = itemPadding,
                    )
                }
                TextButton(onClick = onManage, modifier = Modifier.padding(start = 20.dp, top = 4.dp)) {
                    Text("Quản lý thư mục")
                }
            }
        }

    }
        // Dòng tài khoản ghim ở đáy: chưa đăng nhập thì mời đăng nhập, đã đăng nhập thì chào theo tên.
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onAccount)
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.AccountCircle, null, tint = if (name == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (name == null) "Đăng nhập" else "Xin chào, $name",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (name == null) "Để đồng bộ ghi chú giữa các máy" else "Tài khoản",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun NoteCardItem(
    note: NoteEntity,
    compact: Boolean,
    folderOf: Map<String, Folder>,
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

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun NoteCard(
    note: NoteEntity,
    compact: Boolean,
    folder: Folder?,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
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
                            Icon(Icons.Filled.Notifications, contentDescription = "Có nhắc ôn tập", tint = MaterialTheme.colorScheme.primary,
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

@Composable
private fun NotesEmptyState(searching: Boolean, folder: String?, onNew: () -> Unit) {
    EmptyState(
        icon = when {
            searching -> rememberSearchIcon()
            folder != null -> rememberVectorPainter(NcIcons.FolderOpen)
            else -> rememberVectorPainter(NcIcons.Notes)
        },
        title = when {
            searching -> "Không tìm thấy ghi chú phù hợp"
            folder != null -> "Thư mục \"$folder\" đang trống"
            else -> "Bắt đầu ghi chú đầu tiên"
        },
        body = when {
            searching -> "Thử từ khóa khác hoặc chọn \"Tất cả\"."
            folder != null -> "Ghi chú mới tạo ở đây sẽ nằm sẵn trong thư mục này."
            else -> "Viết Markdown, chèn công thức toán, chụp ảnh bảng và đặt lịch ôn tập. " +
                "Nhấn giữ một ghi chú để ghim, chuyển thư mục hoặc xóa."
        },
        action = if (searching) null else {
            {
                FilledTonalButton(onClick = onNew) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.sm))
                    Text("Tạo ghi chú")
                }
            }
        },
    )
}

@Composable
private fun rememberSearchIcon() = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Filled.Search)

// ---------- Preview ----------
@ThemePreviews
@Composable
private fun NoteCardGridPreview() = PreviewSurface {
    val folders = PreviewData.folders.associateBy { it.id }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        PreviewData.notes.take(2).forEach { note ->
            Box(Modifier.weight(1f)) {
                NoteCard(note, compact = true, folder = note.folderId?.let(folders::get),
                    onClick = {}, onTogglePin = {}, onMove = {}, onDelete = {})
            }
        }
    }
}

@ThemePreviews
@Composable
private fun NoteCardListPreview() = PreviewSurface {
    val folders = PreviewData.folders.associateBy { it.id }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        PreviewData.notes.forEach { note ->
            NoteCard(note, compact = false, folder = note.folderId?.let(folders::get),
                onClick = {}, onTogglePin = {}, onMove = {}, onDelete = {})
        }
    }
}

@Preview(name = "Tìm kiếm + lọc thư mục", showBackground = true, backgroundColor = 0xFFF8FAFC, widthDp = 412)
@Composable
private fun SearchAndFiltersPreview() = PreviewSurface(padding = 0.dp) {
    Column {
        SearchField(query = "", onChange = {})
        SearchField(query = "tích phân", onChange = {})
        Row(Modifier.padding(horizontal = Spacing.lg), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            FolderFilterChip("Tất cả", null, selected = false) {}
            FolderFilterChip(PreviewData.folders[0].name, PreviewData.folders[0].color, selected = true) {}
            FolderFilterChip(PreviewData.folders[1].name, PreviewData.folders[1].color, selected = false) {}
        }
    }
}

@Preview(name = "Ngăn kéo", showBackground = true, widthDp = 280, heightDp = 720)
@Composable
private fun DrawerPreview() = PreviewSurface(padding = 0.dp) {
    DrawerContent(
        email = PreviewData.user.email, name = PreviewData.user.name, total = 16, sharedCount = 2,
        folders = PreviewData.folders, selected = "f1",
        onAll = {}, onShared = {}, onFolder = {}, onNewFolder = {}, onManage = {}, onTrash = {}, onAccount = {},
    )
}

@Preview(name = "Danh sách trống", showBackground = true, backgroundColor = 0xFFF8FAFC, widthDp = 360, heightDp = 480)
@Composable
private fun NotesEmptyPreview() = PreviewSurface(padding = 0.dp) {
    NotesEmptyState(searching = false, folder = null, onNew = {})
}

@Preview(name = "Không tìm thấy", showBackground = true, backgroundColor = 0xFFF8FAFC, widthDp = 360, heightDp = 400)
@Composable
private fun NotesSearchEmptyPreview() = PreviewSurface(padding = 0.dp) {
    NotesEmptyState(searching = true, folder = null, onNew = {})
}
