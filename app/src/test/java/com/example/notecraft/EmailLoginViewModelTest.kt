package com.example.notecraft

import androidx.lifecycle.SavedStateHandle
import com.example.notecraft.data.auth.CodeCheck
import com.example.notecraft.data.auth.CodeRequest
import com.example.notecraft.data.auth.EmailLogin
import com.example.notecraft.ui.login.EmailLoginState
import com.example.notecraft.ui.login.EmailLoginState.EnterCode
import com.example.notecraft.ui.login.EmailLoginState.EnterEmail
import com.example.notecraft.ui.login.EmailLoginViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EmailLoginViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val scheduler = dispatcher.scheduler

    /** Máy chủ theo kịch bản: mỗi lần gọi mất 800 ms và trả kết quả tiếp theo. */
    private class ScriptedLogin : EmailLogin {
        val requests = mutableListOf<String>()
        val checks = mutableListOf<String>()
        var onRequest: () -> CodeRequest = { CodeRequest.Sent(60) }
        var onCheck: () -> CodeCheck = { CodeCheck.Success(isNewUser = false) }

        override suspend fun requestCode(email: String): CodeRequest {
            requests += email; delay(800); return onRequest()
        }
        override suspend fun verifyCode(email: String, code: String): CodeCheck {
            checks += code; delay(800); return onCheck()
        }
    }

    private val login = ScriptedLogin()
    private val handle = SavedStateHandle()
    private fun viewModel(saved: SavedStateHandle = handle) =
        EmailLoginViewModel(login, saved, now = { 1_000_000 + scheduler.currentTime })

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun tick(ms: Long) { scheduler.advanceTimeBy(ms); scheduler.runCurrent() }

    private fun atCodeStep(): EmailLoginViewModel = viewModel().apply {
        onEmailChange("an@example.com"); submitEmail(); tick(800)
        assertTrue(state is EnterCode)
    }

    private fun EmailLoginViewModel.codeState() = state as EnterCode

    @Test
    fun diHetLuongDangNhap() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onEmailChange(" an@example.com ")
        vm.submitEmail()
        assertEquals(EmailLoginState.Sending, vm.state)
        vm.submitEmail() // bấm lần hai không gửi trùng
        tick(800)
        assertEquals(EnterCode("an@example.com", 60), vm.state)
        assertEquals(listOf("an@example.com"), login.requests)

        login.onCheck = { CodeCheck.Success(isNewUser = true) }
        vm.onCodeChange("12345")
        assertTrue(login.checks.isEmpty())
        vm.onCodeChange("123456") // đủ 6 số thì tự gửi
        assertEquals(EmailLoginState.Verifying("an@example.com"), vm.state)
        vm.verify()
        tick(800)
        assertEquals(EmailLoginState.Done("an@example.com", isNewUser = true), vm.state)
        assertEquals(listOf("123456"), login.checks)
    }

    @Test
    fun emailSaiDinhDangThiKhongGui() = runTest(dispatcher) {
        val vm = viewModel()
        for (bad in listOf("", "an", "an@", "an@example", "a n@example.com", "an@@example.com", "an@example.")) {
            vm.onEmailChange(bad)
            assertNull((vm.state as EnterEmail).error) // chỉ báo lỗi sau khi bấm Tiếp tục
            vm.submitEmail()
            assertEquals(bad, EmailLoginViewModel.INVALID_EMAIL, (vm.state as EnterEmail).error)
        }
        assertTrue(login.requests.isEmpty())
    }

    @Test
    fun demNguocRoiMoiDuocGuiLai() = runTest(dispatcher) {
        val vm = atCodeStep()
        tick(18_000)
        assertEquals(42, vm.codeState().resendInSec)
        vm.resend()
        assertEquals(1, login.requests.size)
        tick(42_000)
        assertEquals(0, vm.codeState().resendInSec)
        vm.resend()
        assertTrue(vm.codeState().resending)
        tick(800)
        assertEquals(2, login.requests.size)
        assertEquals(60, vm.codeState().resendInSec)
    }

    @Test
    fun saiMaGiamSoLanThuRoiKhoa() = runTest(dispatcher) {
        val vm = atCodeStep()
        var left = 2
        login.onCheck = { if (--left > 0) CodeCheck.Wrong(left) else CodeCheck.Locked }
        vm.onCodeChange("111111"); tick(800)
        assertEquals(1, vm.codeState().attemptsLeft)
        assertEquals("Mã chưa đúng. Bạn còn 1 lần thử.", vm.codeState().error)
        assertEquals("", vm.code)
        vm.onCodeChange("2")
        assertNull(vm.codeState().error)
        vm.onCodeChange("222222"); tick(800)
        assertTrue(vm.codeState().needsNewCode)
        vm.onCodeChange("123456") // mã đã khóa: không nhận nữa
        assertEquals("", vm.code)
        assertEquals(2, login.checks.size)
    }

    @Test
    fun matMangGiuMaDeThuLai() = runTest(dispatcher) {
        val vm = atCodeStep()
        login.onCheck = { CodeCheck.Offline }
        vm.onCodeChange("123456"); tick(800)
        assertEquals(EmailLoginViewModel.OFFLINE, vm.codeState().error)
        assertEquals("123456", vm.code)
        assertFalse(vm.codeState().needsNewCode)
        login.onCheck = { CodeCheck.Success(isNewUser = false) }
        vm.verify(); tick(800)
        assertTrue(vm.state is EmailLoginState.Done)
    }

    @Test
    fun loiBatNgoKhongLamKetManHinh() = runTest(dispatcher) {
        login.onRequest = { error("hỏng") }
        val vm = viewModel()
        vm.onEmailChange("an@example.com"); vm.submitEmail(); tick(800)
        assertEquals(EnterEmail(EmailLoginViewModel.UNKNOWN), vm.state)
    }

    @Test
    fun xinMaQuaNhieu() = runTest(dispatcher) {
        login.onRequest = { CodeRequest.TooMany(600) }
        val vm = viewModel()
        vm.onEmailChange("an@example.com"); vm.submitEmail(); tick(800)
        assertEquals("Bạn đã xin mã quá nhiều lần. Thử lại sau 10 phút.", (vm.state as EnterEmail).error)
    }

    @Test
    fun quayLaiGiuEmailVaKhongXinThemMa() = runTest(dispatcher) {
        val vm = atCodeStep()
        vm.onCodeChange("123")
        vm.backToEmail()
        assertEquals(EnterEmail(), vm.state)
        assertEquals("an@example.com", vm.email)
        tick(10_000)
        vm.submitEmail()
        assertEquals(50, vm.codeState().resendInSec)
        assertEquals("", vm.code)
        assertEquals(1, login.requests.size)
        vm.backToEmail()
        vm.onEmailChange("binh@example.com"); vm.submitEmail(); tick(800)
        assertEquals(listOf("an@example.com", "binh@example.com"), login.requests)
    }

    @Test
    fun quayLaiKhiDangXacMinhThiHuy() = runTest(dispatcher) {
        val vm = atCodeStep()
        vm.onCodeChange("123456")
        vm.backToEmail(); tick(5_000)
        assertEquals(EnterEmail(), vm.state)
    }

    @Test
    fun khoiPhucSauKhiAppBiDonKhoiBoNho() = runTest(dispatcher) {
        atCodeStep()
        tick(20_000)
        val saved = SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) })
        val restored = viewModel(saved)
        assertEquals("an@example.com", restored.email)
        assertEquals(EnterCode("an@example.com", 40), restored.state)
    }

    @Test
    fun chiNhanChuSoKhiDanMa() = runTest(dispatcher) {
        val vm = atCodeStep()
        vm.onCodeChange("Mã: 123 456")
        assertEquals("123456", vm.code)
    }

    @Test
    fun dinhDangThoiGian() {
        assertEquals("0:42", EmailLoginViewModel.countdownText(42))
        assertEquals("1:05", EmailLoginViewModel.countdownText(65))
        assertEquals("45 giây", EmailLoginViewModel.waitText(45))
        assertEquals("2 phút", EmailLoginViewModel.waitText(61))
    }
}
