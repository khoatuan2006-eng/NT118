package com.example.notecraft.ui.spaces

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.notecraft.R
import com.example.notecraft.data.remote.AiException
import com.example.notecraft.data.remote.SpaceSummary
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.components.EmptyState
import com.example.notecraft.ui.components.LoadingState
import com.example.notecraft.ui.theme.Spacing
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpaceListScreen(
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
    var showCreate by remember { mutableStateOf(false) }
    var showJoin by remember { mutableStateOf(false) }

    fun reload() {
        if (!repo.isSignedIn) return
        scope.launch {
            loading = true
            try {
                spaces = repo.listSpaces()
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
                title = { Text("Phòng nhóm", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    if (repo.isSignedIn) {
                        IconButton(onClick = ::reload, enabled = !loading) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Làm mới")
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
                    icon = painterResource(R.drawable.ic_people),
                    title = "Đăng nhập để dùng Phòng nhóm",
                    body = "Tạo phòng học, nhóm đồ án hoặc phòng họp và mời mọi người vào bằng mã 6 ký tự.",
                    action = { Button(onClick = onLogin) { Text("Đăng nhập") } },
                )
                return@Column
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Button(onClick = { showCreate = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Tạo phòng")
                }
                OutlinedButton(onClick = { showJoin = true }, modifier = Modifier.weight(1f)) {
                    Text("Vào bằng mã")
                }
            }

            when {
                loading && spaces.isEmpty() -> LoadingState("Đang tải danh sách phòng")
                spaces.isEmpty() -> EmptyState(
                    icon = painterResource(R.drawable.ic_people),
                    title = "Chưa có phòng nào",
                    body = "Tạo phòng cho lớp học hoặc dự án của bạn, hoặc nhập mã 6 ký tự từ bạn cùng nhóm.",
                    action = {
                        FilledTonalButton(onClick = { showCreate = true }) { Text("Tạo phòng đầu tiên") }
                    },
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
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
                    showCreate = false
                    spaces = listOf(created) + spaces
                    onOpenSpace(created.id)
                    null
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
                    showJoin = false
                    reload()
                    onOpenSpace(joined.id)
                    null
                } catch (e: Exception) {
                    friendlyError(e)
                }
            },
        )
    }
}

@Composable
private fun SpaceCard(space: SpaceSummary, onClick: () -> Unit, onCopyCode: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(Spacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    space.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (space.myRole == "host") {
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
                }
            }
            if (space.description.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    space.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "${space.memberCount} thành viên · ${space.sessionCount} buổi",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.extraSmall,
                    onClick = onCopyCode,
                ) {
                    Text(
                        "Mã: ${space.joinCode}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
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
        onDismissRequest = onDismiss,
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
                enabled = !saving,
                onClick = {
                    scope.launch {
                        saving = true
                        error = onSubmit(name, description)
                        saving = false
                    }
                },
            ) { Text("Tạo phòng") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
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
                    onValueChange = { code = it.uppercase().take(12); error = null },
                    label = { Text("Mã phòng (6 ký tự)") },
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

internal fun friendlyError(e: Exception): String = when (e) {
    is AiException -> e.message ?: "Có lỗi xảy ra."
    else -> e.message ?: "Không kết nối được máy chủ."
}
