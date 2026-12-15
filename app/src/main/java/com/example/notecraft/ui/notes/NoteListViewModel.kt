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
    val category = MutableStateFlow<String?>(null)   // null = tất cả

    val notes: StateFlow<List<NoteEntity>> =
        combine(container.notes.userId, query, category) { uid, q, c -> Triple(uid, q, c) }
            .flatMapLatest { (uid, q, c) -> container.notes.observeNotes(uid, q, c) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val categories: StateFlow<List<String>> = container.notes.observeCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val user = container.auth.user
    val syncState = container.sync.state

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val messages: SharedFlow<String> = _messages

    fun setPinned(note: NoteEntity, pinned: Boolean) = viewModelScope.launch {
        container.notes.setPinned(note, pinned)
    }

    suspend fun delete(note: NoteEntity) = container.notes.delete(note)

    fun trash(uid: String) = container.notes.observeTrash(uid)

    suspend fun restore(note: NoteEntity) = container.notes.restore(note) != null

    fun import(resolver: ContentResolver, uris: List<Uri>) = viewModelScope.launch {
        var ok = 0
        for (uri in uris) {
            runCatching {
                container.notes.importMarkdown(Files.displayName(resolver, uri), Files.readText(resolver, uri))
            }.onSuccess { ok++ }
        }
        val failed = uris.size - ok
        _messages.tryEmit(if (failed == 0) "Đã nhập $ok ghi chú" else "Đã nhập $ok ghi chú, lỗi $failed file")
    }
}
