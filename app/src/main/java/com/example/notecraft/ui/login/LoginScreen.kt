package com.example.notecraft.ui.login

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
import com.google.firebase.FirebaseNetworkException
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

    val firebaseReady get() = container.auth.firebaseReady

    fun signInWithGoogle(activity: Activity) {
        if (loading) return
        loading = true
        error = null
        viewModelScope.launch {
            try {
                container.auth.signInWithGoogle(activity)
                container.onSignedIn()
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
            } catch (_: FirebaseNetworkException) {
                error = NETWORK_ERROR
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

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Indigo600, Violet600, Indigo900)))
            .systemBarsPadding()
            .padding(24.dp),
    ) {
        Column(
            Modifier
                .align(Alignment.Center)
                .padding(bottom = 80.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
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
            Spacer(Modifier.height(22.dp))
            Text(
                "NoteCraft",
                style = MaterialTheme.typography.headlineLarge,
                color = PureWhite,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Không gian ghi chú thông minh với Markdown, công thức toán và trợ lý AI",
                style = MaterialTheme.typography.bodyLarge,
                color = PureWhite.copy(alpha = 0.86f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FeaturePill("Markdown & LaTeX")
                FeaturePill("AI Công thức")
                FeaturePill("Đồng bộ Cloud")
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            vm.error?.let {
                Text(it, color = Color(0xFFFFCDD2), textAlign = TextAlign.Center)
            }
            if (!vm.firebaseReady) {
                Text(
                    "Chưa cấu hình Firebase (thiếu google-services.json) nên chưa đăng nhập được.",
                    color = PureWhite.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
            }
            Button(
                onClick = { context.findActivity()?.let(vm::signInWithGoogle) },
                enabled = !vm.loading && vm.firebaseReady,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PureWhite, contentColor = Indigo900),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                if (vm.loading) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Indigo600)
                } else {
                    Text("Đăng nhập với Google", fontWeight = FontWeight.SemiBold)
                }
            }
            TextButton(onClick = vm::continueAsGuest, enabled = !vm.loading) {
                Text("Dùng không cần tài khoản", color = PureWhite.copy(alpha = 0.92f))
            }
        }
    }
}

@Composable
private fun FeaturePill(label: String) {
    Surface(
        color = PureWhite.copy(alpha = 0.14f),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, PureWhite.copy(alpha = 0.22f)),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = PureWhite,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
