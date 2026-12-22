package com.example.notecraft.ui.spaces

import androidx.compose.foundation.layout.width
import androidx.compose.material3.SegmentedButton
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.example.notecraft.ui.components.NcIcons
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.provider.CalendarContract
import com.example.notecraft.data.remote.SessionIdea
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.notecraft.R
import com.example.notecraft.data.AgentEvent
import com.example.notecraft.data.SpaceRepository
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.AgentRun
import com.example.notecraft.data.remote.PostCommentDto
import com.example.notecraft.data.remote.ReminderProposal
import com.example.notecraft.data.remote.SessionDetailResponse
import com.example.notecraft.data.remote.SpacePostDto
import com.example.notecraft.data.sync.photoNames
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.components.AssistantButton
import com.example.notecraft.ui.components.EmptyState
import com.example.notecraft.ui.components.LoadingState
import com.example.notecraft.ui.components.MarkdownText
import com.example.notecraft.ui.theme.Spacing
import com.example.notecraft.util.NoteText
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Hiển thị Markdown + $$LaTeX$$ kèm ảnh chụp bảng và bản ghi âm tải từ server/cache. */
@Composable
internal fun RichSessionContent(markdown: String, repo: SpaceRepository) {
    val context = LocalContext.current
    val photos = remember(markdown) { photoNames(listOf(markdown)).toList() }
    val audios = remember(markdown) {
        audioMarkdownPattern.findAll(markdown).map { it.groupValues[1].ifBlank { "Ghi âm" } to it.groupValues[2] }.toList()
    }
    val textOnly = remember(markdown) {
        markdown
            .replace(photoMarkdownLine, "")
            .replace(audioMarkdownPattern, "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }
    var zoomed by remember { mutableStateOf<Bitmap?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (textOnly.isNotEmpty()) {
            MarkdownText(markdown = textOnly, modifier = Modifier.fillMaxWidth())
        }
        audios.forEach { (label, fileName) ->
            SessionAudioCard(label = label, fileName = fileName, repo = repo)
        }
        photos.forEach { name ->
            val bitmap by produceState<Bitmap?>(initialValue = null, key1 = name) {
                value = repo.loadPhoto(context.applicationContext, name)
            }
            val bmp = bitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Ảnh đính kèm",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 260.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { zoomed = bmp },
                )
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(100.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Đang tải ảnh…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    zoomed?.let { bmp ->
        Dialog(
            onDismissRequest = { zoomed = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .clickable { zoomed = null },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Xem ảnh toàn màn hình",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                )
                IconButton(
                    onClick = { zoomed = null },
                    modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Đóng", tint = Color.White)
                }
            }
        }
    }
}

@Composable
internal fun SessionAudioCard(label: String, fileName: String, repo: SpaceRepository) {
    if (!LocalSessionPaneVisible.current) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember(fileName) { mutableStateOf(false) }
    var playing by remember(fileName) { mutableStateOf(false) }
    var error by remember(fileName) { mutableStateOf<String?>(null) }
    var player by remember(fileName) { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(fileName) {
        onDispose {
            runCatching { player?.stop() }
            runCatching { player?.release() }
            player = null
        }
    }

    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = Spacing.md, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    rememberVectorPainter(NcIcons.Record),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (loading) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    TextButton(
                        onClick = {
                            if (playing) {
                                runCatching { player?.pause() }
                                playing = false
                                return@TextButton
                            }
                            val existing = player
                            if (existing != null) {
                                runCatching {
                                    existing.start()
                                    playing = true
                                }.onFailure {
                                    error = "Không phát được bản ghi âm."
                                }
                                return@TextButton
                            }
                            scope.launch {
                                loading = true
                                error = null
                                try {
                                    val file = repo.loadAudioFile(context.applicationContext, fileName)
                                        ?: error("Chưa có bản ghi âm trên máy chủ.")
                                    val mp = MediaPlayer()
                                    mp.setDataSource(file.path)
                                    mp.setOnCompletionListener {
                                        playing = false
                                        runCatching { it.seekTo(0) }
                                    }
                                    mp.setOnErrorListener { _, _, _ ->
                                        playing = false
                                        error = "Không phát được bản ghi âm."
                                        true
                                    }
                                    mp.prepare()
                                    player = mp
                                    mp.start()
                                    playing = true
                                } catch (_: Exception) {
                                    runCatching { player?.release() }
                                    player = null
                                    playing = false
                                    error = "Không tải hoặc phát được bản ghi âm."
                                } finally {
                                    loading = false
                                }
                            }
                        },
                    ) {
                        Text(if (playing) "Tạm dừng" else "Nghe")
                    }
                }
            }
            if (error != null) {
                Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
