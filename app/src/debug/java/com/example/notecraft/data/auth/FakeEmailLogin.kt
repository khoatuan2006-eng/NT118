package com.example.notecraft.data.auth

import kotlinx.coroutines.delay

/** Bản debug: dùng máy chủ giả để làm và demo giao diện. */
fun emailLogin(): EmailLogin? = FakeEmailLogin()

/**
 * Máy chủ giả, không gửi email thật và không tạo phiên đăng nhập:
 * - mã đúng luôn là [CODE]; sai [MAX_ATTEMPTS] lần thì khóa mã;
 * - email chứa "new" là tài khoản mới (mở phần làm quen).
 * Mã đặc biệt để xem trạng thái lỗi: 000000 = hết hạn, 999999 = mất mạng.
 */
class FakeEmailLogin : EmailLogin {
    private var attemptsLeft = MAX_ATTEMPTS

    override suspend fun requestCode(email: String): CodeRequest {
        delay(LATENCY_MS)
        attemptsLeft = MAX_ATTEMPTS
        return CodeRequest.Sent(RESEND_SEC)
    }

    override suspend fun verifyCode(email: String, code: String): CodeCheck {
        delay(LATENCY_MS)
        return when {
            code == "999999" -> CodeCheck.Offline
            code == "000000" -> CodeCheck.Expired
            attemptsLeft <= 0 -> CodeCheck.Locked
            code == CODE -> CodeCheck.Success(isNewUser = email.contains("new", ignoreCase = true))
            --attemptsLeft <= 0 -> CodeCheck.Locked
            else -> CodeCheck.Wrong(attemptsLeft)
        }
    }

    private companion object {
        const val CODE = "123456"
        const val MAX_ATTEMPTS = 5
        const val RESEND_SEC = 60
        const val LATENCY_MS = 800L
    }
}
