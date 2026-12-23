package com.example.notecraft.ui.notes

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.notecraft.AppContainer
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.local.SHARED_FILTER
import com.example.notecraft.data.local.SpaceFolderLinkEntity
import com.example.notecraft.data.remote.NoteRoom
import com.example.notecraft.util.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class NoteListViewModel(private val container: AppContainer) : ViewModel() {

    val query = MutableStateFlow("")
    /** id thư mục đang xem; null = tất cả; [SHARED_FILTER] = ghi chú người khác chia sẻ. */
    val category = MutableStateFlow<String?>(null)

    /** null = đang tải lần đầu (không hiện "chưa có ghi chú" nhầm khi mở app). */
    val notes: StateFlow<List<NoteEntity>?> =
        combine(container.notes.userId, query, category) { uid, q, c -> Triple(uid, q, c) }
            .flatMapLatest { (uid, q, c) -> container.notes.observeNotes(uid, q, c) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Thư mục kèm số ghi chú và màu. [category] đang chọn là id một thư mục. */
    val folders: StateFlow<List<com.example.notecraft.data.Folder>> = container.folders.folders
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Ánh xạ thư mục -> danh sách phòng nhóm đã liên kết (lọc bỏ thư mục đã xóa). */
    val spaceLinksByFolder: StateFlow<Map<String, List<SpaceFolderLinkEntity>>> =
        combine(
            container.notes.userId.flatMapLatest { uid ->
                if (uid.isEmpty()) flowOf(emptyList()) else container.spaces.observeFolderLinks(uid)
            },
            container.folders.folders,
        ) { links, activeFolders ->
            val validIds = activeFolders.map { it.id }.toSet()
            links.filter { it.folderId in validIds }.groupBy { it.folderId }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Ghi chú → các phòng đang có ghi chú đó, để thẻ hiện dấu nhóm. */
    val noteRooms: StateFlow<Map<String, List<NoteRoom>>> = container.notes.userId
        .flatMapLatest { uid -> if (uid.isEmpty()) flowOf(emptyMap()) else container.spaces.observeNoteRooms(uid) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Gọi mỗi lần quay lại danh sách: người dùng có thể vừa gắn, gỡ ghi chú hoặc rời phòng. Mất mạng thì giữ bản cũ. */
    fun refreshNoteRooms() = viewModelScope.launch {
        try {
            container.spaces.refreshNoteRooms()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    val total: StateFlow<Int> = container.notes.userId.flatMapLatest { container.db.noteDao().countNotes(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val sharedCount: StateFlow<Int> = container.notes.userId.flatMapLatest { container.db.noteDao().countShared(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Đang cập nhật do người dùng kéo xuống ở mục "Được chia sẻ với tôi". */
    val refreshing = MutableStateFlow(false)

    /** Nhận ngay ghi chú người khác vừa chia sẻ, đổi quyền hoặc vừa sửa (không chờ lần đồng bộ định kỳ). */
    fun refreshShared() = viewModelScope.launch {
        if (container.auth.uid.isEmpty()) return@launch
        if (refreshing.value) return@launch
        refreshing.value = true
        try {
            container.sync.sync()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Lỗi đã được ghi vào syncState.
        } finally {
            refreshing.value = false
        }
        val error = container.sync.state.value.error
        _messages.tryEmit(if (error == null) "Đã cập nhật ghi chú được chia sẻ" else "Chưa cập nhật được: $error")
    }

    val user = container.auth.user
    val syncState = container.sync.state

    /** Đang tải ghi chú về máy lần đầu sau khi đăng nhập; null = chưa biết. */
    val firstSync: StateFlow<Boolean?> = container.sync.firstSync
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val messages: SharedFlow<String> = _messages

    init {
        // Dọn thùng rác quá 30 ngày mỗi khi mở app hoặc đổi tài khoản (máy chủ cũng tự dọn phía nó).
        viewModelScope.launch {
            container.notes.userId.collect { uid ->
                container.notes.purgeExpired()
                if (uid.isNotEmpty()) {
                    launch { runCatching { container.spaces.refreshFolderLinks() } }
                }
            }
        }
    }

    fun setPinned(note: NoteEntity, pinned: Boolean) = viewModelScope.launch {
        container.notes.setPinned(note, pinned)
    }

    suspend fun delete(note: NoteEntity) = container.notes.delete(note)

    /** Rời khỏi ghi chú người khác chia sẻ (cần mạng, không hoàn tác được). */
    fun leave(note: NoteEntity) = viewModelScope.launch {
        try {
            container.shares.leave(note)
            _messages.tryEmit("Đã rời khỏi \"${com.example.notecraft.util.NoteText.displayTitle(note.title)}\"")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _messages.tryEmit(e.message ?: "Không rời được ghi chú. Hãy thử lại.")
        }
    }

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
