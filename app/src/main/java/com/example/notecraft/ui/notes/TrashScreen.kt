package com.example.notecraft.ui.notes

import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.filled.Delete
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.example.notecraft.ui.components.EmptyState
import com.example.notecraft.ui.theme.Spacing
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.notecraft.util.NoteText
import androidx.compose.material3.MaterialTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrashScreen(vm: NoteListViewModel, uid: String, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val notes by remember(vm, uid) { vm.trash(uid) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("Thùng rác (${notes.size})") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại")
                    }
                },
            )
        },
    ) { padding ->
        if (notes.isEmpty()) {
            EmptyState(
                icon = rememberVectorPainter(Icons.Filled.Delete),
                title = "Thùng rác trống",
                body = "Ghi chú bạn xóa sẽ nằm ở đây để có thể khôi phục.",
                modifier = Modifier.padding(padding),
            )
        } else LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item {
                Text(
                    "Ghi chú khôi phục sẽ trở về danh sách chính. Bạn cần đặt lại lời nhắc nếu có.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(notes, key = { it.id }) { note ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.lg, bottom = Spacing.xs)) {
                        Text(NoteText.displayTitle(note.title), style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = Spacing.sm))
                        // Trích đoạn giống danh sách chính (bỏ cú pháp Markdown/LaTeX thô).
                        val snippet = NoteText.snippet(note.content, max = 160)
                        if (snippet.isNotEmpty()) Text(snippet,
                            maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = Spacing.xs, end = Spacing.sm))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(DateFormat.format("dd/MM/yyyy · HH:mm", note.updatedAt).toString(),
                                Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = {
                                scope.launch {
                                    val ok = vm.restore(note)
                                    snackbar.currentSnackbarData?.dismiss()
                                    snackbar.showSnackbar(if (ok) "Đã khôi phục ghi chú" else "Ghi chú đã thay đổi")
                                }
                            }) { Text("Khôi phục") }
                        }
                    }
                }
            }
        }
    }
}

// ---------- Preview ----------
@Preview(name = "Thùng rác – trống", showBackground = true, widthDp = 360, heightDp = 400)
@Composable
private fun TrashEmptyPreview() = PreviewSurface(padding = 0.dp) {
    EmptyState(
        icon = rememberVectorPainter(Icons.Filled.Delete),
        title = "Thùng rác trống",
        body = "Ghi chú bạn xóa sẽ nằm ở đây để có thể khôi phục.",
    )
}
