package com.example.notecraft

import com.example.notecraft.data.remote.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerConfigTest {

    @Test
    fun themHttpsVaCongMacDinh() {
        assertEquals("https://192.168.137.1:3000", ServerConfig.normalize("192.168.137.1"))
    }

    @Test
    fun giuNguyenCongDaNhap() {
        assertEquals("https://10.0.0.5:8080", ServerConfig.normalize("10.0.0.5:8080"))
        assertEquals("https://10.0.0.5:8080", ServerConfig.normalize("http://10.0.0.5:8080/"))
    }

    @Test
    fun boKhoangTrangVaDauGachCuoi() {
        assertEquals("https://192.168.1.2:3000", ServerConfig.normalize("  192.168.1.2/  "))
    }

    @Test
    fun rongThiTraVeRong() {
        assertEquals("", ServerConfig.normalize("   "))
    }
}
