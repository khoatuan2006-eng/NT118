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

/** Thư mục theo id: tạo, trùng tên, đổi tên không đổi id, xóa không mất ghi chú, màu #RRGGBB, không lẫn tài khoản. */
class FolderTest {
    @Test fun createRenameDeleteKeepsNotes() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoteCraftApp
        val auth = app.container.auth
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        try {
            val notes = NoteRepository(db, auth, ReminderScheduler(app, db.noteDao(), auth)) {}
            val folders = FolderRepository(db, auth, notes) {}
            val uid = auth.uid

            val created = folders.create("  Giải   tích ", 2)
            assertTrue(created is Result.Ok)
            val mathId = (created as Result.Ok).id
            assertEquals(Result.Exists, folders.create("giải tích", 4)) // không phân biệt hoa thường
            assertEquals(Result.Blank, folders.create("   ", 1))
            assertEquals("#B93E0C", db.folderDao().get(uid, mathId)!!.colorHex) // gửi lên server dạng #RRGGBB

            val math = notes.save(NoteEntity(userId = uid, title = "Đạo hàm", folderId = mathId))
            val englishId = (folders.create("Tiếng Anh", 0) as Result.Ok).id
            val english = notes.save(NoteEntity(userId = uid, title = "Unit 5", folderId = englishId))
            db.folderDao().upsert(FolderEntity(userId = "other-$uid", name = "Bí mật"))
            db.noteDao().upsert(NoteEntity(userId = "other-$uid", folderId = mathId))
            assertEquals(
                listOf(Triple("Giải tích", 2, 1), Triple("Tiếng Anh", 0, 1)),
                folders.observe(uid).first().map { Triple(it.name, it.color, it.count) },
            )

            // Đổi tên: id giữ nguyên nên ghi chú không phải sửa; trùng tên thư mục khác thì từ chối.
            assertEquals(Result.Exists, folders.edit(mathId, "Tiếng Anh", 2))
            db.openHelper.writableDatabase.execSQL("UPDATE notes SET dirty = 0")
            assertEquals(Result.Ok(mathId), folders.edit(mathId, "Toán", 5))
            val renamed = db.folderDao().get(uid, mathId)!!
            assertEquals("Toán", renamed.name)
            assertTrue(renamed.dirty)
            assertFalse(db.noteDao().getById(uid, math.id)!!.dirty)
            assertEquals(5, folders.observe(uid).first().first { it.id == mathId }.color)

            // Màu ngoài bảng (từ máy khác) → màu gần nhất trong bảng.
            assertEquals(5, FolderRepository.colorIndex("#1E50C0", "x"))

            // Xóa thư mục: ghi chú ra "Không thư mục" (dirty để gửi lên), không bị xóa.
            assertEquals(1, folders.delete(mathId))
            val loose = db.noteDao().getById(uid, math.id)!!
            assertNull(loose.folderId)
            assertTrue(loose.dirty)
            assertFalse(loose.isDeleted)
            assertNull("Chưa lên server thì xóa hẳn", db.folderDao().get(uid, mathId))
            assertEquals(listOf("Tiếng Anh"), folders.observe(uid).first().map { it.name })

            // Chuyển một ghi chú ra khỏi thư mục.
            folders.moveNote(db.noteDao().getById(uid, english.id)!!, null)
            assertEquals(0, folders.observe(uid).first().single().count)
        } finally { db.close() }
    }
}
