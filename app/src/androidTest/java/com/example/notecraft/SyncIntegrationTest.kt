package com.example.notecraft

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.local.NoteEntity
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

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
    @Test fun liveFirestoreAccess() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        runBlocking {
            val uid = app.container.auth.uid
            check(uid.isNotBlank()) { "Cần đăng nhập trước khi kiểm thử" }
            val users = FirebaseFirestore.getInstance().collection("users")
            val own = users.document(uid).collection("notes").limit(5).get(Source.SERVER).await()
            for (doc in own.documents) {
                check(doc.getLong("updatedAt") != null && doc.getString("content") != null)
            }
            android.util.Log.i("NoteCraftTest", "Số ghi chú kiểm tra: ${own.size()}")
            try {
                users.document(UUID.randomUUID().toString()).collection("notes")
                    .limit(1).get(Source.SERVER).await()
                fail("Firestore cho phép đọc chéo tài khoản")
            } catch (e: FirebaseFirestoreException) {
                assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, e.code)
            }
        }
    }
}
