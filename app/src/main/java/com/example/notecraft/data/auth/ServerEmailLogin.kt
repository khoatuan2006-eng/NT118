package com.example.notecraft.data.auth

import com.example.notecraft.data.remote.EmailReply
import com.example.notecraft.data.remote.EmailStarted
import com.example.notecraft.data.remote.LoginResponse

/**
 * Đăng nhập bằng email qua máy chủ NoteCraft. Mã đúng thì [onSignedIn] lưu phiên (giống đăng nhập Google)
 * trước khi báo [CodeCheck.Success], nên giao diện chuyển màn là đã đăng nhập xong.
 */
class ServerEmailLogin(
    private val start: suspend (email: String) -> EmailReply<EmailStarted>,
    private val verify: suspend (email: String, code: String) -> EmailReply<LoginResponse>,
    private val onSignedIn: suspend (LoginResponse) -> Unit,
) : EmailLogin {

    override suspend fun requestCode(email: String): CodeRequest = when (val reply = start(email)) {
        is EmailReply.Ok -> CodeRequest.Sent(reply.value.resendAfterSec)
        is EmailReply.Problem -> requestProblem(reply)
        EmailReply.Offline -> CodeRequest.Offline
    }

    override suspend fun verifyCode(email: String, code: String): CodeCheck = when (val reply = verify(email, code)) {
        is EmailReply.Ok -> {
            onSignedIn(reply.value)
            CodeCheck.Success(reply.value.isNewUser == true)
        }
        is EmailReply.Problem -> checkProblem(reply)
        EmailReply.Offline -> CodeCheck.Offline
    }

    companion object {
        /** Máy chủ giới hạn theo phút khi không nói rõ phải chờ bao lâu. */
        private const val DEFAULT_WAIT_SEC = 60
        internal const val FAILED = "Chưa đăng nhập được. Hãy thử lại sau ít phút."

        internal fun requestProblem(problem: EmailReply.Problem): CodeRequest = when {
            problem.status == 429 -> CodeRequest.TooMany(problem.retryAfterSec ?: DEFAULT_WAIT_SEC)
            else -> CodeRequest.Failed(problem.message ?: FAILED)
        }

        internal fun checkProblem(problem: EmailReply.Problem): CodeCheck = when (problem.code) {
            "CODE_INVALID" -> problem.attemptsLeft?.let { CodeCheck.Wrong(it) } ?: CodeCheck.Locked
            "CODE_EXPIRED" -> CodeCheck.Expired
            "CODE_LOCKED" -> CodeCheck.Locked
            else ->
                if (problem.status == 429) CodeCheck.TooMany(problem.retryAfterSec ?: DEFAULT_WAIT_SEC)
                else CodeCheck.Failed(problem.message ?: FAILED)
        }
    }
}
