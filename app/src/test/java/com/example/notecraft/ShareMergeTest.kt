package com.example.notecraft

import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.Pulled
import com.example.notecraft.data.sync.conflictCopy
import com.example.notecraft.data.sync.keepAsOwnCopy
import com.example.notecraft.data.sync.keepPersonal
import com.example.notecraft.data.sync.toNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ghi chú được chia sẻ khi đồng bộ về máy (data/sync/NoteMerge.kt). */
class ShareMergeTest {
    private fun pulled(access: String?, ownerName: String? = "An") = Pulled(
        kind = "note", id = "n1", version = 4, serverSeq = 9, createdAt = 1, updatedAt = 2, deleted = false,
        folderId = null, title = "Chung", content = "nội dung", pinned = false, reminderAt = null, purged = false,
        conflictOf = null, access = access, ownerName = ownerName, name = null, colorHex = null,
    )

    @Test fun ownNotesStayOwnerEvenFromOldServer() {
        val note = pulled(access = null).toNote("u")
        assertEquals(NoteEntity.ACCESS_OWNER, note.access)
        assertFalse(note.isShared)
        assertNull(note.sharedBy)
    }

    @Test fun sharedNoteKeepsAccessAndOwnerName() {
        val note = pulled(access = "view").toNote("u")
        assertTrue(note.isShared)
        assertTrue(note.readOnly)
        assertEquals("An", note.sharedBy)
        assertFalse(pulled(access = "edit").toNote("u").readOnly)
    }

    @Test fun recipientKeepsOwnFolderPinAndReminder() {
        val local = pulled(access = "edit").toNote("u").copy(folderId = "f-cua-toi", pinned = true, reminderAt = 99)
        val remote = pulled(access = "edit").toNote("u").copy(content = "chủ vừa sửa")
        val merged = remote.keepPersonal(local)
        assertEquals("chủ vừa sửa", merged.content)
        assertEquals("f-cua-toi", merged.folderId)
        assertTrue(merged.pinned)
        assertEquals(99L, merged.reminderAt)
    }

    @Test fun ownerNotesTakeServerFolder() {
        val local = pulled(access = "owner").toNote("u").copy(folderId = "cu", pinned = true)
        val remote = pulled(access = "owner").toNote("u").copy(folderId = "moi")
        assertEquals("moi", remote.keepPersonal(local).folderId)
        assertFalse(remote.keepPersonal(local).pinned)
    }

    @Test fun unsentEditsSurviveRevocationAsOwnNote() {
        val editing = pulled(access = "edit").toNote("u").copy(content = "đang sửa dở", dirty = true)
        val copy = editing.keepAsOwnCopy()
        assertNotEquals("n1", copy.id)
        assertEquals(NoteEntity.ACCESS_OWNER, copy.access)
        assertNull(copy.sharedBy)
        assertEquals(0L, copy.version)
        assertTrue(copy.dirty)
        assertEquals("đang sửa dở", copy.content)
    }

    @Test fun conflictCopyOfSharedNoteBelongsToRecipient() {
        val copy = pulled(access = "edit").toNote("u").conflictCopy()
        assertEquals(NoteEntity.ACCESS_OWNER, copy.access)
        assertNull(copy.sharedBy)
    }
}
