package com.example.notecraft

import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.sync.*
import org.junit.Assert.*
import org.junit.Test

class NoteMergeTest {
    private val cloud = NoteEntity(userId = "A", content = "gốc", updatedAt = 100, dirty = false)
    private val local = cloud.acceptRemote(null).copy(content = "sửa ngoại tuyến", dirty = true, updatedAt = 90)

    @Test fun createUpdateDeleteAndRetry() {
        assertEquals(PushAction.WRITE, decidePush(local, null))
        assertEquals(PushAction.WRITE, decidePush(local, cloud))
        assertEquals(PushAction.WRITE, decidePush(local.copy(isDeleted = true), cloud))
        assertEquals(PushAction.ADOPT, decidePush(local, local.acceptRemote(null)))
    }

    @Test fun twoWritersWithSameClockKeepBoth() {
        val other = cloud.copy(content = "máy thứ hai", updatedAt = local.updatedAt)
        assertEquals(PushAction.KEEP_BOTH, decidePush(local, other))
        val copy = local.conflictCopy()
        assertNotEquals(local.id, copy.id)
        assertEquals(local.content, copy.content)
        assertEquals(local.userId, copy.userId)
        assertEquals(PushAction.WRITE, decidePush(copy, null))
    }

    @Test fun deletionNeverDestroysConcurrentEdit() {
        val deleted = cloud.copy(isDeleted = true)
        assertEquals(PushAction.KEEP_BOTH, decidePush(local, deleted))
        assertEquals(PushAction.ADOPT, decidePush(deleted.copy(baseHash = cloud.fingerprint()), local))
        assertNull(deleted.acceptRemote(local.copy(reminderAt = 123)).reminderAt)
    }

    @Test fun legacyAndDeviceOnlyMetadata() {
        assertEquals(PushAction.KEEP_BOTH, decidePush(local.copy(baseHash = ""), cloud))
        assertEquals(cloud.fingerprint(), cloud.copy(dirty = true, reminderAt = 444).fingerprint())
        assertEquals(444L, cloud.acceptRemote(local.copy(reminderAt = 444)).reminderAt)
    }

    @Test(expected = IllegalArgumentException::class)
    fun sameIdDifferentUsers() {
        decidePush(local, cloud.copy(userId = "B"))
    }
}
