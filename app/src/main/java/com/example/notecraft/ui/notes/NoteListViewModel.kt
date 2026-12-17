package com.example.notecraft.ui.notes

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.notecraft.AppContainer
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.util.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class NoteListViewModel(private val container: AppContainer) : ViewModel() {

    val query = MutableStateFlow("")
    val category = MutableStateFlow<String?>(null)   // id thư mục đang xem, null = tất cả

    /** null = đang tải lần đầu (không hiện "chưa có ghi chú" nhầm khi mở app). */
    val notes: StateFlow<List<NoteEntity>?> =
        combine(container.notes.userId, query, category) { uid, q, c -> Triple(uid, q, c) }
            .flatMapLatest { (uid, q, c) -> container.notes.observeNotes(uid, q, c) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Thư mục kèm số ghi chú và màu. [category] đang chọn là id một thư mục. */
    val folders: StateFlow<List<com.example.notecraft.data.Folder>> = container.folders.folders
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val total: StateFlow<Int> = container.notes.userId.flatMapLatest { container.db.noteDao().countNotes(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val user = container.auth.user
    val syncState = container.sync.state

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val messages: SharedFlow<String> = _messages

    init {
        // Dọn thùng rác quá 30 ngày mỗi khi mở app hoặc đổi tài khoản (máy chủ cũng tự dọn phía nó).
        viewModelScope.launch { container.notes.userId.collect { container.notes.purgeExpired() } }
    }

    fun setPinned(note: NoteEntity, pinned: Boolean) = viewModelScope.launch {
        container.notes.setPinned(note, pinned)
    }

    suspend fun delete(note: NoteEntity) = container.notes.delete(note)

    fun trash(uid: String) = container.notes.observeTrash(uid)

    suspend fun restore(note: NoteEntity) = container.notes.restore(note) != null

    /** Khôi phục nhiều ghi chú; trả về số ghi chú khôi phục được (ghi chú vừa đổi ở máy khác bị bỏ qua). */
    suspend fun restore(notes: List<NoteEntity>) = notes.count { container.notes.restore(it) != null }

    /** Xóa vĩnh viễn; trả về số ghi chú đã xóa. */
    suspend fun purge(notes: List<NoteEntity>) = container.notes.purge(notes)

    suspend fun createFolder(name: String, color: Int) = container.folders.create(name, color)
    suspend fun editFolder(id: String, name: String, color: Int) = container.folders.edit(id, name, color)

    fun deleteFolder(folder: com.example.notecraft.data.Folder) = viewModelScope.launch {
        val moved = container.folders.delete(folder.id)
        if (category.value == folder.id) category.value = null
        val name = folder.name
        _messages.tryEmit(if (moved == 0) "Đã xóa thư mục \"$name\"" else "Đã xóa thư mục \"$name\", $moved ghi chú chuyển ra ngoài")
    }

    fun moveNote(note: NoteEntity, folderId: String?) = viewModelScope.launch {
        container.folders.moveNote(note, folderId)
        val name = folders.value.firstOrNull { it.id == folderId }?.name
        _messages.tryEmit(if (name == null) "Đã bỏ ghi chú khỏi thư mục" else "Đã chuyển vào \"$name\"")
    }

    fun import(resolver: ContentResolver, uris: List<Uri>) = viewModelScope.launch {
        var ok = 0
        val folderId = container.folders.ensure("Đã nhập")
        for (uri in uris) {
            runCatching {
                container.notes.importMarkdown(Files.displayName(resolver, uri), Files.readText(resolver, uri), folderId)
            }.onSuccess { ok++ }
        }
        val failed = uris.size - ok
        _messages.tryEmit(if (failed == 0) "Đã nhập $ok ghi chú" else "Đã nhập $ok ghi chú, lỗi $failed file")
    }
}
