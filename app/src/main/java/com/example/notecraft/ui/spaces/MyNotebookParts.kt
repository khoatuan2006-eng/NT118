package com.example.notecraft.ui.spaces

import com.example.notecraft.data.sync.photoNames
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import com.example.notecraft.ui.components.NcIcons
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.SessionDetailResponse
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.theme.Spacing
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** Chưa gắn ghi chú nào vào buổi: mời bắt đầu ghi chép hoặc chọn ghi chú có sẵn. */
@Composable
internal fun NotebookEmptyCard(
    writable: Boolean,
    enabled: Boolean,
    hasDraft: Boolean,
    linkedFolderName: String? = null,
    onStart: () -> Unit,
    onOpenDraft: (() -> Unit)? = null,
    onChoose: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Ghi chú của bạn",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                when {
                    !writable -> "Buổi đã kết thúc và bạn chưa gắn ghi chú nào. Bạn vẫn có thể xem tab Bản chung hoặc đối chiếu với sổ riêng."
                    hasDraft -> "Bản nháp đã lưu trên máy. Khi có mạng, thử liên kết lại để dùng bản nháp này."
                    !linkedFolderName.isNullOrBlank() -> "Ghi chú mới sẽ tự lưu vào thư mục \"$linkedFolderName\" và gắn với buổi ở chế độ Riêng tư."
                    else -> "Tạo hoặc chọn một ghi chú. Chỉ bạn xem được cho đến khi bạn chọn chia sẻ hoặc góp vào bản chung."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (writable) {
                Button(enabled = enabled, modifier = Modifier.fillMaxWidth(), onClick = onStart) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (hasDraft) "Thử liên kết lại" else "Tạo ghi chú mới")
                }
                if (hasDraft && onOpenDraft != null) {
                    FilledTonalButton(modifier = Modifier.fillMaxWidth(), onClick = onOpenDraft) {
                        Text("Mở bản nháp trên máy để viết ngay")
                    }
                }
                OutlinedButton(enabled = enabled, modifier = Modifier.fillMaxWidth(), onClick = onChoose) {
                    Text("Chọn ghi chú có sẵn")
                }
            }
        }
    }
}

/** Trang giấy xem trước ghi chú cá nhân — chạm để mở trình soạn thảo toàn màn hình. */
@Composable
internal fun NotebookPreviewCard(title: String, content: String, enabled: Boolean, onOpen: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onOpen() },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                title.ifBlank { "Ghi chú không tiêu đề" },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val photos = remember(content) { photoNames(listOf(content)).toList() }
            val audioCount = remember(content) { audioMarkdownPattern.findAll(content).count() }
            val preview = remember(content) {
                NoteText.snippet(content.replace(photoMarkdownLine, "").replace(audioMarkdownPattern, ""), max = 520)
            }
            val isEmptyNote = preview.isBlank() && photos.isEmpty() && audioCount == 0
            if (photos.isNotEmpty()) NotebookPhotos(photos)
            if (preview.isNotBlank()) {
                Text(
                    preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 12,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (audioCount > 0) {
                IconLabel(
                    NcIcons.Mic,
                    "$audioCount bản ghi âm",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isEmptyNote) {
                Text(
                    "Chạm để viết, chụp ảnh hoặc ghi âm…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            Button(enabled = enabled, modifier = Modifier.fillMaxWidth(), onClick = onOpen) {
                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (isEmptyNote) "Viết ngay" else "Mở để viết tiếp")
            }
        }
    }
}

/** Gợi ý chuyển ghi chú Riêng tư sang góp tổng hợp hoặc chia sẻ phòng. */
@Composable
internal fun PrivateShareHint(enabled: Boolean, onPick: (String) -> Unit) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Ghi chú đang Riêng tư: chỉ bạn thấy, chưa có trong bản tổng hợp của nhóm.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    enabled = enabled,
                    onClick = { onPick("ai") },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    IconLabel(ShareMode.Summary.icon, ShareMode.Summary.label, style = MaterialTheme.typography.labelMedium, iconSize = 16.dp)
                }
                OutlinedButton(
                    enabled = enabled,
                    onClick = { onPick("room") },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    IconLabel(ShareMode.Room.icon, ShareMode.Room.label, style = MaterialTheme.typography.labelMedium, iconSize = 16.dp)
                }
            }
        }
    }
}

/** Bảng chọn quyền chia sẻ của ghi chú trong buổi. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotebookPrivacySheet(
    visibility: String,
    busy: Boolean,
    writable: Boolean,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "Ai có thể sử dụng ghi chú này?",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Ghi chú gốc luôn nằm trong sổ cá nhân của bạn. Bạn có thể thu hồi bất kỳ lúc nào.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ShareMode.entries.forEach { option ->
                val selected = visibility == option.id
                OutlinedCard(
                    onClick = {
                        onDismiss()
                        if (!selected) onPick(option.id)
                    },
                    enabled = !busy && (writable || option.id == "private" || selected),
                    border = BorderStroke(
                        if (selected) 1.5.dp else 1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconLabel(option.icon, option.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                option.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(Spacing.md))
        }
    }
}

/** Bảng chọn một ghi chú có sẵn trong sổ cá nhân để gắn vào buổi. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotePickerSheet(notes: List<NoteEntity>, onPick: (NoteEntity) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().imePadding().navigationBarsPadding(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("Chọn ghi chú từ sổ cá nhân", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                if (notes.isEmpty()) Text("Bạn chưa có ghi chú cá nhân khả dụng.")
                else OutlinedTextField(query, { query = it }, label = { Text("Tìm ghi chú") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            items(notes.filter { it.title.contains(query, true) || it.content.contains(query, true) }, key = { it.id }) { note ->
                OutlinedCard(onClick = { onPick(note) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(note.title.ifBlank { "Không tiêu đề" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        val sn = NoteText.snippet(note.content, max = 100)
                        if (sn.isNotEmpty()) {
                            Text(sn, maxLines = 2, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
