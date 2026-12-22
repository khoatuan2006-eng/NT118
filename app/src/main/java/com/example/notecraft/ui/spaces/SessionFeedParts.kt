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

/** Thanh trên của màn hình Buổi: tiêu đề, Thư ký AI, làm mới và menu chủ phòng. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionTopBar(
    current: SessionDetailResponse?,
    isHost: Boolean,
    spaceWritable: Boolean,
    offline: Boolean,
    loading: Boolean,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onOpenAgent: () -> Unit,
    onRefresh: () -> Unit,
    onRequestClose: () -> Unit,
    onReopen: () -> Unit,
) {
    var showHostMenu by remember { mutableStateOf(false) }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
            }
        },
        title = {
            Column {
                Text(
                    current?.session?.title ?: "Buổi",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (current != null) {
                    Text(
                        current.spaceName + if (current.session.isClosed) " · Đã kết thúc" else " · Đang diễn ra",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        actions = {
            TextButton(onClick = onHome) { Text("Về sổ") }
            // Chỉ chủ phòng gọi Thư ký (máy chủ cũng chặn): thành viên xem bản đã công bố.
            if (current != null && isHost && spaceWritable && current.posts.isNotEmpty() && !offline) {
                AssistantButton(
                    onClick = onOpenAgent,
                    icon = NcIcons.Summary,
                    description = "Thư ký AI tổng hợp buổi",
                )
            }
            IconButton(onClick = onRefresh, enabled = !loading) {
                Icon(Icons.Filled.Refresh, contentDescription = "Làm mới")
            }
            if (current != null && isHost && spaceWritable) {
                Box {
                    IconButton(onClick = { showHostMenu = true }, enabled = !offline) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Tùy chọn chủ phòng")
                    }
                    DropdownMenu(expanded = showHostMenu, onDismissRequest = { showHostMenu = false }) {
                        if (!current.session.isClosed) {
                            DropdownMenuItem(
                                text = { Text("Kết thúc buổi") },
                                onClick = { showHostMenu = false; onRequestClose() },
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text("Mở lại buổi") },
                                onClick = { showHostMenu = false; onReopen() },
                            )
                        }
                    }
                }
            }
        },
    )
}

/** Ba tab Ghi chú / Mọi người / Tổng hợp, kèm biểu tượng trạng thái của bản tổng hợp. */
@Composable
internal fun SessionTabs(current: SessionDetailResponse, tab: Int, onSelect: (Int) -> Unit) {
    val hasUnresolved = current.session.review.orEmpty().any { it.options.size > 1 && (it.choice == -3 || it.choice == -1) }
    val summaryIcon = when {
        hasUnresolved -> NcIcons.Warning
        !current.session.masterMarkdown.isNullOrBlank() -> NcIcons.Done
        else -> null
    }
    androidx.compose.material3.PrimaryTabRow(selectedTabIndex = tab) {
        listOf("Ghi chú", "Thành viên", "Bản chung")
            .forEachIndexed { index, label ->
                androidx.compose.material3.Tab(
                    selected = tab == index,
                    onClick = { onSelect(index) },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, maxLines = 1, fontWeight = if (tab == index) FontWeight.SemiBold else FontWeight.Normal)
                            if (index == 2 && summaryIcon != null) {
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    summaryIcon,
                                    contentDescription = if (hasUnresolved) "Còn thông tin cần chốt" else "Đã công bố",
                                    tint = if (hasUnresolved) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    },
                )
            }
    }
}

@Composable
internal fun SessionOfflineBanner(onRetry: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.md, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Đang ngoại tuyến · bạn vẫn mở và viết ghi chú được, phần của nhóm là bản tải gần nhất.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRetry) { Text("Thử lại") }
        }
    }
}

@Composable
internal fun SessionClosedBanner(canReopen: Boolean, onReopen: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "Buổi đã kết thúc",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (canReopen) {
                TextButton(onClick = onReopen) { Text("Mở lại") }
            }
        }
    }
}

/** Thẻ mời đối chiếu sổ cá nhân với các ý đã chốt. */
@Composable
internal fun CompareCallout(approvedCount: Int, onCompare: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth().clickable { onCompare() },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                IconLabel(
                    NcIcons.Compare,
                    "Tôi đã bỏ sót gì?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    iconSize = 20.dp,
                )
                Text(
                    "So sánh sổ cá nhân với $approvedCount ý đã chốt và bổ sung ngay",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                )
            }
            Button(onClick = onCompare) {
                Text("Đối chiếu")
            }
        }
    }
}

@Composable
internal fun RosterHeader(memberCount: Int, sharedCount: Int) {
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            "Mọi người · $memberCount thành viên",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        StatusPill(
            text = "$sharedCount đã đóng góp",
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

/** Thành viên chưa chia sẻ ghi chú nào trong buổi. */
@Composable
internal fun SilentMemberCard(memberName: String, uid: String, isMe: Boolean, isHost: Boolean) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            InitialAvatar(name = memberName, seed = uid, size = 36.dp)
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(memberName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (isMe) {
                        StatusPill("Bạn", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                    } else if (isHost) {
                        StatusPill("Chủ phòng", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
                Text(
                    "Chưa chia sẻ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun CloseSessionDialog(
    canAutoSummarize: Boolean,
    closing: Boolean,
    onClose: (summarize: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!closing) onDismiss() },
        title = { Text("Kết thúc buổi?") },
        text = {
            Text(
                if (canAutoSummarize) {
                    "Phòng chốt ghi chú theo bản đã đồng bộ. Nhắc mọi người đồng bộ trước khi đóng."
                } else {
                    "Phòng chốt ghi chú theo bản đã đồng bộ. Cần từ 2 ghi chú chia sẻ trở lên mới gọi Thư ký AI."
                },
            )
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Button(
                    enabled = !closing,
                    onClick = { onClose(canAutoSummarize) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (closing) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(if (canAutoSummarize) "Đóng & gọi Thư ký AI" else "Đóng buổi")
                    }
                }
                if (canAutoSummarize) {
                    OutlinedButton(
                        enabled = !closing,
                        onClick = { onClose(false) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Chỉ đóng, tổng hợp sau") }
                }
                TextButton(
                    enabled = !closing,
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Hủy") }
            }
        },
    )
}
