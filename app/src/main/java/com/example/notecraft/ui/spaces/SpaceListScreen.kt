package com.example.notecraft.ui.spaces

import com.example.notecraft.ui.components.NcIcons
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.notecraft.R
import com.example.notecraft.data.remote.AiException
import com.example.notecraft.data.remote.OpenSession
import com.example.notecraft.data.remote.SpaceSummary
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.components.EmptyState
import com.example.notecraft.ui.components.LoadingState
import com.example.notecraft.ui.theme.Spacing
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpaceListScreen(
    inviteCode: String? = null,
    consumeInvite: () -> Unit = {},
    onOpenSession: (String) -> Unit,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onOpenSpace: (String) -> Unit,
) {
    val container = appContainer()
    val repo = container.spaces
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var spaces by remember { mutableStateOf<List<SpaceSummary>>(emptyList()) }
    var failure by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(repo.isSignedIn) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    var showJoin by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var inviteSpace by remember { mutableStateOf<SpaceSummary?>(null) }
    var folderPromptSpace by remember { mutableStateOf<SpaceSummary?>(null) }
    val folders by remember(repo.currentUid) {
        if (repo.isSignedIn) container.folders.observe(repo.currentUid) else flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val folderNames = remember(folders) { folders.associate { it.id to it.name } }
    val guidePrefs = remember(context) {
        context.applicationContext.getSharedPreferences("space_onboarding", Context.MODE_PRIVATE)
    }
    var showGuide by remember {
        mutableStateOf(!guidePrefs.getBoolean("dismissed_guide_v1", false))
    }

    fun reload() {
        if (!repo.isSignedIn) return
        scope.launch {
            loading = true
            failure = null
            try {
                spaces = repo.listSpaces().distinctBy { it.id }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = friendlyError(e)
                if (spaces.isNotEmpty()) snackbar.showSnackbar(friendlyError(e))
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(repo.isSignedIn) {
        if (repo.isSignedIn) reload()
    }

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
                    Text(
                        "Phòng nhóm",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                actions = {
                    if (repo.isSignedIn) {
                        IconButton(onClick = ::reload, enabled = !loading) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Làm mới")
                        }
                        Box {
                            IconButton(onClick = { showAddMenu = true }) {
                                Icon(Icons.Filled.Add, contentDescription = "Tạo hoặc tham gia phòng")
                            }
                            DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Tạo phòng mới") },
                                    onClick = { showAddMenu = false; showCreate = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("Quét QR hoặc nhập mã") },
                                    onClick = { showAddMenu = false; showJoin = true },
                                )
                            }
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            com.example.notecraft.ui.WorkspaceTabs(true, onBack)
            if (!repo.isSignedIn) {
                EmptyState(
                    icon = rememberVectorPainter(NcIcons.People),
                    title = "Đăng nhập để dùng Phòng nhóm",
                    body = "Tạo phòng để trao đổi ghi chú với nhóm. Mời mọi người bằng mã 6 ký tự.",
                    action = { Button(onClick = onLogin) { Text("Đăng nhập") } },
                )
                return@Column
            }

            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            when {
                loading && spaces.isEmpty() -> LoadingState("Đang tải danh sách phòng")
                spaces.isEmpty() && failure != null -> EmptyState(
                    icon = rememberVectorPainter(NcIcons.People),
                    title = "Không tải được phòng",
                    body = failure.orEmpty(),
                    action = { Button(onClick = ::reload) { Text("Thử lại") } },
                )
                spaces.isEmpty() -> EmptyState(
                    icon = rememberVectorPainter(NcIcons.People),
                    title = "Chưa có phòng nào",
                    body = "Tạo phòng cho lớp học hoặc dự án của bạn, hoặc nhập mã 6 ký tự từ bạn cùng nhóm.",
                    action = {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            Button(onClick = { showCreate = true }) { Text("Tạo phòng") }
                            OutlinedButton(onClick = { showJoin = true }) { Text("QR hoặc mã") }
                        }
                    },
                )
                else -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = Spacing.lg,
                        end = Spacing.lg,
                        top = Spacing.sm,
                        bottom = 32.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    if (showGuide) {
                        item(key = "first-time-guide") {
                            FirstTimeSpaceGuideCard(
                                onDismiss = {
                                    guidePrefs.edit().putBoolean("dismissed_guide_v1", true).apply()
                                    showGuide = false
                                },
                            )
                        }
                    }
                    item(key = "hdr-spaces") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "Phòng của tôi (${spaces.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            TextButton(onClick = { showJoin = true }) {
                                Text("QR hoặc mã")
                            }
                        }
                    }
                    items(spaces.sortedByDescending { !it.openSessions.isNullOrEmpty() }, key = { it.id }) { space ->
                        SpaceCard(
                            space = space,
                            onOpenSession = onOpenSession,
                            linkedFolderName = space.linkedFolderId?.let(folderNames::get),
                            onClick = { onOpenSpace(space.id) },
                            onInvite = { inviteSpace = space },
                        )
                    }
                }
            }
        }
    }

    if (showCreate) {
        CreateSpaceDialog(
            onDismiss = { showCreate = false },
            onSubmit = { name, desc ->
                try {
                    val created = repo.createSpace(name, desc)
                    spaces = (listOf(created) + spaces).distinctBy { it.id }
                    showCreate = false
                    folderPromptSpace = created
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    friendlyError(e)
                }
            },
        )
    }

    inviteSpace?.let { space ->
        InviteSheet(space = space, onDismiss = { inviteSpace = null })
    }
    if (showJoin || (inviteCode != null && repo.isSignedIn)) {
        InviteSheet(
            initialCode = inviteCode.orEmpty(),
            onDismiss = { showJoin = false; consumeInvite() },
            onSubmit = { code ->
                try {
                    val joined = repo.joinSpace(code)
                    spaces = (listOf(joined) + spaces).distinctBy { it.id }
                    showJoin = false
                    consumeInvite()
                    reload()
                    if (joined.linkedFolderId == null) {
                        folderPromptSpace = joined
                    } else {
                        onOpenSpace(joined.id)
                    }
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    friendlyError(e)
                }
            },
        )
    }

    folderPromptSpace?.let { promptSpace ->
        SpaceFolderLinkDialog(
            spaceId = promptSpace.id,
            spaceName = promptSpace.name,
            memberCount = promptSpace.memberCount,
            currentFolderId = promptSpace.linkedFolderId,
            isAfterJoin = true,
            onDismiss = {
                val id = promptSpace.id
                folderPromptSpace = null
                onOpenSpace(id)
            },
            onSaved = { fid ->
                val id = promptSpace.id
                spaces = spaces.map { if (it.id == id) it.copy(linkedFolderId = fid) else it }
                folderPromptSpace = null
                onOpenSpace(id)
            },
        )
    }
}

internal fun friendlyError(e: Exception): String = when (e) {
    is AiException -> e.message ?: "Có lỗi xảy ra."
    else -> e.message ?: "Không kết nối được máy chủ."
}
