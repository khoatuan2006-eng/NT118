package com.example.notecraft

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.local.NoteEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class SyncIntegrationTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoteCraftApp

    @Test fun offlineAndAccountIsolation() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        try {
            val dao = db.noteDao()
            val a = NoteEntity(userId = "A", content = "A")
            val b = a.copy(userId = "B", content = "B", dirty = false)
            dao.upsert(a)
            dao.upsert(b)
            dao.setReminder("A", a.id, 123)
            assertEquals(b, dao.getById("B", a.id))
            assertNull(dao.getById("", a.id))
            assertEquals(1, dao.getDirty("A").size)
            assertTrue(dao.getDirty("B").isEmpty())
            val guest = NoteEntity(content = "offline")
            dao.upsert(guest)
            dao.claimGuestNotes("B")
            assertEquals(guest.copy(userId = "B"), dao.getDirty("B").single())
            assertNull(dao.getById("A", guest.id))
        } finally {
            db.close()
        }
    }

    // Test chỉ đọc, chỉ chạy khi được yêu cầu trên thiết bị đã đăng nhập.
    @Test fun liveServerAccess() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        runBlocking {
            val uid = app.container.auth.uid
            check(uid.isNotBlank()) { "Cần đăng nhập trước khi kiểm thử" }
            val session = app.container.client.connect(uid)
            assertEquals(uid, session.data { api, token -> api.profile(token) }.uid)
            // Chỉ kéo về (không gửi thay đổi nào), tối đa 5 bản ghi.
            val page = session.data { api, token ->
                api.sync(token, com.example.notecraft.data.remote.SyncRequest(0, emptyList(), 5))
            }
            assertTrue(page.pulled.size <= 5)
            assertTrue(page.pulled.all { it.id.isNotBlank() && it.serverSeq > 0 })
        }
    }
}
