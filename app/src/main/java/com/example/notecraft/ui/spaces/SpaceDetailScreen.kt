package com.example.notecraft.ui.spaces

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.notecraft.R
import com.example.notecraft.data.remote.SessionSummary
import com.example.notecraft.data.remote.SpaceDetailResponse
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.components.EmptyState
import com.example.notecraft.ui.components.LoadingState
import com.example.notecraft.ui.theme.Spacing
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpaceDetailScreen(
    spaceId: String,
    onBack: () -> Unit,
    onOpenSession: (String) -> Unit,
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
    var confirmLeave by remember { mutableStateOf(false) }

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
                    Column {
                        Text(
                            current?.space?.name ?: "Phòng nhóm",
                            style = MaterialTheme.typography.titleLarge,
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
                },
                actions = {
                    IconButton(onClick = { showMembers = true }, enabled = current != null) {
                        Icon(painterResource(R.drawable.ic_people), contentDescription = "Thành viên")
                    }
                    IconButton(onClick = ::reload, enabled = !loading) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Làm mới")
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
                    icon = painterResource(R.drawable.ic_people),
                    title = "Không tải được phòng",
                    body = "Kiểm tra kết nối mạng hoặc bạn không còn trong phòng này.",
                    action = { FilledTonalButton(onClick = ::reload) { Text("Thử lại") } },
                )
                else -> {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = MaterialTheme.shapes.small,
                            onClick = {
                                copyJoinCode(context, current.space.joinCode)
                                scope.launch { snackbar.showSnackbar("Đã sao chép mã ${current.space.joinCode}") }
                            },
                        ) {
                            Text(
                                "Mã mời: ${current.space.joinCode}  (chạm để copy)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                        TextButton(onClick = { confirmLeave = true }) {
                            Text("Rời phòng", color = MaterialTheme.colorScheme.error)
                        }
                    }

                    if (current.sessions.isEmpty()) {
                        EmptyState(
                            icon = painterResource(R.drawable.ic_notes_all),
                            title = "Chưa có buổi học / cuộc họp",
                            body = "Tạo buổi mới để cả nhóm thả thẻ ghi chú, ảnh chụp bảng và tổng hợp cuối buổi.",
                            action = {
                                FilledTonalButton(onClick = { showCreateSession = true }) {
                                    Text("Tạo buổi đầu tiên")
                                }
                            },
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = Spacing.lg,
                                end = Spacing.lg,
                                top = Spacing.sm,
                                bottom = 96.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(Spacing.md),
                        ) {
                            items(current.sessions, key = { it.id }) { session ->
                                SessionCard(session = session, onClick = { onOpenSession(session.id) })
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
                Text("Thành viên (${current.members.size})", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(Spacing.sm))
                current.members.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                m.displayName?.takeIf(String::isNotBlank) ?: m.email ?: "Thành viên",
                                style = MaterialTheme.typography.bodyLarge,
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
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = MaterialTheme.shapes.extraSmall,
                            ) {
                                Text(
                                    "Chủ phòng",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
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
                                Icon(Icons.Filled.Close, contentDescription = "Mời rời phòng")
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                Spacer(Modifier.height(Spacing.lg))
            }
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Rời khỏi phòng?") },
            text = { Text("Bạn sẽ không còn xem được các buổi và thẻ ghi chú trong phòng này. Những bài bạn đã Fork về sổ riêng vẫn được giữ nguyên.") },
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
}

@Composable
private fun SessionCard(session: SessionSummary, onClick: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(Spacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    session.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (session.hasMaster) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.extraSmall,
                    ) {
                        Text(
                            "Có bản chốt",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "${session.postCount} thẻ ghi chú" + (session.updatedAt?.let { " · ${NoteText.formatTime(it)}" } ?: ""),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                    label = { Text("Tên buổi học / cuộc họp") },
                    placeholder = { Text("VD: Buổi 5 - Đồng bộ Offline") },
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
