package com.example.notecraft

import com.example.notecraft.data.remote.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.coroutines.runBlocking
import com.example.notecraft.data.remote.chooseServer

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

    @Test fun firstUseWithoutUdp() = runBlocking {
        val server = chooseServer("", { error("Không cần UDP") }) { true }
        assertEquals("https://192.168.137.1:3000", server)
    }

    @Test fun changedNetwork() = runBlocking {
        val next = "https://10.0.0.5:3000"
        val server = chooseServer("https://10.0.0.3:3000", { next }) { it == next }
        assertEquals(next, server)
    }

    @Test fun staleAddressFallsBackToHotspot() = runBlocking {
        val server = chooseServer("https://10.0.0.3:3000", { error("Không cần UDP") }) {
            it == ServerConfig.HOTSPOT
        }
        assertEquals(ServerConfig.HOTSPOT, server)
    }
}
