package com.example.notecraft

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.notecraft.data.FolderRepository
import com.example.notecraft.data.FolderRepository.Result
import com.example.notecraft.data.NoteRepository
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.local.FolderEntity
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.reminder.ReminderScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Thư mục: tạo, trùng tên, đổi tên kéo ghi chú theo, xóa không mất ghi chú, không lẫn tài khoản. */
class FolderTest {
    @Test fun createRenameDeleteKeepsNotes() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoteCraftApp
        val auth = app.container.auth
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        try {
            val notes = NoteRepository(db, auth, ReminderScheduler(app, db.noteDao(), auth)) {}
            val folders = FolderRepository(db, auth, notes)
            val uid = auth.uid

            assertEquals(Result.Ok, folders.create("  Giải   tích ", 2))
            assertEquals(Result.Exists, folders.create("Giải tích", 4))
            assertEquals(Result.Blank, folders.create("   ", 1))

            // Thư mục chỉ có từ ghi chú (đồng bộ từ máy khác) vẫn hiện, màu mặc định theo tên.
            val math = notes.save(NoteEntity(userId = uid, title = "Đạo hàm", category = "Giải tích"))
            val english = notes.save(NoteEntity(userId = uid, title = "Unit 5", category = "Tiếng Anh"))
            db.noteDao().upsert(NoteEntity(userId = "other-$uid", category = "Bí mật"))
            db.folderDao().upsert(FolderEntity("other-$uid", "Bí mật khác", 0))
            assertEquals(
                listOf(Triple("Giải tích", 2, 1), Triple("Tiếng Anh", FolderRepository.defaultColor("Tiếng Anh"), 1)),
                folders.observe(uid).first().map { Triple(it.name, it.color, it.count) },
            )

            // Đổi tên: ghi chú đi theo, được đánh dấu để đồng bộ; trùng tên thư mục khác thì từ chối.
            assertEquals(Result.Exists, folders.edit("Giải tích", "Tiếng Anh", 2))
            db.openHelper.writableDatabase.execSQL("UPDATE notes SET dirty = 0")
            assertEquals(Result.Ok, folders.edit("Giải tích", "Toán", 5))
            val moved = requireNotNull(db.noteDao().getById(uid, math.id))
            assertEquals("Toán", moved.category)
            assertTrue(moved.dirty)
            assertEquals(listOf("Tiếng Anh", "Toán"), folders.observe(uid).first().map { it.name })
            assertEquals(5, folders.observe(uid).first().first { it.name == "Toán" }.color)

            // Xóa thư mục: ghi chú ra "Không thư mục", không bị xóa.
            assertEquals(1, folders.delete("Toán"))
            val loose = requireNotNull(db.noteDao().getById(uid, math.id))
            assertEquals("", loose.category)
            assertFalse(loose.isDeleted)
            assertEquals(listOf("Tiếng Anh"), folders.observe(uid).first().map { it.name })

            // Chuyển một ghi chú sang thư mục khác.
            folders.moveNote(requireNotNull(db.noteDao().getById(uid, english.id)), "")
            assertTrue(folders.observe(uid).first().isEmpty())
        } finally { db.close() }
    }
}
