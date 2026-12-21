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
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpaceListScreen(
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
    var loading by remember { mutableStateOf(repo.isSignedIn) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    var showJoin by remember { mutableStateOf(false) }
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
            try {
                spaces = repo.listSpaces().distinctBy { it.id }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                snackbar.showSnackbar(friendlyError(e))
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
                                    text = { Text("Vào phòng bằng mã") },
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
            if (!repo.isSignedIn) {
                EmptyState(
                    icon = rememberVectorPainter(NcIcons.People),
                    title = "Đăng nhập để dùng Phòng nhóm",
                    body = "Tạo phòng học, nhóm đồ án hoặc phòng họp và mời mọi người vào bằng mã 6 ký tự.",
                    action = { Button(onClick = onLogin) { Text("Đăng nhập") } },
                )
                return@Column
            }

            when {
                loading && spaces.isEmpty() -> LoadingState("Đang tải danh sách phòng")
                spaces.isEmpty() -> EmptyState(
                    icon = rememberVectorPainter(NcIcons.People),
                    title = "Chưa có phòng nào",
                    body = "Tạo phòng cho lớp học hoặc dự án của bạn, hoặc nhập mã 6 ký tự từ bạn cùng nhóm.",
                    action = {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            Button(onClick = { showCreate = true }) { Text("Tạo phòng") }
                            OutlinedButton(onClick = { showJoin = true }) { Text("Vào bằng mã") }
                        }
                    },
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(
                        start = Spacing.lg,
                        end = Spacing.lg,
                        top = Spacing.sm,
                        bottom = 32.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    val open = spaces
                        .flatMap { space -> space.openSessions.orEmpty().map { space to it } }
                        .distinctBy { it.second.id }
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
                    if (open.isNotEmpty()) {
                        item(key = "hdr-live") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 2.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF16A34A)),
                                )
                                Text(
                                    "Đang diễn ra",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        items(open, key = { "open-" + it.second.id }) { (space, session) ->
                            ActiveSessionHeroCard(
                                space = space,
                                session = session,
                                onContinue = { onOpenSession(session.id) },
                            )
                        }
                    }

                    item(key = "hdr-spaces") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = if (open.isNotEmpty()) Spacing.sm else 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "Phòng của tôi (${spaces.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            TextButton(onClick = { showJoin = true }) {
                                Text("Vào bằng mã")
                            }
                        }
                    }
                    items(spaces, key = { it.id }) { space ->
                        SpaceCard(
                            space = space,
                            onClick = { onOpenSpace(space.id) },
                            onCopyCode = {
                                copyJoinCode(context, space.joinCode)
                                scope.launch { snackbar.showSnackbar("Đã sao chép mã ${space.joinCode}") }
                            },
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
                    onOpenSpace(created.id)
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    friendlyError(e)
                }
            },
        )
    }

    if (showJoin) {
        JoinSpaceDialog(
            onDismiss = { showJoin = false },
            onSubmit = { code ->
                try {
                    val joined = repo.joinSpace(code)
                    spaces = (listOf(joined) + spaces).distinctBy { it.id }
                    showJoin = false
                    reload()
                    onOpenSpace(joined.id)
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    friendlyError(e)
                }
            },
        )
    }
}

internal fun friendlyError(e: Exception): String = when (e) {
    is AiException -> e.message ?: "Có lỗi xảy ra."
    else -> e.message ?: "Không kết nối được máy chủ."
}
