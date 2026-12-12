package com.example.notecraft.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.notecraft.AppContainer
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.AiException
import com.example.notecraft.data.remote.NoteContext
import com.example.notecraft.data.remote.Turn
import kotlinx.coroutines.launch

data class ChatMessage(
    val id: Long,
    val fromUser: Boolean,
    val text: String,
    val isError: Boolean = false,
)

/**
 * Chatbot Gemini. Mở từ một ghi chú (noteId != null) thì ghi chú được gửi kèm làm ngữ cảnh,
 * mở từ danh sách thì hỏi đáp chung.
 */
class ChatViewModel(
    private val container: AppContainer,
    handle: SavedStateHandle,
) : ViewModel() {

    private val noteId: String? = handle["noteId"]
    private var nextId = 0L

    var note by mutableStateOf<NoteEntity?>(null)
        private set
    val messages = mutableStateListOf<ChatMessage>()
    var input by mutableStateOf("")
    var loading by mutableStateOf(false)
        private set

    val hasNote get() = noteId != null

    init {
        if (noteId != null) viewModelScope.launch {
            note = container.notes.get(noteId)?.takeIf { !it.isDeleted }
        }
    }

    fun send(text: String = input) {
        val message = text.trim()
        if (message.isEmpty() || loading) return
        input = ""
        val history = history()
        add(fromUser = true, message)
        run {
            container.ai.chat(message, history, noteContext())
        }
    }

    /** Nút "Tóm tắt ghi chú": gọi API tóm tắt riêng để kết quả có cấu trúc ổn định. */
    fun summarize() {
        val current = note ?: return
        if (loading) return
        if (current.content.isBlank()) {
            add(fromUser = false, "Ghi chú đang trống, chưa có gì để tóm tắt.", isError = true)
            return
        }
        add(fromUser = true, "Tóm tắt ghi chú này")
        run { container.ai.summarize(current.title, current.content) }
    }

    fun clear() {
        if (!loading) messages.clear()
    }

    private fun run(call: suspend () -> String) {
        loading = true
        viewModelScope.launch {
            try {
                add(fromUser = false, call())
            } catch (e: AiException) {
                add(fromUser = false, e.message ?: "Lỗi không rõ", isError = true)
            } catch (e: Exception) {
                add(fromUser = false, "Lỗi: ${e.message ?: e.javaClass.simpleName}", isError = true)
            } finally {
                loading = false
            }
        }
    }

    private fun add(fromUser: Boolean, text: String, isError: Boolean = false) {
        messages += ChatMessage(nextId++, fromUser, text, isError)
    }

    /** Giữ các lượt mới nhất nằm trong giới hạn của API. */
    private fun history(): List<Turn> {
        val turns = mutableListOf<Turn>()
        var remaining = 40_000
        for (item in messages.asReversed()) {
            if (item.isError) continue
            if (turns.size == 20 || item.text.length > minOf(16_000, remaining)) break
            turns += Turn(if (item.fromUser) "user" else "model", item.text)
            remaining -= item.text.length
        }
        return turns.reversed()
    }

    private fun noteContext(): NoteContext? =
        note?.takeIf { it.content.isNotBlank() || it.title.isNotBlank() }
            ?.let { NoteContext(it.title, it.content) }
}
