package com.example.notecraft

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.notecraft.data.NoteRepository
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.reminder.ReminderScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TrashTest {
    @Test fun restoreKeepsContentAndRespectsAccountAndRevision() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoteCraftApp
        val auth = app.container.auth
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        try {
            val repo = NoteRepository(db, auth, ReminderScheduler(app, db.noteDao(), auth)) {}
            val uid = auth.uid
            val original = repo.save(NoteEntity(userId = uid, title = "Test", content = "# A", pinned = true))
            val other = original.copy(userId = "other-$uid", isDeleted = true)
            db.noteDao().upsert(other)
            val deleted = requireNotNull(repo.delete(original))
            assertTrue(repo.observeNotes(uid, "", null).first().isEmpty())
            assertEquals(listOf(deleted), repo.observeTrash(uid).first())
            assertNull(repo.restore(other))
            assertNull(repo.restore(original))
            val restored = requireNotNull(repo.restore(deleted))
            assertEquals(original.content, restored.content)
            assertEquals(original.id, restored.id)
            assertTrue(restored.pinned && restored.dirty && !restored.isDeleted)
            assertTrue(repo.observeTrash(uid).first().isEmpty())
            assertEquals(listOf(restored), repo.observeNotes(uid, "", null).first())
            assertNull(repo.restore(deleted))
        } finally { db.close() }
    }
}
