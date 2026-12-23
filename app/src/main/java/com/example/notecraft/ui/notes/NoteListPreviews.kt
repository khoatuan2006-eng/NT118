package com.example.notecraft.ui.notes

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

// ---------- Preview ----------
@ThemePreviews
@Composable
internal fun NoteCardGridPreview() = PreviewSurface {
    val folders = PreviewData.folders.associateBy { it.id }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        PreviewData.notes.take(2).forEach { note ->
            Box(Modifier.weight(1f)) {
                NoteCard(note, compact = true, folder = note.folderId?.let(folders::get),
                    onClick = {}, onTogglePin = {}, onMove = {}, onDelete = {},
                    rooms = listOf(com.example.notecraft.data.remote.NoteRoom(note.id, "s", "Nhóm triển khai", isPrivate = false)))
            }
        }
    }
}

@ThemePreviews
@Composable
internal fun NoteCardListPreview() = PreviewSurface {
    val folders = PreviewData.folders.associateBy { it.id }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        PreviewData.notes.forEach { note ->
            NoteCard(note, compact = false, folder = note.folderId?.let(folders::get),
                onClick = {}, onTogglePin = {}, onMove = {}, onDelete = {})
        }
    }
}

@Preview(name = "Tìm kiếm + lọc thư mục", showBackground = true, backgroundColor = 0xFFFFFFFF, widthDp = 412)
@Composable
internal fun SearchAndFiltersPreview() = PreviewSurface(padding = 0.dp) {
    Column {
        SearchField(query = "", onChange = {})
        SearchField(query = "tích phân", onChange = {})
        Row(Modifier.padding(horizontal = Spacing.lg), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            FolderFilterChip("Tất cả", null, selected = false) {}
            FolderFilterChip(PreviewData.folders[0].name, PreviewData.folders[0].color, selected = true) {}
            FolderFilterChip(PreviewData.folders[1].name, PreviewData.folders[1].color, selected = false) {}
        }
    }
}

@Preview(name = "Ngăn kéo", showBackground = true, widthDp = 280, heightDp = 720)
@Composable
internal fun DrawerPreview() = PreviewSurface(padding = 0.dp) {
    DrawerContent(
        email = PreviewData.user.email, name = PreviewData.user.name, total = 16, sharedCount = 2,
        folders = PreviewData.folders, selected = "f1",
        onAll = {}, onShared = {}, onFolder = {}, onNewFolder = {}, onManage = {}, onTrash = {}, onAccount = {},
    )
}

@Preview(name = "Danh sách trống", showBackground = true, backgroundColor = 0xFFFFFFFF, widthDp = 360, heightDp = 480)
@Composable
internal fun NotesEmptyPreview() = PreviewSurface(padding = 0.dp) {
    NotesEmptyState(searching = false, folder = null, onNew = {})
}

@Preview(name = "Không tìm thấy", showBackground = true, backgroundColor = 0xFFFFFFFF, widthDp = 360, heightDp = 400)
@Composable
internal fun NotesSearchEmptyPreview() = PreviewSurface(padding = 0.dp) {
    NotesEmptyState(searching = true, folder = null, onNew = {})
}
