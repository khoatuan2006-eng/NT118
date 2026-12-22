package com.example.notecraft

import com.example.notecraft.data.sync.SyncState
import com.example.notecraft.data.sync.isFirstSync
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstSyncTest {
    @Test
    fun dangChoHoacDangChayLanDau() {
        assertTrue(isFirstSync(SyncState(), pending = true, online = true))
        assertTrue(isFirstSync(SyncState(running = true), pending = true, online = false))
    }

    @Test
    fun khongChoMaiKhiLoiHoacMatMang() {
        assertFalse(isFirstSync(SyncState(), pending = true, online = false))
        assertFalse(isFirstSync(SyncState(error = "lỗi"), pending = true, online = true))
        assertFalse(isFirstSync(SyncState(), pending = false, online = true))
    }

    @Test
    fun daDongBoRoiThiKhongConLaLanDau() {
        assertFalse(isFirstSync(SyncState(lastSyncAt = 1), pending = true, online = true))
        assertFalse(isFirstSync(SyncState(running = true, lastSyncAt = 1), pending = true, online = true))
    }
}
