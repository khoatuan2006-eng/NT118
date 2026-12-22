package com.example.notecraft

import com.example.notecraft.util.NetworkStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkStatusTest {

    @Test
    fun khongBaoLucMoApp() {
        assertNull(NetworkStatus.message(previous = null, online = false))
        assertNull(NetworkStatus.message(previous = null, online = true))
    }

    @Test
    fun baoKhiVuaMatMangVaCoMangLai() {
        assertEquals(NetworkStatus.OFFLINE_MESSAGE, NetworkStatus.message(previous = true, online = false))
        assertEquals(NetworkStatus.ONLINE_MESSAGE, NetworkStatus.message(previous = false, online = true))
    }

    @Test
    fun khongBaoKhiTrangThaiKhongDoi() {
        assertNull(NetworkStatus.message(previous = true, online = true))
        assertNull(NetworkStatus.message(previous = false, online = false))
    }

    @Test
    fun thongBaoDuNganDeToastKhongBiCat() {
        for (text in listOf(NetworkStatus.OFFLINE_MESSAGE, NetworkStatus.ONLINE_MESSAGE)) {
            assertTrue("\"$text\" dài ${text.length} ký tự", text.length <= NetworkStatus.MAX_TOAST_CHARS)
        }
    }
}
