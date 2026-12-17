package com.example.notecraft.ui.login

import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.example.notecraft.ui.theme.Spacing
import android.app.Activity
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.example.notecraft.ui.theme.Indigo600
import com.example.notecraft.ui.theme.Indigo900
import com.example.notecraft.ui.theme.PureWhite
import com.example.notecraft.ui.theme.Violet600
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoginScreen(onDone: () -> Unit) {
    val container = appContainer()
    val vm: LoginViewModel = viewModel(factory = viewModelFactory { initializer { LoginViewModel(container) } })
    val context = LocalContext.current

    LaunchedEffect(vm.done) { if (vm.done) onDone() }

    // Nền gradient tối: đổi icon thanh trạng thái/điều hướng sang màu sáng khi ở màn này,
    // trả lại icon tối (theo theme sáng của app) khi rời đi.
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose {
            bars?.isAppearanceLightStatusBars = true
            bars?.isAppearanceLightNavigationBars = true
        }
    }

    val colors = MaterialTheme.colorScheme
    // Nền gradient thương hiệu; chữ trắng trên nền này đạt ≥5:1 ở mọi điểm của gradient.
    // Column cuộn được + Spacer(weight) thay cho hai khối định vị độc lập, để màn thấp,
    // xoay ngang hoặc cỡ chữ lớn không làm nội dung chồng lên nút đăng nhập.
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(colors.primary, colors.secondary, colors.onPrimaryContainer)))
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.xl, vertical = Spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Surface(
            color = PureWhite.copy(alpha = 0.16f),
            shape = CircleShape,
            border = BorderStroke(1.dp, PureWhite.copy(alpha = 0.28f)),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_logo),
                contentDescription = null,
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .padding(20.dp),
            )
        }
        Spacer(Modifier.height(Spacing.xl))
        Text(
            "NoteCraft",
            style = MaterialTheme.typography.headlineLarge,
            color = PureWhite,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(Spacing.sm))
        Text(
            "Không gian ghi chú thông minh với Markdown, công thức toán và trợ lý AI",
            style = MaterialTheme.typography.bodyLarge,
            color = PureWhite.copy(alpha = 0.9f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Spacing.lg))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            FeaturePill("Markdown & LaTeX")
            FeaturePill("AI Công thức")
            FeaturePill("Đồng bộ Cloud")
        }
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.height(Spacing.xxl))

        vm.error?.let {
            // Thẻ lỗi nền sáng: đọc rõ trên mọi vị trí của gradient, TalkBack tự đọc khi xuất hiện.
            Surface(
                color = colors.errorContainer,
                contentColor = colors.onErrorContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = Spacing.md)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md),
                )
            }
        }
        Button(
            onClick = { context.findActivity()?.let(vm::signInWithGoogle) },
            enabled = !vm.loading,
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = PureWhite,
                contentColor = colors.onPrimaryContainer,
                disabledContainerColor = PureWhite.copy(alpha = 0.7f),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
        ) {
            if (vm.loading) {
                CircularProgressIndicator(
                    Modifier.size(22.dp).semantics { contentDescription = "Đang đăng nhập" },
                    strokeWidth = 2.dp,
                    color = colors.primary,
                )
            } else {
                Text("Đăng nhập với Google", style = MaterialTheme.typography.titleSmall)
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        TextButton(
            onClick = vm::continueAsGuest,
            enabled = !vm.loading,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text("Dùng không cần tài khoản", color = PureWhite)
        }
    }
}

@Composable
private fun FeaturePill(label: String) {
    Surface(
        color = PureWhite.copy(alpha = 0.14f),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, PureWhite.copy(alpha = 0.22f)),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = PureWhite,
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = 6.dp),
        )
    }
}

// ---------- Preview ----------
@Preview(name = "Chip tính năng trên nền thương hiệu", showBackground = true, backgroundColor = 0xFF6D28D9, widthDp = 360)
@Composable
private fun FeaturePillsPreview() = PreviewSurface(padding = 0.dp) {
    Box(Modifier.background(Brush.verticalGradient(listOf(Indigo600, Violet600))).padding(Spacing.lg)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            FeaturePill("Markdown & LaTeX")
            FeaturePill("AI Công thức")
            FeaturePill("Đồng bộ Cloud")
        }
    }
}
