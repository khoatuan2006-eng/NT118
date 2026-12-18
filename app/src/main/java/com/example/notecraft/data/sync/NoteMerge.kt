package com.example.notecraft.data.sync

import com.example.notecraft.data.local.FolderEntity
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.FolderData
import com.example.notecraft.data.remote.NoteData
import com.example.notecraft.data.remote.Pulled
import com.example.notecraft.data.remote.SyncChange
import java.util.UUID

/*
 * Quy tắc đồng bộ phía app (không phụ thuộc Android để test được bằng JUnit).
 * Máy chủ quyết định xung đột theo version (xem server/src/services/sync.service.js);
 * app chỉ gửi bản mới nhất của các dòng dirty và nhận lại mọi thay đổi sau cursor.
 */

internal fun NoteEntity.toChange() = SyncChange(
    kind = "note", id = id, baseVersion = version, deleted = isDeleted, purged = isPurged,
    data = NoteData(title, content, folderId, pinned, reminderAt, createdAt, updatedAt),
)

internal fun FolderEntity.toChange() = SyncChange(
    kind = "folder", id = id, baseVersion = version, deleted = isDeleted,
    data = FolderData(name, colorHex, createdAt, updatedAt),
)

internal fun Pulled.toNote(uid: String) = NoteEntity(
    id = id, userId = uid, title = title.orEmpty(), content = content.orEmpty(), folderId = folderId,
    pinned = pinned == true, createdAt = createdAt ?: 0, updatedAt = updatedAt ?: 0,
    isDeleted = deleted == true, isPurged = purged == true, dirty = false, version = version,
    reminderAt = reminderAt, access = access ?: NoteEntity.ACCESS_OWNER,
    sharedBy = ownerName.takeIf { access != null && access != NoteEntity.ACCESS_OWNER },
)

/**
 * Ghi chú được chia sẻ nhận từ máy chủ. Thư mục, ghim, nhắc ôn của người nhận chỉ nằm trên máy
 * (máy chủ không lưu), nên giữ lại giá trị đang có trên máy.
 */
internal fun NoteEntity.keepPersonal(local: NoteEntity?) =
    if (!isShared || local == null) this
    else copy(folderId = local.folderId, pinned = local.pinned, reminderAt = local.reminderAt)

/**
 * Mất quyền với ghi chú được chia sẻ trong khi trên máy còn phần sửa chưa gửi được:
 * giữ phần sửa thành ghi chú riêng của mình (gửi lên như ghi chú mới).
 */
internal fun NoteEntity.keepAsOwnCopy() = copy(
    id = UUID.randomUUID().toString(),
    title = title.ifBlank { "Không tiêu đề" } + " (bản của tôi)",
    access = NoteEntity.ACCESS_OWNER, sharedBy = null, version = 0, dirty = true,
    isDeleted = false, isPurged = false,
)

internal fun Pulled.toFolder(uid: String) = FolderEntity(
    id = id, userId = uid, name = name.orEmpty(), colorHex = colorHex, createdAt = createdAt ?: 0,
    updatedAt = updatedAt ?: 0, isDeleted = deleted == true, dirty = false, version = version,
)

/**
 * Kết quả của máy chủ cho một dòng đã gửi.
 * - [current] = dòng trên máy lúc nhận kết quả. Nếu khác [sent] thì người dùng vừa sửa tiếp
 *   trong lúc gửi: giữ dirty để lần sau gửi tiếp, chỉ cập nhật version máy chủ đã nhận.
 * - "conflict"/"kept": máy chủ giữ bản của nó (sẽ có trong pulled), bản trên máy thôi chờ gửi.
 * - "gone": ghi chú đã bị xóa vĩnh viễn ở máy khác, xóa luôn trên máy (trả về null).
 */
internal fun NoteEntity.afterPush(current: NoteEntity?, status: String, version: Long?): NoteEntity? {
    current ?: return null
    if (status == "gone") return null
    val confirmed = version ?: current.version
    return when {
        current != this -> if (status == "applied") current.copy(version = confirmed) else current
        status == "rejected" -> current.copy(dirty = false)
        else -> current.copy(dirty = false, version = confirmed)
    }
}

internal fun FolderEntity.afterPush(current: FolderEntity?, version: Long?): FolderEntity? {
    current ?: return null
    val confirmed = version ?: current.version
    return if (current != this) current.copy(version = confirmed) else current.copy(dirty = false, version = confirmed)
}

/** Bản sao khi trình soạn thảo lưu đè lên nội dung vừa được đồng bộ về từ máy khác. */
internal fun NoteEntity.conflictCopy() = copy(
    id = UUID.randomUUID().toString(),
    title = "Bản sao xung đột · " + title.ifBlank { "Không tiêu đề" },
    version = 0, dirty = true, reminderAt = null, isDeleted = false, isPurged = false,
    access = NoteEntity.ACCESS_OWNER, sharedBy = null,
)
