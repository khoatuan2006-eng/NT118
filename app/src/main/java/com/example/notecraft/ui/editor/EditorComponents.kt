package com.example.notecraft.ui.editor

import com.example.notecraft.ui.components.NcIcons
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.example.notecraft.util.TrashPolicy
import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.notecraft.ui.components.LoadingState
import com.example.notecraft.ui.theme.Spacing
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import com.example.notecraft.ui.components.AssistantButton
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.key.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.notecraft.ui.appContainer
import androidx.compose.ui.res.painterResource
import com.example.notecraft.R
import com.example.notecraft.ui.theme.PinnedTint
import com.example.notecraft.ui.theme.folderTone
import com.example.notecraft.util.NoteText

/** Dải chia sẻ: ai chia sẻ / đang chia sẻ cho bao nhiêu người, kèm nút nhận bản mới nhất. */
@Composable
internal fun SharedBanner(text: String, refreshing: Boolean, onRefresh: () -> Unit, actionLabel: String? = null) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (actionLabel == null) {
                Icon(rememberVectorPainter(NcIcons.People), null, tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            if (refreshing) {
                androidx.compose.material3.CircularProgressIndicator(
                    Modifier.padding(horizontal = 14.dp).size(18.dp), strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            } else {
                TextButton(onClick = onRefresh) {
                    if (actionLabel == null) {
                        Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(actionLabel ?: "Cập nhật")
                }
            }
        }
    }
}

/** Nút gạt Soạn / Xem trước: TalkBack đọc là thẻ (tab) kèm trạng thái đã chọn. */
@Composable
internal fun EditorModePill(tab: Int, compact: Boolean, onSelect: (Int) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(
            Modifier.padding(3.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            listOf("Soạn", if (compact) "Xem" else "Xem trước").forEachIndexed { index, label ->
                val selected = tab == index
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.surfaceContainerLowest else Color.Transparent,
                    shape = MaterialTheme.shapes.medium,
                    shadowElevation = if (selected) 1.dp else 0.dp,
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .selectable(selected = selected, role = Role.Tab) { onSelect(index) },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = if (compact) 6.dp else Spacing.md, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun EditorFolderChip(folder: String, color: Int, onClick: () -> Unit) {
    val blank = folder.isBlank()
    val tone = folderTone(color)
    Surface(
        onClick = onClick,
        color = if (blank) MaterialTheme.colorScheme.surfaceContainer else tone.container,
        shape = MaterialTheme.shapes.small,
        border = if (blank) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
    ) {
        Row(
            Modifier.heightIn(min = 32.dp).padding(start = 10.dp, end = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                rememberVectorPainter(if (blank) NcIcons.FolderAdd else NcIcons.Folder),
                contentDescription = null,
                tint = if (blank) MaterialTheme.colorScheme.onSurfaceVariant else tone.content,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (blank) "Chọn thư mục" else folder,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = if (blank) MaterialTheme.colorScheme.onSurfaceVariant else tone.content,
                maxLines = 1,
            )
        }
    }
}

/**
 * Thanh định dạng dưới đáy (kiểu Material 3): cuộn ngang, nằm ngay trên bàn phím.
 * Nhóm: lịch sử | chèn (công thức, ảnh, sơ đồ, giọng nói) | định dạng chữ | khối.
 * Nhấn giữ một nút để xem tên của nó.
 */
@Composable
internal fun EditorToolbar(
    active: Boolean,
    vm: NoteEditorViewModel,
    onCapture: () -> Unit,
    onDiagram: () -> Unit,
    onInsertFormula: () -> Unit,
) {
    val scrollState = rememberScrollState()
    val bgColor = MaterialTheme.colorScheme.background
    Surface(color = bgColor, modifier = Modifier.fillMaxWidth()) {
        Column {
            androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(scrollState)
                        .padding(start = 6.dp, end = 24.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Tool(NcIcons.Undo, "Hoàn tác", enabled = vm.canUndo) { vm.navigateHistory(false) }
                    Tool(NcIcons.Redo, "Làm lại", enabled = vm.canRedo) { vm.navigateHistory(true) }
                    ToolDivider()
                    Tool(NcIcons.Checklist, "Việc cần làm", onClick = vm::checklist)
                    Tool(NcIcons.Bold, "In đậm", onClick = vm::bold)
                    Tool(NcIcons.Camera, "Chụp ảnh", onClick = onCapture)
                    Tool(NcIcons.Formula, "Công thức toán", onClick = onInsertFormula)
                    if (active) {
                        VoiceRecorder(enabled = vm.loaded, owner = vm.owner, onInsert = vm::attachAudio)
                        VoiceInput(enabled = vm.loaded, onInsert = vm::insertSpeech)
                    }
                    ToolDivider()
                    Tool(NcIcons.Heading, "Tiêu đề", onClick = vm::heading)
                    Tool(NcIcons.Italic, "In nghiêng", onClick = vm::italic)
                    Tool(NcIcons.Bullet, "Danh sách chấm", onClick = vm::bullet)
                    Tool(NcIcons.Numbered, "Danh sách số", onClick = vm::numbered)
                    Tool(NcIcons.Diagram, "Sơ đồ", onClick = onDiagram)
                    Tool(NcIcons.Link, "Liên kết", onClick = vm::link)
                    Tool(NcIcons.Strike, "Gạch ngang", onClick = vm::strike)
                    ToolDivider()
                    Tool(NcIcons.Quote, "Trích dẫn", onClick = vm::quote)
                    Tool(NcIcons.Code, "Mã", onClick = vm::code)
                    Tool(NcIcons.Table, "Bảng", onClick = vm::table)
                    Tool(NcIcons.Divider, "Đường kẻ", onClick = vm::divider)
                }
                if (scrollState.canScrollForward) {
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .width(28.dp)
                            .height(44.dp)
                            .background(
                                androidx.compose.ui.graphics.Brush.horizontalGradient(
                                    listOf(Color.Transparent, bgColor),
                                ),
                            ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Tool(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    highlight: Boolean = false,
    onClick: () -> Unit,
) {
    androidx.compose.material3.TooltipBox(
        positionProvider = androidx.compose.material3.TooltipDefaults.rememberTooltipPositionProvider(androidx.compose.material3.TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = androidx.compose.material3.rememberTooltipState(),
    ) {
        if (highlight) {
            androidx.compose.material3.FilledTonalIconButton(
                onClick = onClick,
                enabled = enabled,
                colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.primary,
                ),
            ) { Icon(icon, label, Modifier.size(22.dp)) }
        } else {
            IconButton(onClick = onClick, enabled = enabled) {
                Icon(icon, label, Modifier.size(22.dp),
                    tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
            }
        }
    }
}

@Composable
internal fun ToolDivider() {
    Box(Modifier.padding(horizontal = 4.dp).size(width = 1.dp, height = 24.dp).background(MaterialTheme.colorScheme.outlineVariant))
}

@Composable
internal fun transparentFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
)

// ---------- Preview ----------
@Preview(name = "Nút gạt Soạn / Xem", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
internal fun EditorModePillPreview() = PreviewSurface {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        EditorModePill(tab = 0, compact = false) {}
        EditorModePill(tab = 1, compact = false) {}
        EditorModePill(tab = 0, compact = true) {}
    }
}

@ThemePreviews
@Composable
internal fun EditorFolderChipPreview() = PreviewSurface {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        EditorFolderChip(folder = "", color = 0) {}
        EditorFolderChip(folder = PreviewData.folders[0].name, color = PreviewData.folders[0].color) {}
    }
}

@Preview(name = "Nút thanh định dạng", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
internal fun ToolPreview() = PreviewSurface {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Tool(NcIcons.Undo, "Hoàn tác", enabled = false) {}
        Tool(NcIcons.Formula, "Công thức toán", highlight = true) {}
        Tool(NcIcons.Bold, "In đậm") {}
        ToolDivider()
        Tool(NcIcons.Checklist, "Việc cần làm") {}
    }
}
