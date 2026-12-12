package com.example.notecraft.ui.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.notecraft.AppContainer
import com.example.notecraft.data.sync.SyncState
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.theme.Indigo50
import com.example.notecraft.ui.theme.Indigo600
import com.example.notecraft.ui.theme.Indigo900
import com.example.notecraft.ui.theme.PureWhite
import com.example.notecraft.ui.theme.Slate200
import com.example.notecraft.ui.theme.Slate50
import com.example.notecraft.ui.theme.Slate500
import com.example.notecraft.ui.theme.Violet600
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.launch

class AccountViewModel(private val container: AppContainer) : ViewModel() {
    val user = container.auth.user
    val syncState = container.sync.state
    val firebaseReady get() = container.auth.firebaseReady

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
        containerColor = Slate50,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Slate50),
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val current = user
            if (current == null) {
                InfoCard(
                    title = "Chế độ không tài khoản",
                    body = "Ghi chú chỉ lưu trên máy này. Đăng nhập để sao lưu và dùng trên nhiều máy.",
                )
                if (!vm.firebaseReady) {
                    InfoCard(
                        title = "Chưa cấu hình Firebase",
                        body = "Thêm file app/google-services.json rồi build lại để bật đăng nhập Google.",
                    )
                }
                Button(
                    onClick = onLogin,
                    enabled = vm.firebaseReady,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Indigo600, contentColor = PureWhite),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Text("Đăng nhập với Google", fontWeight = FontWeight.SemiBold)
                }
            } else {
                SignedInContent(current.name, current.email, sync, vm::syncNow) { vm.signOut(onSignedOut) }
            }
        }
    }
}

@Composable
private fun SignedInContent(
    name: String?,
    email: String?,
    sync: SyncState,
    onSync: () -> Unit,
    onSignOut: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = PureWhite),
            border = BorderStroke(1.dp, Slate200),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(56.dp)
                        .background(Brush.linearGradient(listOf(Indigo600, Violet600)), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        (name ?: email ?: "?").take(1).uppercase(),
                        color = PureWhite,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(name ?: "Người dùng", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    email?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Slate500) }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = PureWhite),
            border = BorderStroke(1.dp, Slate200),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Đồng bộ Firestore", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        when {
                            sync.running -> "Đang đồng bộ…"
                            sync.error != null -> "Lỗi: ${sync.error}"
                            sync.lastSyncAt > 0 -> "Lần cuối: ${NoteText.formatTime(sync.lastSyncAt)}"
                            else -> "Chưa đồng bộ lần nào"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (sync.error != null) MaterialTheme.colorScheme.error else Slate500,
                    )
                }
                if (sync.running) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = Indigo600)
                } else {
                    IconButton(onClick = onSync) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Đồng bộ ngay", tint = Indigo600)
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onSignOut,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, Slate200),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text("Đăng xuất", fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Indigo50),
        border = BorderStroke(1.dp, Indigo600.copy(alpha = 0.15f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = Indigo900)
            Spacer(Modifier.height(4.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = Indigo900.copy(alpha = 0.85f))
        }
    }
}
