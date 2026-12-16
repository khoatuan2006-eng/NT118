package com.example.notecraft.ui.notes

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
import com.example.notecraft.ui.theme.Amber
import com.example.notecraft.ui.theme.Indigo50
import com.example.notecraft.ui.theme.Indigo600
import com.example.notecraft.ui.theme.Indigo900
import com.example.notecraft.ui.theme.PureWhite
import com.example.notecraft.ui.theme.Slate100
import com.example.notecraft.ui.theme.Slate200
import com.example.notecraft.ui.theme.Slate50
import com.example.notecraft.ui.theme.Slate500
import com.example.notecraft.ui.theme.Slate900
import com.example.notecraft.ui.theme.folderTone
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteListScreen(
    onOpenNote: (String) -> Unit,
    onNewNote: (folder: String?) -> Unit,
    onAccount: () -> Unit,
    onChat: () -> Unit,
) {
    val container = appContainer()
    val vm: NoteListViewModel = viewModel(factory = viewModelFactory { initializer { NoteListViewModel(container) } })
    val loadedNotes by vm.notes.collectAsStateWithLifecycle()
    val notes = loadedNotes.orEmpty()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val total by vm.total.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val category by vm.category.collectAsStateWithLifecycle()
    val user by vm.user.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    var menuOpen by remember { mutableStateOf(false) }
    var isGrid by rememberSaveable { mutableStateOf(true) }
    var showTrash by rememberSaveable { mutableStateOf(false) }
    var showFolders by rememberSaveable { mutableStateOf(false) }
    var creatingFolder by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<NoteEntity?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.import(context.contentResolver, uris)
    }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    // Thư mục đang xem bị xóa/đổi tên ở máy khác thì quay về "Tất cả ghi chú".
    LaunchedEffect(folders) {
        val current = category
        if (current != null && folders.isNotEmpty() && folders.none { it.name == current }) vm.category.value = null
    }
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
            onEdit = { folder, name, color -> folderError(vm.editFolder(folder.name, name, color)) },
            onDelete = { vm.deleteFolder(it.name) },
        )
        return
    }

    val colorOf = remember(folders) { folders.associate { it.name to it.color } }
    val current = folders.firstOrNull { it.name == category }
    val closeThen = { action: () -> Unit -> scope.launch { drawer.close() }; action() }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            // Ngăn kéo hẹp (~3/4 màn hình) để vẫn thấy danh sách phía sau.
            ModalDrawerSheet(
                drawerContainerColor = Slate50,
                drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                modifier = Modifier.width(280.dp),
            ) {
                DrawerContent(
                    email = user?.email,
                    name = user?.let { it.name?.takeIf(String::isNotBlank) ?: it.email?.substringBefore('@') },
                    total = total,
                    folders = folders,
                    selected = category,
                    onAll = { closeThen { vm.category.value = null } },
                    onFolder = { name -> closeThen { vm.category.value = name } },
                    onNewFolder = { closeThen { creatingFolder = true } },
                    onManage = { closeThen { showFolders = true } },
                    onTrash = { closeThen { showTrash = true } },
                    onAccount = { closeThen(onAccount) },
                )
            }
        },
    ) {
        Scaffold(
            containerColor = Slate50,
            topBar = {
                Column {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Slate50),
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
                                        category ?: "Tất cả ghi chú",
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    (if (loadedNotes == null) "" else "${notes.size} ghi chú · ") + (user?.email ?: "Lưu trên máy"),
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
                                Icon(
                                    painterResource(if (isGrid) R.drawable.ic_view_list else R.drawable.ic_view_grid),
                                    contentDescription = if (isGrid) "Xem dạng danh sách" else "Xem dạng lưới",
                                    tint = Slate500,
                                )
                            }
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = "Thêm")
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = PureWhite) {
                                    DropdownMenuItem(
                                        text = { Text("Nhập file .md") },
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_upload_file), null) },
                                        onClick = {
                                            menuOpen = false
                                            importLauncher.launch(arrayOf("text/*", "application/octet-stream"))
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Quản lý thư mục") },
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_folder), null) },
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
                    if (sync.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = { onNewNote(category) },
                    shape = RoundedCornerShape(16.dp),
                    containerColor = Indigo600,
                    contentColor = PureWhite,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Ghi chú mới", fontWeight = FontWeight.SemiBold) },
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                SearchField(query, onChange = { vm.query.value = it })

                if (folders.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            FolderFilterChip("Tất cả", null, selected = category == null) { vm.category.value = null }
                        }
                        items(folders, key = { it.name }) { folder ->
                            FolderFilterChip(folder.name, folder.color, selected = category == folder.name) {
                                vm.category.value = if (category == folder.name) null else folder.name
                            }
                        }
                    }
                }

                when {
                    loadedNotes == null -> Unit
                    notes.isEmpty() -> EmptyState(
                        searching = query.isNotBlank(),
                        folder = category,
                        onNew = { onNewNote(category) },
                    )
                    isGrid -> LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(2),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalItemSpacing = 10.dp,
                    ) {
                        items(notes, key = { it.id }) { note ->
                            NoteCardItem(note, compact = true, colorOf, vm, snackbar, onOpenNote, scope) { moving = note }
                        }
                    }
                    else -> LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(notes, key = { it.id }) { note ->
                            NoteCardItem(note, compact = false, colorOf, vm, snackbar, onOpenNote, scope) { moving = note }
                        }
                    }
                }
            }
        }
    }

    if (creatingFolder) FolderDialog(
        initial = null,
        suggestedColor = folders.size % com.example.notecraft.ui.theme.FolderPalette.size,
        onDismiss = { creatingFolder = false },
        onSave = { name, color ->
            folderError(vm.createFolder(name, color)).also {
                if (it == null) { creatingFolder = false; vm.category.value = FolderRepository.clean(name) }
            }
        },
    )
    moving?.let { note ->
        FolderPickerSheet(
            folders = folders,
            current = note.category,
            onDismiss = { moving = null },
            onPick = { folder -> moving = null; vm.moveNote(note, folder) },
            onCreate = { name, color -> folderError(vm.createFolder(name, color)) },
        )
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text("Tìm ghi chú, công thức…", color = Slate500) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Slate500) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Filled.Clear, contentDescription = "Xóa tìm kiếm", tint = Slate500)
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Slate100,
            unfocusedContainerColor = Slate100,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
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
        shape = RoundedCornerShape(20.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = PureWhite,
            selectedContainerColor = tone?.container ?: Indigo50,
            selectedLabelColor = tone?.content ?: Indigo900,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true, selected = selected, borderColor = Slate200, selectedBorderColor = Color.Transparent,
        ),
    )
}

/** Ngăn kéo bên trái: tất cả ghi chú, thư mục (thu gọn được), thùng rác, tài khoản. */
@Composable
private fun DrawerContent(
    email: String?,
    name: String?,
    total: Int,
    folders: List<Folder>,
    selected: String?,
    onAll: () -> Unit,
    onFolder: (String) -> Unit,
    onNewFolder: () -> Unit,
    onManage: () -> Unit,
    onTrash: () -> Unit,
    onAccount: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    val arrow by animateFloatAsState(if (expanded) 0f else -90f, label = "folders-arrow")
    val itemColors = NavigationDrawerItemDefaults.colors(
        selectedContainerColor = Indigo50,
        selectedTextColor = Indigo900,
        selectedIconColor = Indigo600,
        unselectedContainerColor = Color.Transparent,
    )
    val itemPadding = Modifier.padding(horizontal = 12.dp)

    Column(Modifier.fillMaxSize()) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(start = 24.dp, end = 16.dp, top = 24.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = Indigo600, shape = RoundedCornerShape(12.dp)) {
                Icon(painterResource(R.drawable.ic_notification), null, tint = PureWhite, modifier = Modifier.padding(8.dp).size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("NoteCraft", style = MaterialTheme.typography.titleLarge, color = Slate900)
                Text(email ?: "Chưa đăng nhập · lưu trên máy", style = MaterialTheme.typography.bodySmall, color = Slate500,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        NavigationDrawerItem(
            label = { Text("Tất cả ghi chú") },
            icon = { Icon(painterResource(R.drawable.ic_notes_all), null) },
            badge = { Text("$total", style = MaterialTheme.typography.labelMedium) },
            selected = selected == null,
            onClick = onAll,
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

        HorizontalDivider(Modifier.padding(horizontal = 28.dp, vertical = 8.dp), color = Slate200)

        Row(
            Modifier
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(28.dp))
                .clickable { expanded = !expanded }
                .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.KeyboardArrowDown, if (expanded) "Thu gọn thư mục" else "Mở rộng thư mục",
                tint = Slate500, modifier = Modifier.rotate(arrow))
            Spacer(Modifier.width(12.dp))
            Text("Thư mục", style = MaterialTheme.typography.titleSmall, color = Slate500, modifier = Modifier.weight(1f))
            Text("${folders.size}", style = MaterialTheme.typography.labelMedium, color = Slate500)
            IconButton(onClick = onNewFolder) {
                Icon(painterResource(R.drawable.ic_folder_add), "Thư mục mới", tint = Indigo600, modifier = Modifier.size(20.dp))
            }
        }
        AnimatedVisibility(expanded) {
            Column {
                if (folders.isEmpty()) {
                    Text(
                        "Chưa có thư mục. Bấm + để tạo thư mục cho từng môn học.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate500,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
                    )
                }
                folders.forEach { folder ->
                    NavigationDrawerItem(
                        label = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        icon = { FolderIcon(folder.color) },
                        badge = { Text("${folder.count}", style = MaterialTheme.typography.labelMedium) },
                        selected = selected == folder.name,
                        onClick = { onFolder(folder.name) },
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
        HorizontalDivider(color = Slate200)
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onAccount)
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.AccountCircle, null, tint = if (name == null) Slate500 else Indigo600, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (name == null) "Đăng nhập" else "Xin chào, $name",
                    style = MaterialTheme.typography.titleMedium,
                    color = Slate900, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (name == null) "Để đồng bộ ghi chú giữa các máy" else "Tài khoản và đồng bộ",
                    style = MaterialTheme.typography.bodySmall, color = Slate500, maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun NoteCardItem(
    note: NoteEntity,
    compact: Boolean,
    colorOf: Map<String, Int>,
    vm: NoteListViewModel,
    snackbar: SnackbarHostState,
    onOpenNote: (String) -> Unit,
    scope: CoroutineScope,
    onMove: () -> Unit,
) {
    NoteCard(
        note = note,
        compact = compact,
        folderColor = colorOf[note.category] ?: FolderRepository.defaultColor(note.category),
        onClick = { onOpenNote(note.id) },
        onTogglePin = { vm.setPinned(note, !note.pinned) },
        onMove = onMove,
        onDelete = {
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
        },
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun NoteCard(
    note: NoteEntity,
    compact: Boolean,
    folderColor: Int,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onMove: () -> Unit,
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
                        Icon(Icons.Filled.Star, contentDescription = "Đã ghim", tint = Amber, modifier = Modifier.size(18.dp))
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
                    if (note.category.isNotBlank()) FolderTag(note.category, folderColor)
                    if (hasMath) {
                        Surface(color = Indigo50, shape = RoundedCornerShape(8.dp)) {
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
                            Icon(Icons.Filled.Notifications, contentDescription = "Có nhắc ôn tập", tint = Indigo600,
                                modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(NoteText.reviewLabel(it), style = MaterialTheme.typography.labelSmall, color = Indigo600)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(NoteText.formatTime(note.updatedAt), style = MaterialTheme.typography.labelSmall, color = Slate500)
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = PureWhite) {
            DropdownMenuItem(
                text = { Text(if (note.pinned) "Bỏ ghim" else "Ghim lên đầu") },
                leadingIcon = { Icon(Icons.Filled.Star, null) },
                onClick = { menuOpen = false; onTogglePin() },
            )
            DropdownMenuItem(
                text = { Text("Chuyển vào thư mục…") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_folder), null) },
                onClick = { menuOpen = false; onMove() },
            )
            DropdownMenuItem(
                text = { Text("Chuyển vào thùng rác") },
                leadingIcon = { Icon(Icons.Filled.Delete, null) },
                onClick = { menuOpen = false; onDelete() },
            )
        }
    }
}

@Composable
private fun EmptyState(searching: Boolean, folder: String?, onNew: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(color = Indigo50, shape = RoundedCornerShape(24.dp)) {
                Icon(
                    when {
                        searching -> rememberSearchIcon()
                        folder != null -> painterResource(R.drawable.ic_folder_open)
                        else -> painterResource(R.drawable.ic_notes_all)
                    },
                    contentDescription = null,
                    tint = Indigo600,
                    modifier = Modifier.padding(18.dp).size(32.dp),
                )
            }
            Text(
                when {
                    searching -> "Không tìm thấy ghi chú phù hợp"
                    folder != null -> "Thư mục \"$folder\" đang trống"
                    else -> "Bắt đầu ghi chú đầu tiên"
                },
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                when {
                    searching -> "Thử từ khóa khác hoặc chọn \"Tất cả\"."
                    folder != null -> "Ghi chú mới tạo ở đây sẽ nằm sẵn trong thư mục này."
                    else -> "Viết Markdown, chèn công thức toán, chụp ảnh bảng và đặt lịch ôn tập."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = Slate500,
                textAlign = TextAlign.Center,
            )
            if (!searching) {
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onNew) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Tạo ghi chú")
                }
            }
        }
    }
}

@Composable
private fun rememberSearchIcon() = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Filled.Search)
