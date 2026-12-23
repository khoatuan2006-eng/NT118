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
    onOpenSpace: (String) -> Unit = {},
    pendingFolderId: String? = null,
    onFolderConsumed: () -> Unit = {},
) {
    val container = appContainer()
    val vm: NoteListViewModel = viewModel(factory = viewModelFactory { initializer { NoteListViewModel(container) } })
    val loadedNotes by vm.notes.collectAsStateWithLifecycle()
    val notes = loadedNotes.orEmpty()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val spaceLinksByFolder by vm.spaceLinksByFolder.collectAsStateWithLifecycle()
    val noteRooms by vm.noteRooms.collectAsStateWithLifecycle()
    val total by vm.total.collectAsStateWithLifecycle()
    val sharedCount by vm.sharedCount.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val category by vm.category.collectAsStateWithLifecycle()
    val user by vm.user.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()
    val firstSync by vm.firstSync.collectAsStateWithLifecycle()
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
    var choosingSpaces by remember {
        mutableStateOf<Pair<String, List<com.example.notecraft.data.local.SpaceFolderLinkEntity>>?>(null)
    }

    fun openLinkedSpaces(folderName: String, links: List<com.example.notecraft.data.local.SpaceFolderLinkEntity>) {
        if (links.size == 1) onOpenSpace(links[0].spaceId)
        else if (links.size > 1) choosingSpaces = folderName to links
    }

    LaunchedEffect(pendingFolderId) {
        if (!pendingFolderId.isNullOrBlank()) {
            showTrash = false
            showFolders = false
            vm.query.value = ""
            vm.category.value = pendingFolderId
            onFolderConsumed()
        }
    }

    if (showAsk) com.example.notecraft.ui.agent.AgentAskSheet(askVm, onClose = { showAsk = false }, onOpenNote = onOpenNote)
    androidx.compose.runtime.LaunchedEffect(askVm.message) {
        askVm.message?.let {
            // Agent xong lúc đang đóng bảng: cho mở lại ngay từ thông báo.
            val waiting = askVm.state !is com.example.notecraft.ui.editor.AgentUi.Idle
            val tapped = snackbar.showSnackbar(it, actionLabel = if (waiting) "Xem" else null, duration = androidx.compose.material3.SnackbarDuration.Long)
            if (tapped == androidx.compose.material3.SnackbarResult.ActionPerformed) showAsk = true
            askVm.message = null
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.import(context.contentResolver, uris)
    }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        vm.refreshNoteRooms()
        onPauseOrDispose {}
    }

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
            spaceLinksByFolder = spaceLinksByFolder,
            onOpenLinkedSpaces = { folder, links -> openLinkedSpaces(folder.name, links) },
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
                    spaceLinksByFolder = spaceLinksByFolder,
                    onOpenLinkedSpaces = { folder, links -> closeThen { openLinkedSpaces(folder.name, links) } },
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
                                        leadingIcon = { Icon(rememberVectorPainter(NcIcons.Agent), null) },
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
                com.example.notecraft.ui.WorkspaceTabs(false, onSpaces)
                SearchField(query, onChange = { vm.query.value = it })

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!user?.uid.isNullOrEmpty()) item(key = "ask-agent") {
                        com.example.notecraft.ui.agent.AskAgentChip(askVm.state) { showAsk = true }
                    }
                    if (folders.isNotEmpty()) {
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

                // Khi đang xem một thư mục có liên kết phòng: chạm tên phòng để mở thẳng phòng học đó.
                val currentSpaceLinks = current?.let { spaceLinksByFolder[it.id] }.orEmpty()
                if (current != null && currentSpaceLinks.isNotEmpty()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.AssistChip(
                            onClick = { openLinkedSpaces(current.name, currentSpaceLinks) },
                            leadingIcon = {
                                Icon(
                                    rememberVectorPainter(NcIcons.People),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = {
                                Text(
                                    if (currentSpaceLinks.size == 1) {
                                        val s = currentSpaceLinks[0]
                                        "Phòng: ${s.spaceName.ifBlank { "Mở phòng" }}" +
                                            if (s.memberCount > 0) " · ${s.memberCount} thành viên" else ""
                                    } else {
                                        "Đã liên kết ${currentSpaceLinks.size} phòng · Chạm để chọn"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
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
                    notes.isEmpty() && firstSync == null -> LoadingState("Đang tải ghi chú")
                    notes.isEmpty() -> NotesEmptyState(
                        searching = query.isNotBlank(),
                        folder = current?.name,
                        loading = firstSync == true && category == null,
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
                            NoteCardItem(note, compact = true, folderOf, noteRooms[note.id].orEmpty(), vm, snackbar, onOpenNote, scope) { moving = note }
                        }
                    }
                    else -> LazyColumn(
                        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        items(notes, key = { it.id }) { note ->
                            NoteCardItem(note, compact = false, folderOf, noteRooms[note.id].orEmpty(), vm, snackbar, onOpenNote, scope) { moving = note }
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
    choosingSpaces?.let { (folderName, links) ->
        com.example.notecraft.ui.spaces.SpaceChooserDialog(
            folderName = folderName,
            links = links,
            onDismiss = { choosingSpaces = null },
            onPick = { sid ->
                choosingSpaces = null
                onOpenSpace(sid)
            },
        )
    }
}
