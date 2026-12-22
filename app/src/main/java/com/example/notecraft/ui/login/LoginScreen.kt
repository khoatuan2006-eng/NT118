package com.example.notecraft.ui.login

import android.app.Activity
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.notecraft.AppContainer
import com.example.notecraft.R
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.findActivity
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.theme.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val NETWORK_ERROR =
    "Không kết nối được với Google. Hãy kiểm tra Wi-Fi hoặc dữ liệu di động rồi thử lại."

private fun Activity.hasValidatedInternet(): Boolean {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return false
    val network = manager.activeNetwork ?: return false
    return manager.getNetworkCapabilities(network)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}

class LoginViewModel(private val container: AppContainer) : ViewModel() {
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var done by mutableStateOf(false)
        private set

    fun signInWithGoogle(activity: Activity) {
        if (loading) return
        loading = true
        error = null
        viewModelScope.launch {
            try {
                container.signInWithGoogle(activity)
                done = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: GetCredentialException) {
                // Google có thể trả về trạng thái hủy khi không xác thực được qua mạng.
                // Chỉ kiểm tra mạng sau lỗi để không chặn đăng nhập khi Android chưa xác minh Wi-Fi.
                error = when {
                    !activity.hasValidatedInternet() -> NETWORK_ERROR
                    e is GetCredentialCancellationException ->
                        "Chưa hoàn tất đăng nhập Google. Bạn có thể thử lại."
                    e is NoCredentialException ->
                        "Không tìm thấy tài khoản Google khả dụng. Kiểm tra tài khoản trong Cài đặt rồi thử lại."
                    else -> e.message ?: "Không lấy được thông tin đăng nhập Google. Vui lòng thử lại."
                }
            } catch (e: Exception) {
                error = e.message ?: "Đăng nhập thất bại"
            } finally {
                loading = false
            }
        }
    }

    fun continueAsGuest() {
        container.auth.guestChosen = true
        done = true
    }
}

/**
 * Màn chào: logo, tiêu đề, nút Google, ô email và lối vào không cần tài khoản.
 * [emailVm] = null khi bản này chưa có đăng nhập email (ẩn phần email).
 */
@Composable
fun LoginScreen(emailVm: EmailLoginViewModel?, onCode: () -> Unit, onDone: () -> Unit) {
    val container = appContainer()
    val vm: LoginViewModel = viewModel(factory = viewModelFactory { initializer { LoginViewModel(container) } })
    val context = LocalContext.current

    LaunchedEffect(vm.done) { if (vm.done) onDone() }
    val codeSent = emailVm?.state is EmailLoginState.EnterCode
    LaunchedEffect(codeSent) { if (codeSent) onCode() }

    LoginContent(
        googleLoading = vm.loading,
        googleError = vm.error,
        onGoogle = { context.findActivity()?.let(vm::signInWithGoogle) },
        onGuest = vm::continueAsGuest,
        email = emailVm?.let {
            EmailSection(it.email, it.state, it::onEmailChange, it::submitEmail)
        },
    )
}

/** Bề rộng tối đa của danh sách, để không kéo dài khi xoay ngang hoặc trên máy tính bảng. */
private val FORM_WIDTH = 400.dp

/** Dữ liệu và thao tác của phần đăng nhập email trên màn chào. */
private class EmailSection(
    val email: String,
    val state: EmailLoginState,
    val onChange: (String) -> Unit,
    val onSubmit: () -> Unit,
)

@Composable
private fun LoginContent(
    googleLoading: Boolean,
    googleError: String?,
    onGoogle: () -> Unit,
    onGuest: () -> Unit,
    email: EmailSection?,
) {
    val colors = MaterialTheme.colorScheme
    val busy = googleLoading || (email != null && email.state !is EmailLoginState.EnterEmail)

    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        // Cuộn được + Spacer(weight): căn giữa khi đủ chỗ, không chồng lấn khi màn thấp hoặc chữ lớn.
        Column(
            Modifier
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xl, vertical = Spacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Surface(color = colors.primary, shape = MaterialTheme.shapes.large) {
                Image(
                    painterResource(R.drawable.ic_logo),
                    contentDescription = null,
                    modifier = Modifier.padding(Spacing.lg).size(48.dp),
                )
            }
            Spacer(Modifier.height(Spacing.xl))
            Text(
                "Đăng nhập vào NoteCraft",
                style = MaterialTheme.typography.headlineLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(Spacing.xs))
            Spacer(Modifier.height(Spacing.xxl))

            Column(Modifier.widthIn(max = FORM_WIDTH).fillMaxWidth()) {
                googleError?.let { ErrorCard(it, Modifier.padding(bottom = Spacing.md)) }
                GoogleButton(loading = googleLoading, enabled = !busy, onClick = onGoogle)
                if (email != null) {
                    HorizontalDivider(Modifier.padding(vertical = Spacing.xl), color = colors.outlineVariant)
                    EmailForm(email, enabled = !busy)
                }
            }
            Spacer(Modifier.height(Spacing.lg))
            TextButton(onClick = onGuest, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(
                    "Dùng không cần tài khoản",
                    color = colors.onSurfaceVariant,
                    textDecoration = TextDecoration.Underline,
                )
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

/** Nút trắng viền mảnh, logo và chữ nằm giữa. */
@Composable
private fun GoogleButton(loading: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.extraSmall,
        border = BorderStroke(1.dp, colors.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = colors.surfaceContainerLowest,
            contentColor = colors.onSurface,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                Modifier.size(20.dp).semantics { contentDescription = "Đang đăng nhập" },
                strokeWidth = 2.dp,
            )
        } else {
            Image(painterResource(R.drawable.ic_google), contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(Spacing.sm))
            Text("Tiếp tục với Google", style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** Nhãn, ô email nền xám ấm và nút "Tiếp tục với email" nền xanh nhạt. */
@Composable
private fun EmailForm(section: EmailSection, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val error = (section.state as? EmailLoginState.EnterEmail)?.error
    val sending = section.state is EmailLoginState.Sending

    // Bàn phím mở (hoặc hiện lỗi): cuộn để thấy cả ô email lẫn nút Tiếp tục, không chỉ ô đang gõ.
    val intoView = remember { BringIntoViewRequester() }
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(imeBottom, error) { if (imeBottom > 0) intoView.bringIntoView() }

    Column(
        Modifier.fillMaxWidth().bringIntoViewRequester(intoView),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            "Email",
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            // Ô nhập bên dưới đã mang tên "Email" cho TalkBack, không đọc hai lần.
            modifier = Modifier.clearAndSetSemantics { },
        )
        OutlinedTextField(
            value = section.email,
            onValueChange = section.onChange,
            placeholder = { Text("Nhập địa chỉ email…") },
            enabled = enabled,
            isError = error != null,
            singleLine = true,
            shape = MaterialTheme.shapes.extraSmall,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceContainer,
                unfocusedContainerColor = colors.surfaceContainer,
                disabledContainerColor = colors.surfaceContainer,
                errorContainerColor = colors.surfaceContainer,
            ),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = { section.onSubmit() }),
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = "Email"
                    contentType = ContentType.EmailAddress
                },
        )
        error?.let { ErrorCard(it) }
        OutlinedButton(
            onClick = section.onSubmit,
            enabled = enabled,
            shape = MaterialTheme.shapes.extraSmall,
            border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.4f)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
                disabledContainerColor = colors.primaryContainer,
            ),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            if (sending) {
                CircularProgressIndicator(
                    Modifier.size(22.dp).semantics { contentDescription = "Đang gửi mã" },
                    strokeWidth = 2.dp,
                )
            } else {
                Text("Tiếp tục với email", style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

/** Thẻ lỗi, TalkBack tự đọc khi xuất hiện. */
@Composable
private fun ErrorCard(message: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.small,
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md),
        )
    }
}

// ---------- Preview ----------
@Composable
private fun LoginPreview(state: EmailLoginState?, email: String = "") = PreviewSurface(padding = 0.dp) {
    LoginContent(
        googleLoading = false, googleError = null, onGoogle = {}, onGuest = {},
        email = state?.let { EmailSection(email, it, {}, {}) },
    )
}

@Preview(name = "Mặc định", widthDp = 412, heightDp = 892)
@Composable
private fun LoginEmptyPreview() = LoginPreview(EmailLoginState.EnterEmail())

@Preview(name = "Đã nhập email", widthDp = 412, heightDp = 892)
@Composable
private fun LoginEmailPreview() = LoginPreview(EmailLoginState.EnterEmail(), "an@example.com")

@Preview(name = "Đang gửi mã", widthDp = 412, heightDp = 892)
@Composable
private fun LoginSendingPreview() = LoginPreview(EmailLoginState.Sending, "an@example.com")

@Preview(name = "Email sai", widthDp = 360, heightDp = 740)
@Composable
private fun LoginErrorPreview() = LoginPreview(EmailLoginState.EnterEmail(EmailLoginViewModel.INVALID_EMAIL), "an@example")

@Preview(name = "Chưa có đăng nhập email (bản phát hành)", widthDp = 412, heightDp = 892)
@Composable
private fun LoginNoEmailPreview() = LoginPreview(null)

@Preview(name = "Chữ 200%", widthDp = 360, heightDp = 1200, fontScale = 2f)
@Composable
private fun LoginLargeTextPreview() = LoginPreview(EmailLoginState.EnterEmail())

@Preview(name = "Xoay ngang", widthDp = 892, heightDp = 412)
@Composable
private fun LoginLandscapePreview() = LoginPreview(EmailLoginState.EnterEmail())
