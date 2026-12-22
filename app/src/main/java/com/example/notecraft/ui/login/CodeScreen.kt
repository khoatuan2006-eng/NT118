package com.example.notecraft.ui.login

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.Color
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.notecraft.data.auth.CodeCheck
import com.example.notecraft.data.auth.EmailLogin
import com.example.notecraft.ui.components.OtpField
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.theme.Spacing

/** Nhập mã 6 số gửi qua email. [onBack] về màn chào (email vẫn còn trong ô). */
@Composable
fun CodeScreen(vm: EmailLoginViewModel, onBack: () -> Unit, onDone: (EmailLoginState.Done) -> Unit) {
    val state = vm.state
    LaunchedEffect(state) { if (state is EmailLoginState.Done) onDone(state) }
    val back = { vm.backToEmail(); onBack() }
    BackHandler(enabled = state !is EmailLoginState.Done, onBack = back)
    CodeContent(state, vm.code, vm::onCodeChange, vm::verify, vm::resend, back)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodeContent(
    state: EmailLoginState,
    code: String,
    onCode: (String) -> Unit,
    onVerify: () -> Unit,
    onResend: () -> Unit,
    onBack: () -> Unit,
) {
    val entry = state as? EmailLoginState.EnterCode
    val email = when (state) {
        is EmailLoginState.EnterCode -> state.email
        is EmailLoginState.Verifying -> state.email
        is EmailLoginState.Done -> state.email
        else -> ""
    }
    val checking = state is EmailLoginState.Verifying || state is EmailLoginState.Done
    val canType = entry != null && !entry.needsNewCode && !entry.resending

    // Mở bàn phím khi vào màn và sau mỗi lần ô nhập được bật lại (sai mã, vừa gửi mã mới).
    val focus = remember { FocusRequester() }
    LaunchedEffect(canType) { if (canType) focus.requestFocus() }
    // Màn thấp (xoay ngang): bàn phím mở thì cuộn để thấy trọn các ô mã.
    val boxes = remember { BringIntoViewRequester() }
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(imeBottom) { if (imeBottom > 0) boxes.bringIntoView() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = state !is EmailLoginState.Done) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.xl, vertical = Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Text(
                    "Nhập mã xác minh",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Column {
                    Text(
                        "Đã gửi tới $email",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = onBack,
                        enabled = state !is EmailLoginState.Done,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("Đổi email") }
                }
                OtpField(
                    value = code,
                    onChange = onCode,
                    length = EmailLogin.CODE_LENGTH,
                    enabled = canType,
                    errorText = entry?.error,
                    onDone = onVerify,
                    modifier = Modifier.fillMaxWidth().bringIntoViewRequester(boxes).focusRequester(focus),
                )
                // Luôn có mặt để TalkBack đọc ngay khi nội dung đổi.
                Text(
                    entry?.error.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Button(
                    onClick = onVerify,
                    enabled = canType && code.length == EmailLogin.CODE_LENGTH,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    if (checking) {
                        CircularProgressIndicator(
                            Modifier.size(22.dp).semantics { contentDescription = "Đang xác minh" },
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text("Xác minh", style = MaterialTheme.typography.titleSmall)
                    }
                }
                val wait = entry?.resendInSec ?: 0
                TextButton(
                    onClick = onResend,
                    enabled = entry != null && !entry.resending && wait == 0,
                    modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp),
                ) {
                    Text(
                        when {
                            entry?.resending == true -> "Đang gửi lại mã…"
                            wait > 0 -> "Gửi lại mã sau ${EmailLoginViewModel.countdownText(wait)}"
                            else -> "Gửi lại mã"
                        },
                        // Đếm ngược vẫn là thông tin cần đọc, không để nhạt như nút tắt thông thường.
                        color = if (wait > 0) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                    )
                }
                Text(
                    "Không thấy email? Hãy kiểm tra mục Spam hoặc Quảng cáo.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------- Preview ----------
private const val SAMPLE = "an@example.com"

@Composable
private fun CodePreview(state: EmailLoginState, code: String = "") = PreviewSurface(padding = 0.dp) {
    CodeContent(state, code, {}, {}, {}, {})
}

@Composable
private fun CodeErrorPreview(result: CodeCheck, code: String = "", needsNewCode: Boolean = false) = CodePreview(
    EmailLoginState.EnterCode(SAMPLE, 0, error = EmailLoginViewModel.checkError(result), needsNewCode = needsNewCode), code,
)

@Preview(name = "Trống", widthDp = 412, heightDp = 700)
@Composable
private fun CodeEmptyPreview() = CodePreview(EmailLoginState.EnterCode(SAMPLE, 42))

@Preview(name = "Đang xác minh", widthDp = 412, heightDp = 700)
@Composable
private fun CodeVerifyingPreview() = CodePreview(EmailLoginState.Verifying(SAMPLE), "123456")

@Preview(name = "Sai mã", widthDp = 360, heightDp = 700)
@Composable
private fun CodeWrongPreview() = CodeErrorPreview(CodeCheck.Wrong(3))

@Preview(name = "Hết hạn", widthDp = 412, heightDp = 700)
@Composable
private fun CodeExpiredPreview() = CodeErrorPreview(CodeCheck.Expired, needsNewCode = true)

@Preview(name = "Bị khóa", widthDp = 412, heightDp = 700)
@Composable
private fun CodeLockedPreview() = CodeErrorPreview(CodeCheck.Locked, needsNewCode = true)

@Preview(name = "Mất mạng", widthDp = 412, heightDp = 700)
@Composable
private fun CodeOfflinePreview() = CodeErrorPreview(CodeCheck.Offline, "123456")

@Preview(name = "Chữ 200%", widthDp = 360, heightDp = 900, fontScale = 2f)
@Composable
private fun CodeLargeTextPreview() = CodeErrorPreview(CodeCheck.Wrong(3), "12")

@Preview(name = "Xoay ngang", widthDp = 892, heightDp = 412)
@Composable
private fun CodeLandscapePreview() = CodePreview(EmailLoginState.EnterCode(SAMPLE, 42), "123")
