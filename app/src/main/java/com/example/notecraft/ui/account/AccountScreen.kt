package com.example.notecraft.ui.account

import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import com.example.notecraft.ui.preview.PreviewData
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.example.notecraft.ui.theme.Spacing
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.notecraft.AppContainer
import com.example.notecraft.data.auth.AppUser
import com.example.notecraft.data.remote.ServerUser
import com.example.notecraft.data.remote.toAppUser
import com.example.notecraft.data.remote.ProfileName
import com.example.notecraft.data.sync.SyncState
import com.example.notecraft.ui.appContainer
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job

class AccountViewModel(private val container: AppContainer) : ViewModel() {
    val user = container.auth.user
    val syncState = container.sync.state
    fun pending(uid: String) = container.db.noteDao().pendingCount(uid)
    var profile by mutableStateOf<ServerUser?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var profileError by mutableStateOf<String?>(null)
        private set
    private var profileJob: Job? = null

    fun loadProfile(uid: String, newName: String? = null, onSaved: () -> Unit = {}) {
        profileJob?.cancel()
        profileJob = viewModelScope.launch {
            saving = newName != null
            profileError = null
            try {
                val result = container.client.connect(uid).data { api, token ->
                    if (newName == null) api.profile(token) else api.rename(token, ProfileName(newName))
                }
                check(result.uid == uid)
                profile = result
                container.auth.updateUser(result.toAppUser())
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (newName != null) profileError = e.message ?: "Chưa lưu được tên."
            } finally {
                if (kotlinx.coroutines.currentCoroutineContext()[Job]?.isActive == true) saving = false
            }
        }
    }

    fun syncNow() = viewModelScope.launch {
        runCatching { container.sync.sync() }   // lỗi đã được ghi vào syncState
    }

    fun signOut(onDone: () -> Unit) = viewModelScope.launch {
        container.signOut()
        onDone()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(onBack: () -> Unit, onLogin: () -> Unit, onSignedOut: () -> Unit) {
    val container = appContainer()
    val vm: AccountViewModel = viewModel(factory = viewModelFactory { initializer { AccountViewModel(container) } })
    val user by vm.user.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("Tài khoản", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val current = user
            if (current == null) {
                InfoCard(
                    title = "Chế độ không tài khoản",
                    body = "Ghi chú chỉ lưu trên máy này. Đăng nhập để sao lưu và dùng trên nhiều máy.",
                )
                Button(
                    onClick = onLogin,
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                ) {
                    Text("Đăng nhập với Google", fontWeight = FontWeight.SemiBold)
                }
            } else {
                val pending by remember(current.uid) { vm.pending(current.uid) }.collectAsStateWithLifecycle(0)
                LaunchedEffect(current.uid) { vm.loadProfile(current.uid) }
                val name = vm.profile?.takeIf { it.uid == current.uid }?.displayName ?: current.name
                var editing by remember(current.uid) { mutableStateOf(false) }
                if (editing) {
                    var value by remember { mutableStateOf(name.orEmpty()) }
                    AlertDialog(
                        onDismissRequest = { if (!vm.saving) editing = false },
                        title = { Text("Tên hiển thị trong NoteCraft") },
                        text = {
                            Column {
                                OutlinedTextField(value, { value = it.take(100) }, singleLine = true, enabled = !vm.saving)
                                vm.profileError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            }
                        },
                        confirmButton = {
                            TextButton(
                                enabled = !vm.saving && value.isNotBlank(),
                                onClick = { vm.loadProfile(current.uid, value.trim()) { editing = false } },
                            ) { Text(if (vm.saving) "Đang lưu…" else "Lưu") }
                        },
                        dismissButton = {
                            TextButton(onClick = { editing = false }, enabled = !vm.saving) { Text("Hủy") }
                        },
                    )
                }
                val providers = vm.profile?.takeIf { it.uid == current.uid }?.providers
                SignedInContent(current.copy(name = name), providers, pending, sync, vm::syncNow, { editing = true }) {
                    vm.signOut(onSignedOut)
                }
            }
        }
    }
}

@Composable
private fun SignedInContent(
    profile: AppUser,
    providers: List<String>?,
    pending: Int,
    sync: SyncState,
    onSync: () -> Unit,
    onEditName: () -> Unit,
    onSignOut: () -> Unit,
) {
    val name = profile.name
    val email = profile.email
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(56.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        (name ?: email ?: "?").take(1).uppercase(),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(name ?: "Người dùng", style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    email?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    profile.createdAt?.let {
                        Text("Tham gia ${NoteText.formatTime(it)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    profile.lastLogin?.let {
                        Text("Đăng nhập gần nhất ${NoteText.formatTime(it)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    signInMethods(providers)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = onEditName) { Text("Đổi tên hiển thị") }
                }
            }
        }

        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val photos = sync.photos
                Text("Đồng bộ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                SyncRow("Ghi chú", when {
                    sync.running && !sync.syncingPhotos -> "Đang đồng bộ…"
                    pending > 0 -> "$pending ghi chú chờ đồng bộ"
                    sync.error != null -> "Chưa đồng bộ được"
                    sync.lastSyncAt > 0 -> "Lần cuối ${NoteText.formatTime(sync.lastSyncAt)}"
                    else -> "Chưa đồng bộ lần nào"
                }, sync.error)
                SyncRow("Ảnh", when {
                    sync.syncingPhotos -> "Đang kiểm tra…"
                    photos == null || (photos.total == 0 && photos.issue != null) -> "Chưa kiểm tra"
                    photos.total == 0 -> "Chưa có ảnh"
                    else -> "Đã đồng bộ ${photos.synced}/${photos.total} ảnh"
                }, photos?.issue)
                val audio = sync.audio
                SyncRow("Ghi âm", when {
                    sync.syncingPhotos -> "Đang kiểm tra…"
                    audio == null || (audio.total == 0 && audio.issue != null) -> "Chưa kiểm tra"
                    audio.total == 0 -> "Chưa có bản ghi âm"
                    else -> "Đã đồng bộ ${audio.synced}/${audio.total} bản ghi"
                }, audio?.issue)
                Button(
                    onClick = onSync,
                    enabled = !sync.running,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                ) {
                    if (sync.running) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = null)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (sync.running) "Đang đồng bộ…" else "Đồng bộ ngay")
                }
            }
        }

        // Đăng xuất là hành động khó hoàn tác (phải đăng nhập lại): màu error + hộp thoại xác nhận.
        var confirm by remember { mutableStateOf(false) }
        OutlinedButton(
            onClick = { confirm = true },
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.sm))
            Text("Đăng xuất", fontWeight = FontWeight.Medium)
        }
        if (confirm) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text("Đăng xuất khỏi NoteCraft?") },
                text = {
                    Text(
                        if (pending > 0) "Còn $pending ghi chú chưa đồng bộ lên máy chủ. Chúng vẫn nằm trên máy này " +
                            "và sẽ được đồng bộ khi bạn đăng nhập lại."
                        else "Ghi chú đã đồng bộ. Đăng nhập lại bất cứ lúc nào để tiếp tục."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { confirm = false; onSignOut() },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("Đăng xuất") }
                },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text("Hủy") } },
            )
        }
    }
}

@Composable
private fun SyncRow(label: String, status: String, issue: String?) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.End, modifier = Modifier.weight(1f, fill = false))
        }
        issue?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.height(4.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f))
        }
    }
}

// ---------- Preview ----------
@ThemePreviews
@Composable
private fun SignedInPreview() = PreviewSurface {
    SignedInContent(PreviewData.user, providers = listOf("email", "google"), pending = 2, sync = PreviewData.syncOk,
        onSync = {}, onEditName = {}, onSignOut = {})
}

@Preview(name = "Đồng bộ lỗi", showBackground = true, backgroundColor = 0xFFFFFFFF, widthDp = 360)
@Composable
private fun SignedInErrorPreview() = PreviewSurface {
    SignedInContent(PreviewData.user, providers = null, pending = 5, sync = PreviewData.syncError,
        onSync = {}, onEditName = {}, onSignOut = {})
}

@Preview(name = "Chưa đăng nhập", showBackground = true, backgroundColor = 0xFFFFFFFF, widthDp = 360)
@Composable
private fun GuestInfoPreview() = PreviewSurface {
    InfoCard(
        title = "Chế độ không tài khoản",
        body = "Ghi chú chỉ lưu trên máy này. Đăng nhập để sao lưu và dùng trên nhiều máy.",
    )
}

/** ["email", "google"] → "Đăng nhập bằng: Google · Email". null khi máy chủ không gửi. */
internal fun signInMethods(providers: List<String>?): String? {
    val labels = listOf("google" to "Google", "email" to "Email")
        .filter { (key, _) -> providers.orEmpty().contains(key) }
        .map { it.second }
    return labels.takeIf { it.isNotEmpty() }?.joinToString(" · ", prefix = "Đăng nhập bằng: ")
}
