package com.example.notecraft.ui.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.notecraft.data.remote.NoteShare
import kotlinx.coroutines.CancellationException

/** Trạng thái hộp thoại chia sẻ. [shares] = null khi đang tải lần đầu. */
class ShareUiState {
    var open by mutableStateOf(false)
    var shares by mutableStateOf<List<NoteShare>?>(null)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    /** Chạy một thao tác mạng: bật trạng thái bận, lỗi thì hiện câu báo lỗi trong hộp thoại. */
    suspend fun call(block: suspend () -> Unit) {
        busy = true
        error = null
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Có lỗi khi kết nối máy chủ."
            if (shares == null) shares = emptyList()
        } finally {
            busy = false
        }
    }
}
