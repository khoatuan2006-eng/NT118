package com.example.notecraft.ui.editor

import android.content.ContentResolver
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.notecraft.AppContainer
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.util.Files
import com.example.notecraft.util.NoteText
import com.example.notecraft.util.insert
import com.example.notecraft.util.prefixLine
import com.example.notecraft.util.wrap
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Soạn ghi chú: tự lưu sau 0,8 giây ngừng gõ và khi rời màn hình. */
class NoteEditorViewModel(
    private val container: AppContainer,
    handle: SavedStateHandle,
) : ViewModel() {

    internal val owner = container.auth.uid
    private val noteId: String? = handle["noteId"]
    private var saved: NoteEntity? = null
    private var deleted = false
    private var saveJob: Job? = null
    private var reminderJob: Job? = null
    private fun observeReminder(id: String) {
        if (reminderJob != null) return
        reminderJob = viewModelScope.launch {
            container.db.noteDao().reminder(owner, id).collect { reminderAt = it }
        }
    }
    private val saveLock = Mutex()

    var title by mutableStateOf("")
        private set
    var content by mutableStateOf(TextFieldValue(""))
        private set
    // Ghi chú mới tạo từ trong một thư mục thì nằm sẵn trong thư mục đó.
    var folderId by mutableStateOf(if (noteId == null) handle.get<String>("folder")?.takeIf(String::isNotBlank) else null)
        private set
    var pinned by mutableStateOf(false)
        private set
    var reminderAt by mutableStateOf<Long?>(null)
        private set
    var loaded by mutableStateOf(noteId == null)
        private set

    val isNew get() = saved == null
    val folders: StateFlow<List<com.example.notecraft.data.Folder>> = container.folders.observe(owner)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun createFolder(name: String, color: Int) = container.folders.create(name, color)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val messages: SharedFlow<String> = _messages

    init {
        if (noteId != null) viewModelScope.launch {
            container.notes.get(noteId)?.takeIf { !it.isDeleted }?.let {
                saved = it
                title = it.title
                content = TextFieldValue(it.content)
                folderId = it.folderId
                pinned = it.pinned
                reminderAt = it.reminderAt
                observeReminder(it.id)
            }
            loaded = true
        }
    }

    private val history = EditHistory()
    val canUndo get() = history.canUndo
    val canRedo get() = history.canRedo
    private fun draft() = Draft(title, content.copy(composition = null))

    fun navigateHistory(redo: Boolean) {
        val target = history.move(draft(), redo) ?: return
        title = target.title
        content = target.content
        scheduleSave()
    }

    fun onTitleChange(value: String) {
        if (value == title) return
        history.record(draft(), "title")
        title = value
        scheduleSave()
    }
    fun onFolderChange(value: String?) { folderId = value; scheduleSave() }
    fun togglePin() { pinned = !pinned; scheduleSave() }

    fun onContentChange(value: TextFieldValue) {
        val textChanged = value.text != content.text
        if (textChanged) {
            val typing = when {
                !content.selection.collapsed -> null
                value.text.length == content.text.length + 1 -> "type"
                value.text.length == content.text.length - 1 -> "erase"
                else -> null
            }
            history.record(draft(), typing)
        } else if (value.selection != content.selection) history.separate()
        content = value
        if (textChanged) scheduleSave()
    }

    // Thanh công cụ Markdown
    fun insertSpeech(text: String) = edit { it.insertSpeech(text) }

    fun bold() = edit { it.wrap("**", placeholder = "chữ đậm") }
    fun italic() = edit { it.wrap("*", placeholder = "chữ nghiêng") }
    fun code() = edit { it.wrap("`", placeholder = "code") }
    fun heading() = edit { it.prefixLine("## ") }
    fun bullet() = edit { it.prefixLine("- ") }
    fun checklist() = edit { it.prefixLine("- [ ] ") }
    fun quote() = edit { it.prefixLine("> ") }
    fun strike() = edit { it.wrap("~~", placeholder = "gạch ngang") }
    fun numbered() = edit { it.prefixLine("1. ") }
    fun link() = edit { it.wrap("[", "](https://)", placeholder = "liên kết") }
    fun table() = edit { it.insert("\n\n| Cột 1 | Cột 2 |\n| --- | --- |\n|  |  |\n\n") }
    fun divider() = edit { it.insert("\n\n---\n\n") }

    /** Chèn công thức LaTeX (từ màn hình công thức) tại vị trí con trỏ. */
    fun insertLatex(latex: String) = edit { it.insert("$$${latex.trim()}$$") }

    /** Chèn văn bản (câu trả lời của chatbot) tại con trỏ, trên dòng riêng. */
    fun insertText(text: String) = edit { it.insert("\n\n${text.trim()}\n\n") }

    /** Lưu ghi chú (nếu cần) rồi trả về id để mở chatbot. null nếu ghi chú còn trống. */
    fun saveThen(onSaved: (String?) -> Unit) {
        saveJob?.cancel()
        viewModelScope.launch { onSaved(saveNow()?.id) }
    }

    private fun edit(transform: (TextFieldValue) -> TextFieldValue) {
        val next = transform(content)
        if (next.text == content.text) return
        history.record(draft())
        content = next
        scheduleSave()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(800)
            saveNow()
        }
    }

    /** Lưu nếu có thay đổi. Ghi chú mới còn trống thì không lưu. */
    private suspend fun saveNow(): NoteEntity? = saveLock.withLock {
        if (deleted || owner != container.auth.uid) return null
        val base = saved
        val text = content.text
        if (base == null && title.isBlank() && text.isBlank()) return null
        if (base != null && base.title == title.trim() && base.content == text &&
            base.folderId == folderId && base.pinned == pinned
        ) return base

        val note = (base ?: NoteEntity(userId = owner)).copy(
            title = title.trim(),
            content = text,
            folderId = folderId,
            pinned = pinned,
        )
        container.notes.save(note).also { saved = it }
    }

    fun saveAndClose(onDone: () -> Unit) {
        saveJob?.cancel()
        viewModelScope.launch {
            saveNow()
            onDone()
        }
    }

    fun delete(onDone: () -> Unit) {
        saveJob?.cancel()
        viewModelScope.launch {
            val latest = saveNow()
            if (latest != null && container.notes.delete(latest) == null) {
                _messages.tryEmit("Ghi chú đã thay đổi. Hãy mở lại trước khi xóa.")
                return@launch
            }
            deleted = true
            onDone()
        }
    }

    fun setReminders(times: List<Long>) = viewModelScope.launch {
        val note = saveNow()
        if (note == null) {
            _messages.tryEmit("Hãy viết gì đó trước khi đặt nhắc")
            return@launch
        }
        val upcoming = times.filter { it > System.currentTimeMillis() }
        if (upcoming.isEmpty()) {
            _messages.tryEmit("Thời điểm nhắc đã qua, hãy chọn lại")
            return@launch
        }
        container.reminders.schedule(note.id, upcoming)
        observeReminder(note.id)
        reminderAt = upcoming.min()
        _messages.tryEmit(
            if (upcoming.size == 1) "Sẽ nhắc lúc ${NoteText.formatTime(upcoming[0])}"
            else "Đã đặt ${upcoming.size} lần nhắc, lần đầu lúc ${NoteText.formatTime(upcoming.min())}"
        )
    }

    fun cancelReminder() = viewModelScope.launch {
        saved?.let { container.reminders.cancel(it.id) }
        reminderAt = null
        _messages.tryEmit("Đã tắt nhắc ôn tập")
    }

    fun exportName() = NoteText.fileName(title)

    fun attachPhoto(context: android.content.Context, file: java.io.File) = viewModelScope.launch {
        try {
            val link = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                storePhoto(context, owner, file)
            }
            if (owner == container.auth.uid && !deleted) {
                insertText(link)
                saveNow()
                _messages.tryEmit(if (owner.isEmpty()) "Đã lưu ảnh trên máy" else "Đã thêm ảnh · Chờ đồng bộ")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _messages.tryEmit("Không thể lưu ảnh chụp")
        } finally {
            file.delete()
        }
    }

    fun export(resolver: ContentResolver, uri: Uri) = viewModelScope.launch {
        runCatching { Files.writeText(resolver, uri, NoteText.toMarkdownFile(title, content.text)) }
            .onSuccess { _messages.tryEmit("Đã xuất file .md") }
            .onFailure { _messages.tryEmit("Xuất file thất bại: ${it.message}") }
    }
}
