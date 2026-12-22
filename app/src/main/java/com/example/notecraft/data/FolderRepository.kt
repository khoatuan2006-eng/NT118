package com.example.notecraft.data

import androidx.room.withTransaction
import com.example.notecraft.data.auth.AuthRepository
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.local.FolderEntity
import com.example.notecraft.data.local.NoteEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlin.math.absoluteValue

/** Một thư mục hiển thị trên giao diện. [color] là chỉ số trong bảng màu thư mục (FolderPalette). */
data class Folder(val id: String, val name: String, val color: Int, val count: Int)

/**
 * Thư mục định danh bằng [FolderEntity.id] (UUID, không đổi khi đổi tên), đồng bộ qua máy chủ.
 * Màu lưu dạng "#RRGGBB" như máy chủ; giao diện dùng chỉ số bảng màu nên đổi qua lại ở đây.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FolderRepository(
    private val db: AppDatabase,
    private val auth: AuthRepository,
    private val notes: NoteRepository,
    private val onChanged: () -> Unit,
) {
    private val folderDao = db.folderDao()
    private val noteDao = db.noteDao()

    val folders: Flow<List<Folder>> = notes.userId.flatMapLatest(::observe)

    fun observe(uid: String): Flow<List<Folder>> =
        combine(folderDao.observe(uid), noteDao.folderCounts(uid)) { saved, counts ->
            val count = counts.associate { it.folderId to it.count }
            saved.map { Folder(it.id, it.name, colorIndex(it.colorHex, it.id), count[it.id] ?: 0) }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }

    sealed interface Result {
        data class Ok(val id: String) : Result
        data object Blank : Result
        data object Exists : Result
    }

    suspend fun create(name: String, color: Int): Result {
        val clean = clean(name)
        if (clean.isEmpty()) return Result.Blank
        val uid = auth.uid
        val result = db.withTransaction {
            if (folderDao.byName(uid, clean) != null) Result.Exists
            else FolderEntity(userId = uid, name = clean, colorHex = hexOf(color)).let {
                folderDao.upsert(it)
                Result.Ok(it.id)
            }
        }
        if (result is Result.Ok) onChanged()
        return result
    }

    /** Thư mục có tên [name] (tạo nếu chưa có), dùng khi nhập file .md. */
    suspend fun ensure(name: String): String? =
        when (val r = create(name, defaultColor(name))) {
            is Result.Ok -> r.id
            else -> folderDao.byName(auth.uid, clean(name))?.id
        }

    /** Đổi tên và/hoặc màu. id giữ nguyên nên ghi chú trong thư mục không phải sửa. */
    suspend fun edit(id: String, name: String, color: Int): Result {
        val clean = clean(name)
        if (clean.isEmpty()) return Result.Blank
        val uid = auth.uid
        val result = db.withTransaction {
            val current = folderDao.get(uid, id) ?: return@withTransaction Result.Blank
            val other = folderDao.byName(uid, clean)
            if (other != null && other.id != id) return@withTransaction Result.Exists
            folderDao.upsert(current.copy(
                name = clean, colorHex = hexOf(color), dirty = true,
                updatedAt = maxOf(System.currentTimeMillis(), current.updatedAt + 1),
            ))
            Result.Ok(id)
        }
        if (result is Result.Ok) onChanged()
        return result
    }

    /** Xóa thư mục: ghi chú bên trong chuyển ra "Không thư mục", không bị xóa. */
    suspend fun delete(id: String): Int {
        val uid = auth.uid
        val moved = notes.moveFolder(id, null)
        db.withTransaction {
            val current = folderDao.get(uid, id) ?: return@withTransaction
            folderDao.upsert(current.copy(
                isDeleted = true, dirty = current.version > 0,
                updatedAt = maxOf(System.currentTimeMillis(), current.updatedAt + 1),
            ))
            folderDao.dropDeleted(uid) // chưa từng lên máy chủ thì xóa hẳn ngay
            db.spaceLocalDao().deleteFolderLinksByFolder(uid, id)
        }
        onChanged()
        return moved
    }

    suspend fun moveNote(note: NoteEntity, folderId: String?) {
        if (note.folderId != folderId) notes.save(note.copy(folderId = folderId))
    }

    companion object {
        const val MAX_NAME = 40
        const val PALETTE_SIZE = 8
        fun clean(name: String) = name.trim().replace(Regex("\\s+"), " ").take(MAX_NAME)

        /** Màu mặc định ổn định theo tên/id cho thư mục chưa chọn màu. */
        fun defaultColor(key: String) = key.trim().lowercase().hashCode().absoluteValue % PALETTE_SIZE

        fun hexOf(index: Int): String = AppDatabase.FOLDER_COLORS[index.mod(PALETTE_SIZE)]

        /** "#RRGGBB" → chỉ số bảng màu gần nhất (máy khác có thể gửi màu ngoài bảng). */
        fun colorIndex(hex: String?, fallbackKey: String): Int {
            val rgb = hex?.removePrefix("#")?.take(6)?.toIntOrNull(16) ?: return defaultColor(fallbackKey)
            fun dist(other: String): Int {
                val o = other.removePrefix("#").toInt(16)
                val dr = (rgb shr 16 and 255) - (o shr 16 and 255)
                val dg = (rgb shr 8 and 255) - (o shr 8 and 255)
                val db = (rgb and 255) - (o and 255)
                return dr * dr + dg * dg + db * db
            }
            return AppDatabase.FOLDER_COLORS.indices.minBy { dist(AppDatabase.FOLDER_COLORS[it]) }
        }
    }
}
