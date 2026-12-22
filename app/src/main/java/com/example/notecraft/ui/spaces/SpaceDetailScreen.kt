package com.example.notecraft.ui.spaces

import com.example.notecraft.ui.components.NcIcons
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.notecraft.R
import com.example.notecraft.data.remote.SessionSummary
import com.example.notecraft.data.remote.SpaceDetailResponse
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.components.EmptyState
import com.example.notecraft.ui.components.LoadingState
import com.example.notecraft.ui.notes.FolderIcon
import com.example.notecraft.ui.theme.Spacing
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpaceDetailScreen(
    spaceId: String,
    onBack: () -> Unit,
    onOpenSession: (String) -> Unit,
    onOpenFolder: (String) -> Unit = {},
) {
    val container = appContainer()
    val repo = container.spaces
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var detail by remember { mutableStateOf<SpaceDetailResponse?>(null) }
    var loading by remember { mutableStateOf(true) }
    var showCreateSession by remember { mutableStateOf(false) }
    var showMembers by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var showFolderLink by remember { mutableStateOf(false) }

    val folders by remember(repo.currentUid) {
        if (repo.isSignedIn) container.folders.observe(repo.currentUid) else flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val localFolderLink by remember(repo.currentUid, spaceId) {
        if (repo.isSignedIn) repo.observeFolderLinkForSpace(repo.currentUid, spaceId) else flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    val linkedFolder = remember(folders, localFolderLink, detail?.space?.linkedFolderId) {
        val fid = localFolderLink?.folderId ?: detail?.space?.linkedFolderId
        folders.firstOrNull { it.id == fid }
    }

    fun reload() {
        scope.launch {
            loading = true
            try {
                detail = repo.getSpace(spaceId)
            } catch (e: Exception) {
                snackbar.showSnackbar(friendlyError(e))
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(spaceId) { reload() }

    val current = detail
    val accent = spaceAccentColor(spaceId)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (current != null) {
                            InitialAvatar(name = current.space.name, seed = current.space.id, size = 32.dp)
                        }
                        Column {
                            Text(
                                current?.space?.name ?: "Phòng nhóm",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (current != null) {
                                Text(
                                    "${current.members.size} thành viên · ${current.sessions.size} buổi",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = ::reload, enabled = !loading) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Làm mới")
                    }
                    if (current != null) {
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Tùy chọn phòng")
                            }
                            DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (linkedFolder != null) "Đổi thư mục liên kết (${linkedFolder.name})"
                                            else "Liên kết thư mục cá nhân…",
                                        )
                                    },
                                    onClick = { showMoreMenu = false; showFolderLink = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("Xem thành viên (${current.members.size})") },
                                    onClick = { showMoreMenu = false; showMembers = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("Sao chép mã mời (${current.space.joinCode})") },
                                    onClick = {
                                        showMoreMenu = false
                                        copyJoinCode(context, current.space.joinCode)
                                        scope.launch { snackbar.showSnackbar("Đã sao chép mã ${current.space.joinCode}") }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Rời phòng", color = MaterialTheme.colorScheme.error) },
                                    onClick = { showMoreMenu = false; confirmLeave = true },
                                )
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (current != null && !current.space.isArchived && !current.space.isLocked) {
                ExtendedFloatingActionButton(
                    onClick = { showCreateSession = true },
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text("Buổi mới", fontWeight = FontWeight.SemiBold) },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            when {
                loading && current == null -> LoadingState("Đang tải phòng")
                current == null -> EmptyState(
                    icon = rememberVectorPainter(NcIcons.People),
                    title = "Không tải được phòng",
                    body = "Kiểm tra kết nối mạng hoặc bạn không còn trong phòng này.",
                    action = { FilledTonalButton(onClick = ::reload) { Text("Thử lại") } },
                )
                else -> {
                    // Thanh thành viên & mời bạn gọn gàng (không đặt nút Rời phòng màu đỏ ở mặt tiền)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable { showMembers = true }
                                .padding(vertical = 4.dp, horizontal = 2.dp),
                        ) {
                            AvatarStack(
                                items = current.members.map {
                                    (it.displayName?.takeIf(String::isNotBlank) ?: it.email ?: "?") to it.uid
                                },
                                maxVisible = 4,
                                size = 30.dp,
                            )
                            Text(
                                "${current.members.size} thành viên",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                shareSpaceInvite(context, current.space.name, current.space.joinCode)
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text("Mời bạn · ${current.space.joinCode}", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    // Dải liên kết Sổ cá nhân (Thư mục ↔ Phòng)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.lg, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (linkedFolder != null) {
                            androidx.compose.material3.AssistChip(
                                onClick = { onOpenFolder(linkedFolder.id) },
                                leadingIcon = { FolderIcon(linkedFolder.color, Modifier.size(16.dp)) },
                                label = {
                                    Text(
                                        "Sổ cá nhân: ${linkedFolder.name}",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                            TextButton(
                                onClick = { showFolderLink = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            ) {
                                Text("Đổi")
                            }
                        } else {
                            androidx.compose.material3.AssistChip(
                                onClick = { showFolderLink = true },
                                leadingIcon = { FolderIcon(null, Modifier.size(16.dp)) },
                                label = { Text("Liên kết thư mục cá nhân") },
                            )
                        }
                    }

                    if (current.sessions.isEmpty()) {
                        EmptyState(
                            icon = rememberVectorPainter(NcIcons.Notes),
                            title = "Chưa có buổi nào",
                            body = "Mỗi người ghi chép trong sổ cá nhân rồi chọn nội dung muốn chia sẻ với nhóm.",
                            action = {
                                FilledTonalButton(onClick = { showCreateSession = true }) {
                                    Text("Tạo buổi đầu tiên")
                                }
                            },
                        )
                    } else {
                        val (closedSessions, openSessions) = current.sessions.partition { it.isClosed }
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = Spacing.lg,
                                end = Spacing.lg,
                                top = Spacing.sm,
                                bottom = 96.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(Spacing.md),
                        ) {
                            if (openSessions.isNotEmpty()) {
                                item(key = "hdr-open") {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF16A34A)),
                                        )
                                        Text(
                                            "Đang diễn ra",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                items(openSessions, key = { it.id }) { session ->
                                    OpenSessionHeroCard(
                                        session = session,
                                        accent = accent,
                                        memberCount = current.members.size,
                                        onClick = { onOpenSession(session.id) },
                                    )
                                }
                            }

                            if (closedSessions.isNotEmpty()) {
                                item(key = "hdr-past") {
                                    Text(
                                        "Buổi trước (${closedSessions.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = if (openSessions.isNotEmpty()) Spacing.sm else 0.dp),
                                    )
                                }
                                items(closedSessions, key = { it.id }) { session ->
                                    PastSessionCard(
                                        session = session,
                                        onClick = { onOpenSession(session.id) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateSession) {
        CreateSessionDialog(
            onDismiss = { showCreateSession = false },
            onSubmit = { title ->
                try {
                    val created = repo.createSession(spaceId, title)
                    showCreateSession = false
                    reload()
                    onOpenSession(created.id)
                    null
                } catch (e: Exception) {
                    friendlyError(e)
                }
            },
        )
    }

    if (showMembers && current != null) {
        ModalBottomSheet(onDismissRequest = { showMembers = false }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm)) {
                Text("Thành viên (${current.members.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(Spacing.sm))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                ) {
                    items(current.members, key = { it.uid }) { m ->
                        val name = m.displayName?.takeIf(String::isNotBlank) ?: m.email ?: "Thành viên"
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            InitialAvatar(name = name, seed = m.uid, size = 36.dp)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!m.email.isNullOrBlank()) {
                                    Text(
                                        m.email,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (m.role == "host") {
                                StatusPill(
                                    text = "Chủ phòng",
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            } else if (current.myRole == "host") {
                                IconButton(onClick = {
                                    scope.launch {
                                        try {
                                            repo.removeMember(spaceId, m.uid)
                                            reload()
                                        } catch (e: Exception) {
                                            snackbar.showSnackbar(friendlyError(e))
                                        }
                                    }
                                }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Mời $name rời phòng")
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
                Spacer(Modifier.height(Spacing.lg))
            }
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Rời khỏi phòng?") },
            text = { Text("Bạn sẽ không còn xem được các buổi và ghi chú trong phòng này. Thư mục và ghi chú cá nhân của bạn vẫn được giữ nguyên.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    scope.launch {
                        try {
                            repo.removeMember(spaceId, "me")
                            onBack()
                        } catch (e: Exception) {
                            snackbar.showSnackbar(friendlyError(e))
                        }
                    }
                }) { Text("Rời phòng", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Hủy") } },
        )
    }

    if (showFolderLink && current != null) {
        SpaceFolderLinkDialog(
            spaceId = current.space.id,
            spaceName = current.space.name,
            memberCount = current.members.size,
            currentFolderId = linkedFolder?.id,
            isAfterJoin = false,
            onDismiss = { showFolderLink = false },
            onSaved = { fid ->
                detail = current.copy(space = current.space.copy(linkedFolderId = fid))
                showFolderLink = false
                scope.launch {
                    snackbar.showSnackbar(
                        if (fid == null) "Đã bỏ liên kết thư mục" else "Đã cập nhật thư mục liên kết",
                    )
                }
            },
        )
    }
}

@Composable
private fun OpenSessionHeroCard(
    session: SessionSummary,
    accent: Color,
    memberCount: Int,
    onClick: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(
            Modifier.padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    session.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (session.hasMaster) {
                    StatusPill(
                        text = "Có bản chung",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Text(
                "${session.postCount} chia sẻ · $memberCount thành viên" +
                    (session.updatedAt?.let { " · ${NoteText.formatTime(it)}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onClick,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (session.myNoteId != null) "Viết tiếp" else "Vào buổi")
            }
        }
    }
}

@Composable
private fun PastSessionCard(session: SessionSummary, onClick: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(
                        if (session.hasMaster) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = if (session.hasMaster) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    session.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "${session.postCount} chia sẻ" + (session.updatedAt?.let { " · ${NoteText.formatTime(it)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (session.hasMaster) {
                StatusPill(
                    text = "Bản chung",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            } else {
                StatusPill(
                    text = "Đã đóng",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CreateSessionDialog(
    onDismiss: () -> Unit,
    onSubmit: suspend (title: String) -> String?,
) {
    var title by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Buổi mới") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; error = null },
                    label = { Text("Tên buổi") },
                    placeholder = { Text("Ví dụ: Kế hoạch tuần, Chương 3") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    scope.launch {
                        saving = true
                        error = onSubmit(title)
                        saving = false
                    }
                },
            ) { Text("Tạo") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
    )
}
