package com.example.notecraft.ui.chat

import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.example.notecraft.ui.theme.Spacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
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
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
                        contentPadding = PaddingValues(Spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(Spacing.md),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(vm.messages, key = { it.id }) { message ->
                            Bubble(message, onInsert)
                        }
                        if (vm.loading) {
                            item(key = "loading") {
                                Row(
                                    Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(Spacing.sm))
                                    Text(
                                        "Trợ lý đang trả lời…",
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
                    .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = vm.input,
                    onValueChange = { vm.input = it },
                    placeholder = { Text("Nhập câu hỏi hoặc yêu cầu…") },
                    maxLines = 4,
                    shape = MaterialTheme.shapes.extraLarge,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { vm.send() }),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Spacing.sm))
                // Hành động chính của màn hình: nút đặc màu primary, 48dp.
                FilledIconButton(
                    onClick = { vm.send() },
                    enabled = vm.input.isNotBlank() && !vm.loading,
                    modifier = Modifier.size(48.dp),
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
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AssistantIcon(Modifier.padding(bottom = Spacing.md).size(48.dp))
        Text(if (vm.hasNote) "Bạn muốn làm gì với ghi chú?" else "Mình có thể giúp gì?", style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() })
        Text(
            if (vm.hasNote) "Hỏi về nội dung hoặc chọn một gợi ý bên dưới."
            else "Mình có thể giúp bạn lên kế hoạch, sắp xếp ý tưởng hoặc giải thích khái niệm.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = Spacing.xs, bottom = Spacing.lg),
        )
        if (vm.hasNote) {
            AssistChip(onClick = vm::summarize, label = { Text("Tóm tắt ghi chú") })
            AssistChip(
                onClick = { vm.send("Liệt kê việc cần làm trong ghi chú, kèm người phụ trách và thời hạn nếu có. Không tự suy đoán.") },
                label = { Text("Liệt kê việc cần làm") },
            )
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
                onClick = { vm.send("Tạo mẫu ghi chú cho một buổi thảo luận, gồm ý chính, câu hỏi và việc cần làm") },
                label = { Text("Tạo mẫu ghi chú thảo luận") },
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
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val maxBubble = maxWidth * 0.85f
    Column(Modifier.fillMaxWidth(), horizontalAlignment = alignment) {
        // Bong bóng người dùng co theo nội dung (tối đa 85%), câu trả lời AI dùng hết chiều ngang để đọc công thức.
        Surface(
            color = color,
            shape = MaterialTheme.shapes.medium,
            border = if (message.fromUser || message.isError) null
                else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = if (message.fromUser) Modifier.widthIn(max = maxBubble) else Modifier.fillMaxWidth(),
        ) {
            if (message.fromUser || message.isError) {
                Text(
                    message.text,
                    color = if (message.isError) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(Spacing.md),
                )
            } else {
                // Câu trả lời của Gemini là Markdown + LaTeX nên hiển thị bằng MarkdownText
                MarkdownText(message.text, Modifier.padding(Spacing.md))
            }
        }
        if (!message.fromUser && !message.isError && onInsert != null) {
            TextButton(onClick = { onInsert(message.text) }) { Text("Chèn vào ghi chú") }
        }
    }
    }
}

// ---------- Preview ----------
@ThemePreviews
@Composable
private fun ChatBubblesPreview() = PreviewSurface {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        PreviewData.chat.forEach { Bubble(it, onInsert = {}) }
    }
}
