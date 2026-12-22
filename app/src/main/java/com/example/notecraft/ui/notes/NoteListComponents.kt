package com.example.notecraft.ui.notes

import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.material3.CircularProgressIndicator
import com.example.notecraft.ui.components.NcIcons
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.example.notecraft.ui.components.EmptyState
import com.example.notecraft.data.local.SHARED_FILTER
import com.example.notecraft.ui.components.LoadingState
import com.example.notecraft.ui.theme.Spacing
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.notecraft.R
import com.example.notecraft.data.Folder
import com.example.notecraft.data.FolderRepository
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.components.AssistantButton
import com.example.notecraft.ui.theme.folderTone
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.CoroutineScope
import com.example.notecraft.ui.theme.PinnedTint
import kotlinx.coroutines.launch

/** Trạng thái trống vẫn kéo xuống được để cập nhật (PullToRefreshBox cần nội dung cuộn được). */
@Composable
internal fun PullableEmpty(content: @Composable () -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) { item { Box(Modifier.fillParentMaxSize()) { content() } } }
}

@Composable
internal fun SearchField(query: String, onChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text("Tìm trong ghi chú…", color = MaterialTheme.colorScheme.onSurfaceVariant) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Filled.Clear, contentDescription = "Xóa tìm kiếm", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.extraLarge,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = 6.dp),
    )
}

@Composable
internal fun FolderFilterChip(label: String, color: Int?, selected: Boolean, onClick: () -> Unit) {
    val tone = color?.let(::folderTone)
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        leadingIcon = if (tone != null) {
            { Box(Modifier.size(10.dp).clip(CircleShape).background(tone.content)) }
        } else null,
        shape = MaterialTheme.shapes.small,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            selectedContainerColor = tone?.container ?: MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = tone?.content ?: MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true, selected = selected, borderColor = MaterialTheme.colorScheme.outlineVariant, selectedBorderColor = Color.Transparent,
        ),
    )
}

@Composable
internal fun NotesEmptyState(searching: Boolean, folder: String?, loading: Boolean = false, onNew: () -> Unit) {
    // Vừa đăng nhập, ghi chú còn đang tải về: đừng báo "Tạo ghi chú đầu tiên".
    if (loading && !searching) {
        Column(
            Modifier.fillMaxSize().padding(Spacing.xxl).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.lg, Alignment.CenterVertically),
        ) {
            CircularProgressIndicator()
            Text(
                "Đang tải ghi chú của bạn…",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    EmptyState(
        icon = when {
            searching -> rememberSearchIcon()
            folder != null -> rememberVectorPainter(NcIcons.FolderOpen)
            else -> rememberVectorPainter(NcIcons.Notes)
        },
        title = when {
            searching -> "Không tìm thấy ghi chú phù hợp"
            folder != null -> "Thư mục \"$folder\" đang trống"
            else -> "Tạo ghi chú đầu tiên"
        },
        body = when {
            searching -> "Thử từ khóa khác hoặc chọn \"Tất cả\"."
            folder != null -> "Ghi chú mới tạo ở đây sẽ nằm sẵn trong thư mục này."
            else -> "Ghi lại ý tưởng, việc cần làm hoặc nội dung buổi học. " +
                "Nhấn giữ một ghi chú để ghim, chuyển thư mục hoặc xóa."
        },
        action = if (searching) null else {
            {
                FilledTonalButton(onClick = onNew) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.sm))
                    Text("Tạo ghi chú")
                }
            }
        },
    )
}

@Composable
internal fun rememberSearchIcon() = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Filled.Search)

@Preview(name = "Đang tải ghi chú lần đầu", showBackground = true, widthDp = 412, heightDp = 480)
@Composable
private fun NotesFirstSyncPreview() = PreviewSurface(padding = 0.dp) {
    NotesEmptyState(searching = false, folder = null, loading = true, onNew = {})
}
