package com.example.notecraft.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import com.example.notecraft.ui.components.AssistantIcon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.components.MarkdownText
import com.example.notecraft.util.NoteText

/**
 * Chatbot Gemini.
 * [onInsert] khác null khi mở từ một ghi chú: bấm "Chèn vào ghi chú" ở câu trả lời
 * sẽ đưa nội dung về màn hình soạn thảo, người dùng chỉnh sửa tiếp tại đó.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(onBack: () -> Unit, onInsert: ((String) -> Unit)?) {
    val container = appContainer()
    val vm: ChatViewModel = viewModel(
        factory = viewModelFactory { initializer { ChatViewModel(container, createSavedStateHandle()) } }
    )
    val listState = rememberLazyListState()

    // Tin nhắn mới hoặc đang chờ trả lời thì cuộn xuống cuối
    LaunchedEffect(vm.messages.size, vm.loading) {
        val last = vm.messages.size + (if (vm.loading) 1 else 0) - 1
        if (last >= 0) listState.animateScrollToItem(last)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                title = {
                    Column {
                        Text("Trợ lý AI")
                        Text(
                            vm.note?.let { "Về ghi chú: ${NoteText.displayTitle(it.title)}" } ?: "Hỏi đáp chung",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    if (vm.messages.isNotEmpty()) {
                        IconButton(onClick = vm::clear) {
                            Icon(Icons.Filled.Delete, contentDescription = "Xóa cuộc trò chuyện")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .imePadding()
                .fillMaxSize(),
        ) {
            Box(Modifier.weight(1f)) {
                if (vm.messages.isEmpty() && !vm.loading) {
                    Welcome(vm)
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(vm.messages, key = { it.id }) { message ->
                            Bubble(message, onInsert)
                        }
                        if (vm.loading) {
                            item(key = "loading") {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Text(
                                        "  Gemini đang trả lời…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                OutlinedTextField(
                    value = vm.input,
                    onValueChange = { vm.input = it },
                    placeholder = { Text("Hỏi về công thức, khái niệm…") },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { vm.send() }),
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { vm.send() },
                    enabled = vm.input.isNotBlank() && !vm.loading,
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Gửi")
                }
            }
        }
    }
}

@Composable
private fun Welcome(vm: ChatViewModel) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AssistantIcon(Modifier.padding(bottom = 12.dp).size(48.dp))
        Text("Xin chào! Mình là trợ lý học tập.", style = MaterialTheme.typography.titleMedium)
        Text(
            if (vm.hasNote) "Mình đọc được ghi chú này, cứ hỏi về nội dung trong đó."
            else "Hỏi mình về công thức, khái niệm hoặc bài tập bạn đang học.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
        )
        if (vm.hasNote) {
            AssistChip(onClick = vm::summarize, label = { Text("Tóm tắt ghi chú") })
            AssistChip(
                onClick = { vm.send("Giải thích từng công thức trong ghi chú này") },
                label = { Text("Giải thích các công thức") },
            )
            AssistChip(
                onClick = { vm.send("Ra 3 câu hỏi ôn tập từ ghi chú này, kèm đáp án") },
                label = { Text("Tạo câu hỏi ôn tập") },
            )
        } else {
            AssistChip(
                onClick = { vm.send("Giải thích đạo hàm là gì, cho ví dụ") },
                label = { Text("Đạo hàm là gì?") },
            )
        }
    }
}

@Composable
private fun Bubble(message: ChatMessage, onInsert: ((String) -> Unit)?) {
    val alignment = if (message.fromUser) Alignment.End else Alignment.Start
    val color = when {
        message.isError -> MaterialTheme.colorScheme.errorContainer
        message.fromUser -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = alignment) {
        Surface(
            color = color,
            shape = RoundedCornerShape(16.dp),
            tonalElevation = if (message.fromUser || message.isError) 0.dp else 1.dp,
            modifier = Modifier.fillMaxWidth(if (message.fromUser) 0.85f else 1f),
        ) {
            if (message.fromUser || message.isError) {
                Text(
                    message.text,
                    color = if (message.isError) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(12.dp),
                )
            } else {
                // Câu trả lời của Gemini là Markdown + LaTeX nên hiển thị bằng MarkdownText
                MarkdownText(message.text, Modifier.padding(12.dp))
            }
        }
        if (!message.fromUser && !message.isError && onInsert != null) {
            TextButton(onClick = { onInsert(message.text) }) { Text("Chèn vào ghi chú") }
        }
    }
}
