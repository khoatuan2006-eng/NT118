package com.example.notecraft.ui.notes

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
import com.example.notecraft.ui.theme.Slate50
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrashScreen(vm: NoteListViewModel, uid: String, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val notes by remember(vm, uid) { vm.trash(uid) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    Scaffold(
        containerColor = Slate50,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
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
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Thùng rác trống", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text("Ghi chú khôi phục sẽ trở về danh sách chính. Bạn cần đặt lại lời nhắc nếu có.",
                style = MaterialTheme.typography.bodyMedium) }
            items(notes, key = { it.id }) { note ->
                Surface(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(NoteText.displayTitle(note.title), style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (note.content.isNotBlank()) Text(note.content.take(200),
                            maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(DateFormat.format("dd/MM/yyyy · HH:mm", note.updatedAt).toString(),
                                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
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
