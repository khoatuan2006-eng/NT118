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

/** Một thư mục hiển thị trên giao diện. [color] là chỉ số trong bảng màu thư mục. */
data class Folder(val name: String, val color: Int, val count: Int)

/**
 * Thư mục = tên lưu ở [NoteEntity.category] (đồng bộ qua server) + dòng ở bảng folders
 * (giữ thư mục rỗng và màu, chỉ trên máy). Danh sách hiện là hợp của cả hai nguồn.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FolderRepository(
    private val db: AppDatabase,
    private val auth: AuthRepository,
    private val notes: NoteRepository,
) {
    private val folderDao = db.folderDao()
    private val noteDao = db.noteDao()

    val folders: Flow<List<Folder>> = notes.userId.flatMapLatest(::observe)

    fun observe(uid: String): Flow<List<Folder>> =
        combine(folderDao.observe(uid), noteDao.folderCounts(uid)) { saved, counts ->
            val count = counts.associate { it.name to it.count }
            val color = saved.associate { it.name to it.color }
            (color.keys + count.keys)
                .map { Folder(it, color[it] ?: defaultColor(it), count[it] ?: 0) }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }

    sealed interface Result {
        data object Ok : Result
        data object Blank : Result
        data object Exists : Result
    }

    suspend fun create(name: String, color: Int): Result {
        val clean = clean(name)
        if (clean.isEmpty()) return Result.Blank
        val uid = auth.uid
        return db.withTransaction {
            if (exists(uid, clean)) Result.Exists
            else Result.Ok.also { folderDao.upsert(FolderEntity(uid, clean, color)) }
        }
    }

    /** Đổi tên và/hoặc màu. Đổi tên thì mọi ghi chú trong thư mục đi theo. */
    suspend fun edit(old: String, name: String, color: Int): Result {
        val clean = clean(name)
        if (clean.isEmpty()) return Result.Blank
        val uid = auth.uid
        val renamed = clean != old
        val result = db.withTransaction {
            if (renamed && !clean.equals(old, ignoreCase = true) && exists(uid, clean)) return@withTransaction Result.Exists
            folderDao.delete(uid, old)
            folderDao.upsert(FolderEntity(uid, clean, color))
            Result.Ok
        }
        if (result == Result.Ok && renamed) notes.moveFolder(old, clean)
        return result
    }

    /** Xóa thư mục: ghi chú bên trong chuyển ra "Không thư mục", không bị xóa. */
    suspend fun delete(name: String): Int {
        val moved = notes.moveFolder(name, "")
        folderDao.delete(auth.uid, name)
        return moved
    }

    suspend fun moveNote(note: NoteEntity, folder: String) {
        if (note.category != folder) notes.save(note.copy(category = folder))
    }

    private suspend fun exists(uid: String, name: String) =
        folderDao.get(uid, name) != null || noteDao.inCategory(uid, name).isNotEmpty()

    companion object {
        const val MAX_NAME = 40
        fun clean(name: String) = name.trim().replace(Regex("\\s+"), " ").take(MAX_NAME)
        /** Màu mặc định ổn định theo tên, cho thư mục đến từ máy khác (chưa chọn màu). */
        fun defaultColor(name: String) = name.trim().lowercase().hashCode().absoluteValue % PALETTE_SIZE
        const val PALETTE_SIZE = 8
    }
}
