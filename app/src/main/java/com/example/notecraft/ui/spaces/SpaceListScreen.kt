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

@Composable
private fun ActiveSessionHeroCard(
    space: SpaceSummary,
    session: OpenSession,
    onContinue: () -> Unit,
) {
    val accent = spaceAccentColor(space.id)
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onContinue),
    ) {
        Column(
            Modifier.padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                Text(
                    space.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(
                    text = "Đang mở",
                    containerColor = Color(0xFF16A34A).copy(alpha = 0.14f),
                    contentColor = Color(0xFF15803D),
                )
            }
            Text(
                session.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "${space.memberCount} thành viên trong phòng",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = onContinue,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Tiếp tục ghi bài", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SpaceCard(space: SpaceSummary, onClick: () -> Unit, onCopyCode: () -> Unit) {
    val openCount = space.openSessions.orEmpty().size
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
                .padding(Spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.Top,
        ) {
            InitialAvatar(name = space.name, seed = space.id, size = 44.dp)
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        space.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (space.myRole == "host") {
                        StatusPill(
                            text = "Chủ phòng",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                if (space.description.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        space.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    buildString {
                        append("${space.memberCount} thành viên · ${space.sessionCount} buổi")
                        space.updatedAt?.let { append(" · ${NoteText.formatTime(it)}") }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (openCount > 0) {
                        StatusPill(
                            text = "$openCount buổi đang mở",
                            containerColor = Color(0xFF16A34A).copy(alpha = 0.14f),
                            contentColor = Color(0xFF15803D),
                        )
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.extraSmall,
                        onClick = onCopyCode,
                    ) {
                        Text(
                            "Mã: ${space.joinCode}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateSpaceDialog(
    onDismiss: () -> Unit,
    onSubmit: suspend (name: String, description: String) -> String?,
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Tạo phòng mới") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("Tên phòng") },
                    placeholder = { Text("VD: NT118 - Nhóm 1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Mô tả (tùy chọn)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && name.isNotBlank(),
                onClick = {
                    scope.launch {
                        saving = true
                        try {
                            error = onSubmit(name, description)
                        } finally {
                            saving = false
                        }
                    }
                },
            ) { Text(if (saving) "Đang tạo…" else "Tạo phòng") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("Hủy") } },
    )
}

@Composable
private fun JoinSpaceDialog(
    onDismiss: () -> Unit,
    onSubmit: suspend (code: String) -> String?,
) {
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Vào phòng bằng mã") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { raw ->
                        val extracted = if (raw.length > 12) {
                            Regex("""\b([A-HJ-NP-Z2-9]{6})\b""", RegexOption.IGNORE_CASE)
                                .find(raw)?.groupValues?.get(1)
                        } else null
                        code = (extracted ?: raw.filter { it.isLetterOrDigit() }).uppercase().take(12)
                        error = null
                    },
                    label = { Text("Mã phòng (6 ký tự, có thể dán cả tin mời)") },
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
                        error = onSubmit(code)
                        saving = false
                    }
                },
            ) { Text("Tham gia") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
    )
}

internal fun copyJoinCode(context: Context, code: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("NoteCraft join code", code))
}

internal fun shareSpaceInvite(context: Context, spaceName: String, code: String) {
    copyJoinCode(context, code)
    val message = buildString {
        appendLine("Mời bạn tham gia phòng học/họp \"$spaceName\" trên NoteCraft!")
        appendLine("• Mã phòng: $code")
        append("• Cách vào: Mở NoteCraft → Phòng nhóm → Vào bằng mã")
    }
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Mã phòng NoteCraft: $code")
        putExtra(Intent.EXTRA_TEXT, message)
    }
    runCatching {
        context.startActivity(Intent.createChooser(sendIntent, "Mời bạn vào phòng"))
    }
}

@Composable
private fun FirstTimeSpaceGuideCard(onDismiss: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    IconLabel(
                        com.example.notecraft.ui.components.NcIcons.Info,
                        "Học & họp nhóm trong 3 bước",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                TextButton(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text("Đã hiểu", maxLines = 1)
                }
            }
            Text(
                "1. Vào buổi đang mở và ghi bài như trong sổ cá nhân (mặc định Riêng tư).\n" +
                    "2. Muốn góp ý thì đổi sang Chỉ góp tổng hợp hoặc Chia sẻ phòng.\n" +
                    "3. Cuối buổi mở tab Tổng hợp, bấm \"Tôi đã bỏ sót gì?\" để bù phần thiếu.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

internal fun friendlyError(e: Exception): String = when (e) {
    is AiException -> e.message ?: "Có lỗi xảy ra."
    else -> e.message ?: "Không kết nối được máy chủ."
}
