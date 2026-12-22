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
    private var externalWatchJob: Job? = null
    private fun observeReminder(id: String) {
        if (reminderJob != null) return
        reminderJob = viewModelScope.launch {
            container.db.noteDao().reminder(owner, id).collect { reminderAt = it }
        }
    }
    /**
     * Đồng bộ lại nội dung trình soạn khi bản ghi trong Room được cập nhật từ màn hình khác
     * (ví dụ: nối thêm ý thiếu từ màn Đối chiếu của Buổi rồi bấm Quay lại), giữ nguyên con trỏ và không đè chữ đang gõ.
     */
    private fun observeExternalNote(id: String) {
        if (externalWatchJob != null) return
        externalWatchJob = viewModelScope.launch {
            container.notes.observe(owner, id).collect { latest ->
                if (latest == null) return@collect
                saveLock.withLock {
                    val base = saved ?: return@withLock
                    if (latest.updatedAt > base.updatedAt && !latest.isDeleted) {
                        val hasUnsavedTyping = title.trim() != base.title || content.text != base.content
                        saved = latest
                        folderId = latest.folderId
                        pinned = latest.pinned
                        access = latest.access
                        sharedBy = latest.sharedBy
                        if (!hasUnsavedTyping) {
                            title = latest.title
                            val keepCursor = content.selection.end.coerceAtMost(latest.content.length)
                            content = TextFieldValue(
                                latest.content,
                                androidx.compose.ui.text.TextRange(keepCursor),
                            )
                        }
                    }
                }
            }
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

    /** owner | edit | view. Ghi chú người khác chia sẻ thì có thêm tên người chia sẻ. */
    var access by mutableStateOf(NoteEntity.ACCESS_OWNER)
        private set
    var sharedBy by mutableStateOf<String?>(null)
        private set
    val isShared get() = access != NoteEntity.ACCESS_OWNER
    val readOnly get() = access == NoteEntity.ACCESS_VIEW

    /** Chỉ chủ ghi chú (đã đăng nhập) mới chia sẻ được. */
    val canShare get() = owner.isNotEmpty() && !isShared
    val shareUi = ShareUiState()

    /** Ghi chú có người cùng xem/sửa: hiện dải chia sẻ kèm nút Cập nhật. */
    val sharedWithOthers get() = isShared || !shareUi.shares.isNullOrEmpty()
    var refreshing by mutableStateOf(false)
        private set
    /** Không còn quyền xem ghi chú (sau khi cập nhật): màn hình tự đóng. */
    var gone by mutableStateOf(false)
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
                access = it.access
                sharedBy = it.sharedBy
                observeReminder(it.id)
                observeExternalNote(it.id)
                // Ghi chú của mình đã lên máy chủ: hỏi xem đang chia sẻ cho ai (lỗi mạng thì bỏ qua).
                if (canShare && it.version > 0) launch {
                    runCatching { shareUi.shares = container.shares.list(it.id) }
                }
                // Ghi chú người khác chia sẻ: xem họ có giao việc cho mình qua agent thư ký không.
                if (it.sharedBy != null) launch {
                    runCatching { assignedTasks = container.agents.assigned(it.id) }
                }
                // Kết quả agent còn chờ xử lý (của điều phối viên thì xem ở "Hỏi agent") (agent chạy xong lúc đã đóng ghi chú): hiện lại thẻ gợi ý.
                if (canUseAgent && it.version > 0) launch {
                    runCatching { container.agents.suggestions(it.id).firstOrNull { o -> o.agent != "dieu-phoi" } }
                        .getOrNull()?.let { output ->
                            if (agent == AgentUi.Idle) { agentKind = AgentKind.of(output.agent); agent = AgentUi.Result(output) }
                        }
                }
            }
            loaded = true
        }
    }

    /**
     * Cập nhật ghi chú đang chia sẻ: gửi phần mình vừa sửa, nhận bản mới nhất của những người cùng
     * xem/sửa rồi hiện lên trình soạn thảo. Dùng chung lượt đồng bộ của app (chỉ gửi/nhận phần thay đổi).
     */
    fun refreshShared() {
        if (refreshing) return
        saveJob?.cancel()
        viewModelScope.launch {
            refreshing = true
            try {
                val id = (saveNow() ?: saved)?.id ?: return@launch
                val before = title to content.text
                try {
                    container.sync.sync()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Lỗi đã được ghi vào syncState.
                }
                container.sync.state.value.error?.let {
                    _messages.tryEmit("Chưa cập nhật được: $it")
                    return@launch
                }
                val latest = container.notes.get(id)
                if (latest == null || latest.isDeleted) {
                    deleted = true
                    gone = true
                    return@launch
                }
                if ((title to content.text) != before) {
                    // Người dùng gõ tiếp trong lúc cập nhật: không ghi đè phần đang gõ.
                    _messages.tryEmit("Đã gửi thay đổi. Bấm Cập nhật lần nữa để nhận bản mới nhất")
                    scheduleSave()
                    return@launch
                }
                val changed = latest.title != title.trim() || latest.content != content.text
                if (changed) {
                    history.record(draft())
                    title = latest.title
                    val end = content.selection.end.coerceAtMost(latest.content.length)
                    content = TextFieldValue(latest.content, androidx.compose.ui.text.TextRange(end))
                }
                saved = latest
                access = latest.access
                sharedBy = latest.sharedBy
                if (!latest.isShared) runCatching { shareUi.shares = container.shares.list(id) }
                _messages.tryEmit(if (changed) "Đã cập nhật nội dung mới" else "Ghi chú đã là bản mới nhất")
            } finally {
                refreshing = false
            }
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
        if (value == title || readOnly) return
        history.record(draft(), "title")
        title = value
        scheduleSave()
    }
    fun onFolderChange(value: String?) { folderId = value; scheduleSave() }
    fun togglePin() { pinned = !pinned; scheduleSave() }

    fun onContentChange(value: TextFieldValue) {
        val textChanged = value.text != content.text
        if (textChanged && readOnly) return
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
        if (readOnly) {
            _messages.tryEmit("Bạn chỉ được xem ghi chú này")
            return
        }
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
        container.notes.save(note).also {
            saved = it
            observeReminder(it.id)
            observeExternalNote(it.id)
        }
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

    // ----- Chia sẻ -----

    /** Mở hộp thoại chia sẻ: lưu ghi chú rồi tải danh sách người được chia sẻ. */
    fun openSharing() {
        saveJob?.cancel()
        shareUi.open = true
        shareUi.error = null
        viewModelScope.launch {
            val note = saveNow()
            if (note == null) {
                shareUi.open = false
                _messages.tryEmit("Hãy viết gì đó trước khi chia sẻ")
                return@launch
            }
            shareUi.run {
                if (note.version == 0L) shares = emptyList()
                else call { shares = container.shares.list(note.id) }
            }
        }
    }

    fun invite(email: String, edit: Boolean) = viewModelScope.launch {
        val note = saveNow() ?: return@launch
        shareUi.run {
            call {
                val share = container.shares.invite(note, email, edit)
                shares = shares.orEmpty().filter { it.uid != share.uid } + share
                _messages.tryEmit("Đã chia sẻ cho ${share.displayName ?: share.email ?: email}")
            }
        }
    }

    fun changeRole(share: com.example.notecraft.data.remote.NoteShare, edit: Boolean) = viewModelScope.launch {
        val note = saved ?: return@launch
        val email = share.email ?: return@launch
        shareUi.run {
            call {
                val updated = container.shares.invite(note, email, edit)
                shares = shares.orEmpty().map { if (it.uid == updated.uid) updated else it }
            }
        }
    }

    fun unshare(share: com.example.notecraft.data.remote.NoteShare) = viewModelScope.launch {
        val note = saved ?: return@launch
        shareUi.run {
            call {
                container.shares.remove(note.id, share.uid)
                shares = shares.orEmpty().filter { it.uid != share.uid }
            }
        }
    }

    /** Người nhận rời khỏi ghi chú được chia sẻ (cần mạng). */
    fun leave(onDone: () -> Unit) {
        saveJob?.cancel()
        viewModelScope.launch {
            val note = saveNow() ?: saved ?: return@launch
            try {
                container.shares.leave(note)
                deleted = true
                onDone()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(e.message ?: "Không rời được ghi chú. Hãy thử lại.")
            }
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
        _messages.tryEmit("Đã tắt lịch nhắc")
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

    fun attachAudio(link: String) = viewModelScope.launch {
        if (owner != container.auth.uid || deleted) return@launch
        insertText(link)
        saveNow()
        _messages.tryEmit(if (owner.isEmpty()) "Đã lưu bản ghi âm trên máy" else "Đã thêm bản ghi âm · Chờ đồng bộ")
    }

    // ----- Agent học tập -----

    /** Agent chạy trên máy chủ nên cần đăng nhập; ghi chú chỉ xem thì không thêm được kết quả. */
    val canUseAgent get() = owner.isNotEmpty() && !readOnly
    var agent by mutableStateOf<AgentUi>(AgentUi.Idle)
        private set
    var agentOpen by mutableStateOf(false)
    /** Việc được giao cho mình trong ghi chú này (ghi chú được chia sẻ). */
    var assignedTasks by mutableStateOf<List<com.example.notecraft.data.remote.AssignedTask>>(emptyList())
    /** Id ghi chú đang mở (ghi chú mới có id sau lần lưu đầu). */
    val currentNoteId get() = saved?.id ?: noteId
    var agentKind by mutableStateOf(AgentKind.Study)
        private set
    private var agentJob: Job? = null

    /** Mở bảng của một agent. Đang chạy hoặc có kết quả chờ xử lý thì giữ nguyên, để không mất kết quả. */
    fun openAgent(kind: AgentKind) {
        if (agent is AgentUi.Idle || agent is AgentUi.Failed) {
            if (kind != agentKind) agent = AgentUi.Idle
            agentKind = kind
        }
        agentOpen = true
    }

    /** Giao việc cho agent. Chạy trong viewModelScope nên đóng bảng agent không dừng việc theo dõi. */
    fun startAgent() {
        if (agentJob?.isActive == true) return
        saveJob?.cancel()
        agentJob = viewModelScope.launch {
            val note = saveNow() ?: saved
            if (note == null || (note.title.isBlank() && note.content.isBlank())) {
                agent = AgentUi.Failed("Hãy viết nội dung ghi chú trước khi nhờ agent.")
                return@launch
            }
            agent = AgentUi.Running(emptyList())
            val topic = note.title.ifBlank { "ghi chú này" }
            try {
                val kind = agentKind
                container.agents.run(kind.id, note.id, "${kind.request} \"$topic\"").collect { event ->
                    when (event) {
                        is com.example.notecraft.data.AgentEvent.Started -> Unit
                        is com.example.notecraft.data.AgentEvent.Step -> {
                            val steps = (agent as? AgentUi.Running)?.steps.orEmpty()
                            agent = AgentUi.Running(steps + event.step)
                        }
                        is com.example.notecraft.data.AgentEvent.Finished -> {
                            val run = event.run
                            agent = run.output?.let { AgentUi.Result(it) }
                                ?: AgentUi.Failed(agentFailure(run.status, run.reason))
                            if (!agentOpen && run.output != null) _messages.tryEmit("${kind.title} đã có gợi ý cho ghi chú này")
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                agent = AgentUi.Failed(e.message ?: "Không chạy được agent.")
            }
        }
    }

    /**
     * Chấp nhận: báo máy chủ trước, thành công mới đổi ghi chú. Học tập: thêm câu hỏi ôn vào cuối.
     * Kiểm tra: áp dụng các đề xuất [edits] người dùng đã chọn (đoạn nào không còn khớp thì bỏ qua).
     */
    fun acceptAgent(
        output: com.example.notecraft.data.remote.AgentOutput,
        approval: AgentApproval,
    ) = viewModelScope.launch {
        try {
            val ids = (approval.edits.map { it.id } + approval.tasks.map { it.id } + approval.reminders.map { it.id })
            container.agents.decide(output.id, accepted = true, approvedIds = ids)
            val edits = approval.edits
            val message = if (output.agent == AgentKind.Secretary.id) {
                val parts = mutableListOf<String>()
                if (approval.tasks.isNotEmpty()) {
                    val markdown = tasksMarkdown(approval.tasks)
                    edit { value ->
                        val text = value.text.trimEnd() + "\n\n" + markdown + "\n"
                        TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length))
                    }
                    parts += "ghi ${approval.tasks.size} việc vào ghi chú"
                }
                val times = approval.reminders.mapNotNull { parseInstant(it.at) }
                if (times.isNotEmpty()) {
                    // schedule() thay cả bộ lịch: gộp với mọi mốc nhắc đang có của ghi chú.
                    val keep = currentNoteId?.let { container.reminders.upcoming(it, reminderAt) }.orEmpty()
                    setReminders(keep + times).join()
                    parts += "đặt ${times.size} lời nhắc"
                }
                "Đã " + parts.joinToString(" và ")
            } else if (output.agent == AgentKind.Check.id) {
                var skipped = 0
                edit { value ->
                    val (text, miss) = applyEdits(value.text, edits)
                    skipped = miss
                    TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length))
                }
                val applied = edits.size - skipped
                if (skipped == 0) "Đã áp dụng $applied sửa"
                else "Đã áp dụng $applied sửa, bỏ qua $skipped vì ghi chú đã đổi"
            } else {
                val markdown = output.content.toMarkdown()
                edit { value ->
                    val text = value.text.trimEnd() + "\n\n" + markdown + "\n"
                    TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length))
                }
                "Đã thêm câu hỏi ôn vào cuối ghi chú"
            }
            agent = AgentUi.Idle
            agentOpen = false
            _messages.tryEmit(message)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _messages.tryEmit(e.message ?: "Chưa lưu được lựa chọn. Hãy thử lại.")
        }
    }

    fun dismissAgent(output: com.example.notecraft.data.remote.AgentOutput) = viewModelScope.launch {
        try {
            container.agents.decide(output.id, accepted = false)
            agent = AgentUi.Idle
            agentOpen = false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _messages.tryEmit(e.message ?: "Chưa lưu được lựa chọn. Hãy thử lại.")
        }
    }

    fun export(resolver: ContentResolver, uri: Uri) = viewModelScope.launch {
        runCatching { Files.writeText(resolver, uri, NoteText.toMarkdownFile(title, content.text)) }
            .onSuccess { _messages.tryEmit("Đã xuất file .md") }
            .onFailure { _messages.tryEmit("Xuất file thất bại: ${it.message}") }
    }
}
