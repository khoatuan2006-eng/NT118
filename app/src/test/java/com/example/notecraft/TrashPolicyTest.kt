package com.example.notecraft

import com.example.notecraft.util.TrashPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrashPolicyTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_797_000_000_000L

    @Test
    fun conDu30NgayKhiVuaXoa() {
        assertEquals(30, TrashPolicy.daysLeft(trashedAt = now, now = now))
        assertEquals("Tự xóa sau 30 ngày", TrashPolicy.daysLeftLabel(now, now))
    }

    @Test
    fun lamTronLenTheoNgay() {
        // Còn 29 ngày 1 giờ → hiển thị 30; còn đúng 1 giờ → 1 ngày.
        assertEquals(30, TrashPolicy.daysLeft(now - day + 3_600_000L, now))
        assertEquals(1, TrashPolicy.daysLeft(now - 30 * day + 3_600_000L, now))
        assertEquals("Tự xóa trong 1 ngày", TrashPolicy.daysLeftLabel(now - 30 * day + 3_600_000L, now))
    }

    @Test
    fun quaHanThiBang0() {
        assertEquals(0, TrashPolicy.daysLeft(now - 30 * day, now))
        assertEquals(0, TrashPolicy.daysLeft(now - 45 * day, now))
        assertEquals("Sắp tự xóa", TrashPolicy.daysLeftLabel(now - 45 * day, now))
    }

    @Test
    fun mocCatKhopVoiSoNgayConLai() {
        val cutoff = TrashPolicy.cutoff(now)
        assertEquals(now - 30 * day, cutoff)
        // Trước mốc cắt = đã quá hạn (0 ngày); đúng sau mốc = vẫn còn hạn.
        assertEquals(0, TrashPolicy.daysLeft(cutoff - 1, now))
        assertTrue(TrashPolicy.daysLeft(cutoff + 1, now) >= 1)
    }
}
