package com.example.notecraft.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.notecraft.AppContainer
import com.example.notecraft.data.remote.AiException
import com.example.notecraft.data.remote.ServerConfig
import com.example.notecraft.ui.appContainer
import kotlinx.coroutines.launch

class ServerViewModel(private val container: AppContainer) : ViewModel() {
    val url = container.server.url

    var busy by mutableStateOf(false)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var statusIsError by mutableStateOf(false)
        private set
    /** Địa chỉ vừa tự tìm được, để ô nhập cập nhật theo. */
    var found by mutableStateOf<String?>(null)
        private set

    /** Kiểm tra địa chỉ có phải máy chủ NoteCraft không; đúng thì lưu lại. */
    fun checkAndSave(input: String) = launchBusy {
        val normalized = ServerConfig.normalize(input)
        if (normalized.isEmpty()) {
            fail("Hãy nhập địa chỉ máy chủ, ví dụ notecraft.example.com hoặc 192.168.137.1")
            return@launchBusy
        }
        try {
            val health = container.ai.health(normalized)
            if (health.name != "NoteCraft") {
                fail("Địa chỉ này trả lời nhưng không phải máy chủ NoteCraft")
                return@launchBusy
            }
            container.server.save(normalized)
            found = normalized
            ok(
                when {
                    health.mock == true -> "Đã kết nối, máy chủ chỉ trả lời mẫu."
                    health.gemini != true -> "Đã kết nối, máy chủ chưa truy cập được Gemini."
                    health.authRequired == true && container.auth.uid.isEmpty() -> "Đã kết nối. Đăng nhập để dùng Gemini."
                    else -> "Đã kết nối với Gemini (${health.model})"
                }
            )
        } catch (e: AiException) {
            fail(e.message ?: "Không kết nối được")
        }
    }

    fun discover() = launchBusy {
        val address = try {
            container.ai.discover()
        } catch (e: AiException) {
            fail(e.message ?: "Không thể kết nối máy chủ AI.")
            return@launchBusy
        }
        if (address == null) {
            fail(
                "Không tìm thấy máy chủ. Kiểm tra: laptop đã chạy server, hai máy chung hotspot, " +
                    "đã chạy mo-firewall.ps1. Hoặc nhập địa chỉ tay."
            )
        } else {
            found = address
            ok("Đã tìm thấy máy chủ: $address")
        }
    }

    private fun launchBusy(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = null
        viewModelScope.launch {
            try {
                block()
            } finally {
                busy = false
            }
        }
    }

    private fun ok(message: String) { status = message; statusIsError = false }
    private fun fail(message: String) { status = message; statusIsError = true }
}

/** Cài đặt địa chỉ máy chủ AI (laptop chạy Node.js). Dùng được cả khi chưa đăng nhập. */
@Composable
fun ServerCard() {
    val container = appContainer()
    val vm: ServerViewModel = viewModel(factory = viewModelFactory { initializer { ServerViewModel(container) } })
    val saved by vm.url.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf(saved) }

    // Tự tìm xong thì điền địa chỉ vào ô nhập
    LaunchedEffect(vm.found) { vm.found?.let { text = it } }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Máy chủ AI", fontWeight = FontWeight.SemiBold)
            Text(
                "Nhập tên miền của máy chủ NoteCraft (ví dụ notecraft.example.com), " +
                    "hoặc IP của laptop chạy server khi dùng chung hotspot.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Địa chỉ máy chủ") },
                placeholder = { Text("notecraft.example.com") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::discover, enabled = !vm.busy, modifier = Modifier.weight(1f)) {
                    Text("Tự tìm")
                }
                Button(onClick = { vm.checkAndSave(text) }, enabled = !vm.busy, modifier = Modifier.weight(1f)) {
                    if (vm.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("Kiểm tra & lưu")
                }
            }
            vm.status?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (vm.statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            if (saved.isNotEmpty() && vm.status == null) {
                Text("Đang dùng: $saved", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
