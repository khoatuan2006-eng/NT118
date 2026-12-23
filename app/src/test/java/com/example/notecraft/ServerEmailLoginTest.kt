package com.example.notecraft

import com.example.notecraft.data.auth.CodeCheck
import com.example.notecraft.data.auth.CodeRequest
import com.example.notecraft.data.auth.ServerEmailLogin
import com.example.notecraft.data.remote.EmailReply
import com.example.notecraft.data.remote.EmailStarted
import com.example.notecraft.data.remote.LoginResponse
import com.example.notecraft.data.remote.ServerUser
import com.example.notecraft.ui.account.signInMethods
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerEmailLoginTest {

    private fun login(
        start: EmailReply<EmailStarted> = EmailReply.Ok(EmailStarted(60, 600)),
        verify: EmailReply<LoginResponse> = EmailReply.Offline,
        saved: MutableList<LoginResponse> = mutableListOf(),
    ) = ServerEmailLogin(
        start = { start },
        verify = { _, _ -> verify },
        onSignedIn = { saved += it },
    )

    private fun response(isNewUser: Boolean?) = LoginResponse(
        accessToken = "a", accessExpiresAt = 1, refreshToken = "r",
        user = ServerUser("email:1", "An@uit.edu.vn", null, null, null, null, null, listOf("email")),
        latestSyncSeq = 0, isNewUser = isNewUser,
    )

    @Test
    fun guiMaThanhCong() = runTest {
        assertEquals(CodeRequest.Sent(60), login().requestCode("an@uit.edu.vn"))
    }

    @Test
    fun loiKhiGuiMa() = runTest {
        assertEquals(
            CodeRequest.TooMany(42),
            login(start = EmailReply.Problem(429, "EMAIL_CODE_THROTTLED", "chờ", retryAfterSec = 42)).requestCode("a@b.vn"),
        )
        // Giới hạn theo phút của máy chủ không ghi thời gian chờ: chờ 60 giây.
        assertEquals(
            CodeRequest.TooMany(60),
            login(start = EmailReply.Problem(429, "RATE_LIMIT", "nhiều")).requestCode("a@b.vn"),
        )
        assertEquals(
            CodeRequest.Failed("Chưa gửi được email."),
            login(start = EmailReply.Problem(503, "EMAIL_SEND_FAILED", "Chưa gửi được email.")).requestCode("a@b.vn"),
        )
        assertEquals(CodeRequest.Offline, login(start = EmailReply.Offline).requestCode("a@b.vn"))
    }

    @Test
    fun maDungThiLuuPhienRoiMoiBaoThanhCong() = runTest {
        val saved = mutableListOf<LoginResponse>()
        val result = login(verify = EmailReply.Ok(response(isNewUser = true)), saved = saved).verifyCode("a@b.vn", "123456")
        assertEquals(CodeCheck.Success(isNewUser = true), result)
        assertEquals(1, saved.size)
        // Máy chủ cũ không gửi isNewUser: coi như tài khoản đã có.
        assertEquals(
            CodeCheck.Success(isNewUser = false),
            login(verify = EmailReply.Ok(response(isNewUser = null))).verifyCode("a@b.vn", "123456"),
        )
    }

    @Test
    fun loiKhiKiemTraMa() = runTest {
        fun check(problem: EmailReply.Problem) = ServerEmailLogin.checkProblem(problem)
        assertEquals(CodeCheck.Wrong(3), check(EmailReply.Problem(400, "CODE_INVALID", "sai", attemptsLeft = 3)))
        assertEquals(CodeCheck.Expired, check(EmailReply.Problem(400, "CODE_EXPIRED", "hết hạn")))
        assertEquals(CodeCheck.Locked, check(EmailReply.Problem(400, "CODE_LOCKED", "khóa")))
        assertEquals(CodeCheck.TooMany(60), check(EmailReply.Problem(429, "RATE_LIMIT", "nhiều")))
        assertEquals(
            CodeCheck.Failed("Tài khoản đã bị khóa."),
            check(EmailReply.Problem(403, "ACCOUNT_LOCKED", "Tài khoản đã bị khóa.")),
        )
        val noMessage = check(EmailReply.Problem(500, null, null))
        assertTrue(noMessage is CodeCheck.Failed)
        assertEquals(CodeCheck.Offline, login(verify = EmailReply.Offline).verifyCode("a@b.vn", "123456"))
    }

    @Test
    fun hienCachDangNhap() {
        assertEquals("Đăng nhập bằng: Google · Email", signInMethods(listOf("email", "google")))
        assertEquals("Đăng nhập bằng: Email", signInMethods(listOf("email")))
        assertNull(signInMethods(null))
        assertNull(signInMethods(listOf("password")))
    }
}
