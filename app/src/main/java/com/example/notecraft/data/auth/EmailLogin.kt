package com.example.notecraft.data.auth

/**
 * Đăng nhập bằng email + mã 6 số. Giao diện chỉ biết interface này; bản chạy thật là [ServerEmailLogin]
 * (POST /api/v1/auth/email/start và /verify), test dùng bản giả.
 */
interface EmailLogin {
    /** Xin gửi mã tới [email]. */
    suspend fun requestCode(email: String): CodeRequest

    /** Kiểm tra [code] người dùng nhập cho [email]. */
    suspend fun verifyCode(email: String, code: String): CodeCheck

    companion object {
        const val CODE_LENGTH = 6
    }
}

sealed interface CodeRequest {
    /** Đã gửi; được xin mã mới sau [resendAfterSec] giây. */
    data class Sent(val resendAfterSec: Int) : CodeRequest
    data class TooMany(val retryAfterSec: Int) : CodeRequest
    data object Offline : CodeRequest
    /** Lỗi khác từ máy chủ, [message] đã là câu tiếng Việt để hiện thẳng lên màn hình. */
    data class Failed(val message: String) : CodeRequest
}

sealed interface CodeCheck {
    data class Success(val isNewUser: Boolean) : CodeCheck
    data class Wrong(val attemptsLeft: Int) : CodeCheck
    data object Expired : CodeCheck
    /** Mã bị khóa do nhập sai quá nhiều lần: phải xin mã mới. */
    data object Locked : CodeCheck
    /** Kiểm tra mã quá dồn dập: chờ [retryAfterSec] giây, mã vẫn còn dùng được. */
    data class TooMany(val retryAfterSec: Int) : CodeCheck
    data object Offline : CodeCheck
    /** Lỗi khác (vd. tài khoản bị khóa). Mã vẫn còn dùng được. */
    data class Failed(val message: String) : CodeCheck
}
