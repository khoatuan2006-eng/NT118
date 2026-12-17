package com.example.notecraft

import com.example.notecraft.data.local.FolderEntity
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.sync.afterPush
import com.example.notecraft.data.sync.conflictCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Xử lý kết quả máy chủ trả về cho từng dòng đã gửi (data/sync/NoteMerge.kt). */
class NoteMergeTest {
    private val sent = NoteEntity(id = "a", userId = "u", title = "T", content = "gửi đi", version = 2, dirty = true)

    @Test fun appliedClearsDirtyAndTakesServerVersion() {
        val next = sent.afterPush(sent, "applied", 3)!!
        assertFalse(next.dirty)
        assertEquals(3L, next.version)
    }

    @Test fun editedWhileSendingStaysDirtyButLearnsVersion() {
        val typing = sent.copy(content = "gõ thêm trong lúc gửi")
        val next = sent.afterPush(typing, "applied", 3)!!
        assertTrue(next.dirty)
        assertEquals("gõ thêm trong lúc gửi", next.content)
        assertEquals(3L, next.version) // lần sau gửi với baseVersion 3 nên không bị coi là xung đột
    }

    @Test fun conflictAndKeptWaitForServerCopy() {
        for (status in listOf("conflict", "kept")) {
            val next = sent.afterPush(sent, status, 5)!!
            assertFalse(next.dirty) // bản của server (sẽ có trong pulled) được nhận vào
            assertEquals(5L, next.version)
        }
    }

    @Test fun goneMeansDeleteLocally() {
        assertNull(sent.afterPush(sent, "gone", 9))
        assertNull(sent.afterPush(null, "applied", 1))
    }

    @Test fun folderAfterPush() {
        val folder = FolderEntity(id = "f", userId = "u", name = "Toán", dirty = true)
        assertFalse(folder.afterPush(folder, 1)!!.dirty)
        assertTrue(folder.afterPush(folder.copy(name = "Toán 2"), 1)!!.dirty)
    }

    @Test fun conflictCopyIsANewUnsyncedNote() {
        val copy = sent.copy(reminderAt = 5, isDeleted = true).conflictCopy()
        assertNotEquals(sent.id, copy.id)
        assertEquals(0L, copy.version)
        assertTrue(copy.dirty)
        assertNull(copy.reminderAt)
        assertFalse(copy.isDeleted)
        assertTrue(copy.title.startsWith("Bản sao xung đột"))
    }
}
