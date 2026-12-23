package com.example.notecraft.ui.login

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.notecraft.data.auth.CodeCheck
import com.example.notecraft.data.auth.CodeRequest
import com.example.notecraft.data.auth.EmailLogin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Các bước đăng nhập email: EnterEmail → Sending → EnterCode ⇄ Verifying → Done. */
sealed interface EmailLoginState {
    data class EnterEmail(val error: String? = null) : EmailLoginState
    data object Sending : EmailLoginState

    /**
     * Chờ nhập mã. [resendInSec] = 0: được xin mã mới. [needsNewCode]: mã đã hết hạn hoặc bị khóa.
     * [attemptsLeft] = null khi chưa nhập sai lần nào.
     */
    data class EnterCode(
        val email: String,
        val resendInSec: Int,
        val attemptsLeft: Int? = null,
        val error: String? = null,
        val needsNewCode: Boolean = false,
        val resending: Boolean = false,
    ) : EmailLoginState

    data class Verifying(val email: String) : EmailLoginState
    data class Done(val email: String, val isNewUser: Boolean) : EmailLoginState
}

/**
 * Dùng chung cho màn chào và màn nhập mã. Email và thời điểm được gửi lại mã nằm trong [SavedStateHandle],
 * nên sang Gmail lấy mã rồi quay lại vẫn đúng chỗ, kể cả khi Android đã dọn app khỏi bộ nhớ.
 */
class EmailLoginViewModel(
    private val login: EmailLogin,
    private val handle: SavedStateHandle,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    var email by mutableStateOf(handle.get<String>(EMAIL).orEmpty())
        private set
    var code by mutableStateOf("")
        private set
    var state: EmailLoginState by mutableStateOf(EmailLoginState.EnterEmail())
        private set

    /** Email của mã đã gửi gần nhất; rỗng nếu chưa gửi hoặc mã đó không dùng được nữa. */
    private var sentTo: String
        get() = handle.get<String>(SENT_TO).orEmpty()
        set(value) { handle[SENT_TO] = value }
    private var resendAt: Long
        get() = handle.get<Long>(RESEND_AT) ?: 0L
        set(value) { handle[RESEND_AT] = value }

    private var request: Job? = null
    private var ticker: Job? = null

    init {
        if (handle.get<Boolean>(ON_CODE) == true && sentTo.isNotEmpty()) showCode()
    }

    fun onEmailChange(value: String) {
        if (state !is EmailLoginState.EnterEmail) return
        email = value
        handle[EMAIL] = value
        state = EmailLoginState.EnterEmail()
    }

    /** Bấm Tiếp tục ở màn chào. */
    fun submitEmail() {
        if (state !is EmailLoginState.EnterEmail) return
        val target = email.trim()
        if (!isValidEmail(target)) {
            state = EmailLoginState.EnterEmail(INVALID_EMAIL)
            return
        }
        onEmailChange(target)
        // Quay lại rồi tiếp tục với cùng email khi mã vừa gửi còn mới: mở lại màn nhập mã, không xin thêm mã.
        if (target == sentTo && secondsLeft() > 0) return showCode()
        state = EmailLoginState.Sending
        request = viewModelScope.launch {
            state = when (val result = requestCode(target)) {
                is CodeRequest.Sent -> {
                    codeSent(target, result)
                    return@launch showCode()
                }
                else -> EmailLoginState.EnterEmail(requestError(result))
            }
        }
    }

    fun onCodeChange(value: String) {
        val current = state as? EmailLoginState.EnterCode ?: return
        if (current.needsNewCode || current.resending) return
        val digits = value.filter { it in '0'..'9' }.take(EmailLogin.CODE_LENGTH)
        if (digits == code) return
        code = digits
        if (current.error != null) state = current.copy(error = null)
        if (digits.length == EmailLogin.CODE_LENGTH) verify()
    }

    /** Tự chạy khi đủ 6 số; nút Xác minh dùng để thử lại sau khi mất mạng. */
    fun verify() {
        val current = state as? EmailLoginState.EnterCode ?: return
        if (current.needsNewCode || current.resending || code.length != EmailLogin.CODE_LENGTH) return
        state = EmailLoginState.Verifying(current.email)
        request = viewModelScope.launch {
            val result = try {
                login.verifyCode(current.email, code)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (result is CodeCheck.Success) {
                ticker?.cancel()
                listOf(SENT_TO, RESEND_AT, ON_CODE).forEach { handle.remove<Any>(it) }
                state = EmailLoginState.Done(current.email, result.isNewUser)
                return@launch
            }
            // Mã sai hoặc hết dùng thì xóa để nhập lại; lỗi mạng/quá dồn dập thì giữ để thử lại.
            if (result is CodeCheck.Wrong || result is CodeCheck.Expired || result is CodeCheck.Locked) code = ""
            showCode(
                attemptsLeft = (result as? CodeCheck.Wrong)?.attemptsLeft ?: current.attemptsLeft,
                error = checkError(result),
                needsNewCode = result is CodeCheck.Expired || result is CodeCheck.Locked,
            )
        }
    }

    fun resend() {
        val current = state as? EmailLoginState.EnterCode ?: return
        if (current.resending || secondsLeft() > 0) return
        state = current.copy(resending = true, error = null)
        request = viewModelScope.launch {
            when (val result = requestCode(current.email)) {
                is CodeRequest.Sent -> {
                    codeSent(current.email, result)
                    showCode()
                }
                else -> {
                    if (result is CodeRequest.TooMany) resendAt = now() + result.retryAfterSec * 1000L
                    showCode(current.attemptsLeft, requestError(result), current.needsNewCode)
                }
            }
        }
    }

    /** "Đổi email" hoặc Back: về màn chào, email vẫn còn trong ô. */
    fun backToEmail() {
        if (state is EmailLoginState.Done) return
        val unusable = (state as? EmailLoginState.EnterCode)?.needsNewCode == true
        request?.cancel()
        ticker?.cancel()
        code = ""
        handle[ON_CODE] = false
        if (unusable) sentTo = ""
        state = EmailLoginState.EnterEmail()
    }

    private suspend fun requestCode(target: String): CodeRequest? = try {
        login.requestCode(target)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun codeSent(target: String, result: CodeRequest.Sent) {
        code = ""
        sentTo = target
        resendAt = now() + result.resendAfterSec * 1000L
    }

    private fun showCode(attemptsLeft: Int? = null, error: String? = null, needsNewCode: Boolean = false) {
        handle[ON_CODE] = true
        state = EmailLoginState.EnterCode(sentTo, secondsLeft(), attemptsLeft, error, needsNewCode)
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (true) {
                val left = resendAt - now()
                if (left <= 0) break
                delay((left - 1) % 1000 + 1)
                (state as? EmailLoginState.EnterCode)?.let { state = it.copy(resendInSec = secondsLeft()) }
            }
        }
    }

    private fun secondsLeft(): Int = ((resendAt - now()).coerceAtLeast(0) + 999).div(1000).toInt()

    companion object {
        private const val EMAIL = "email"
        private const val SENT_TO = "sentTo"
        private const val RESEND_AT = "resendAt"
        private const val ON_CODE = "onCode"

        internal const val INVALID_EMAIL = "Email chưa đúng. Kiểm tra lại, ví dụ: ten@gmail.com"
        internal const val OFFLINE = "Không có kết nối mạng. Kiểm tra Wi-Fi hoặc dữ liệu di động rồi thử lại."
        internal const val UNKNOWN = "Có lỗi xảy ra. Hãy thử lại sau ít phút."

        private val EMAIL_FORMAT = Regex("""[^\s@]+@[^\s@.]+(\.[^\s@.]+)+""")

        fun isValidEmail(value: String) = EMAIL_FORMAT.matches(value)

        internal fun requestError(result: CodeRequest?): String? = when (result) {
            is CodeRequest.Sent -> null
            is CodeRequest.TooMany -> "Bạn đã xin mã quá nhiều lần. Thử lại sau ${waitText(result.retryAfterSec)}."
            CodeRequest.Offline -> OFFLINE
            is CodeRequest.Failed -> result.message
            null -> UNKNOWN
        }

        internal fun checkError(result: CodeCheck?): String? = when (result) {
            is CodeCheck.Success -> null
            is CodeCheck.Wrong -> "Mã chưa đúng. Bạn còn ${result.attemptsLeft} lần thử."
            CodeCheck.Expired -> "Mã đã hết hạn. Hãy gửi lại mã mới."
            CodeCheck.Locked -> "Bạn đã nhập sai quá nhiều lần nên mã bị khóa. Hãy gửi lại mã mới."
            is CodeCheck.TooMany -> "Bạn thử quá nhanh. Chờ ${waitText(result.retryAfterSec)} rồi thử lại."
            CodeCheck.Offline -> OFFLINE
            is CodeCheck.Failed -> result.message
            null -> UNKNOWN
        }

        internal fun waitText(seconds: Int) =
            if (seconds < 60) "$seconds giây" else "${(seconds + 59) / 60} phút"

        /** 42 → "0:42". */
        fun countdownText(seconds: Int) = "%d:%02d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60)
    }
}
