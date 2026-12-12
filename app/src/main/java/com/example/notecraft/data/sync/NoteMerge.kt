package com.example.notecraft.data.sync

import com.example.notecraft.data.local.NoteEntity
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

// So sánh được cả tài liệu Firestore cũ chưa có trường phiên bản.
internal fun NoteEntity.fingerprint(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for (text in listOf(title, content, category)) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        digest.update(ByteBuffer.allocate(4).putInt(bytes.size).array())
        digest.update(bytes)
    }
    digest.update(ByteBuffer.allocate(18).putLong(createdAt).putLong(updatedAt)
        .put(if (pinned) 1 else 0).put(if (isDeleted) 1 else 0).array())
    return digest.digest().joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
}

internal enum class PushAction { WRITE, ADOPT, KEEP_BOTH }

internal fun decidePush(local: NoteEntity, remote: NoteEntity?): PushAction {
    if (remote == null) return PushAction.WRITE
    require(local.id == remote.id && local.userId == remote.userId)
    val revision = remote.fingerprint()
    return when {
        revision == local.fingerprint() -> PushAction.ADOPT
        revision == local.baseHash -> PushAction.WRITE
        local.isDeleted -> PushAction.ADOPT // Không xóa bản người khác vừa sửa.
        else -> PushAction.KEEP_BOTH
    }
}

internal fun NoteEntity.conflictCopy() = copy(
    id = UUID.randomUUID().toString(),
    title = "Bản sao xung đột · " + title.ifBlank { "Không tiêu đề" },
    baseHash = "", dirty = true, reminderAt = null,
)

internal fun NoteEntity.acceptRemote(previous: NoteEntity?) = copy(
    baseHash = fingerprint(), dirty = false, reminderAt = if (isDeleted) null else previous?.reminderAt,
)
