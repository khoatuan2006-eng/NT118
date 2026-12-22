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

/** Ngăn kéo bên trái: tất cả ghi chú, thư mục (thu gọn được), thùng rác, tài khoản. */
@Composable
internal fun DrawerContent(
    email: String?,
    name: String?,
    total: Int,
    sharedCount: Int,
    folders: List<Folder>,
    selected: String?,
    onAll: () -> Unit,
    onShared: () -> Unit,
    onFolder: (String) -> Unit,
    onNewFolder: () -> Unit,
    onManage: () -> Unit,
    onTrash: () -> Unit,
    onAccount: () -> Unit,
    onSpaces: () -> Unit = {},
    spaceLinksByFolder: Map<String, List<com.example.notecraft.data.local.SpaceFolderLinkEntity>> = emptyMap(),
    onOpenLinkedSpaces: (Folder, List<com.example.notecraft.data.local.SpaceFolderLinkEntity>) -> Unit = { _, _ -> },
) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    val arrow by animateFloatAsState(if (expanded) 0f else -90f, label = "folders-arrow")
    val itemColors = NavigationDrawerItemDefaults.colors(
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedIconColor = MaterialTheme.colorScheme.primary,
        unselectedContainerColor = Color.Transparent,
    )
    val itemPadding = Modifier.padding(horizontal = 12.dp)

    Column(Modifier.fillMaxSize()) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(start = 24.dp, end = 16.dp, top = 24.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(12.dp)) {
                Icon(rememberVectorPainter(NcIcons.Reminder), null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(8.dp).size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("NoteCraft", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(email ?: "Chưa đăng nhập · lưu trên máy", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        NavigationDrawerItem(
            label = { Text("Tất cả ghi chú") },
            icon = { Icon(rememberVectorPainter(NcIcons.Notes), null) },
            badge = { Text("$total", style = MaterialTheme.typography.labelMedium) },
            selected = selected == null,
            onClick = onAll,
            colors = itemColors,
            modifier = itemPadding,
        )
        if (sharedCount > 0 || selected == SHARED_FILTER) NavigationDrawerItem(
            label = { Text("Được chia sẻ với tôi") },
            icon = { Icon(rememberVectorPainter(NcIcons.People), null) },
            badge = { Text("$sharedCount", style = MaterialTheme.typography.labelMedium) },
            selected = selected == SHARED_FILTER,
            onClick = onShared,
            colors = itemColors,
            modifier = itemPadding,
        )
        NavigationDrawerItem(
            label = { Text("Phòng nhóm") },
            icon = { Icon(rememberVectorPainter(NcIcons.People), null) },
            selected = false,
            onClick = onSpaces,
            colors = itemColors,
            modifier = itemPadding,
        )
        NavigationDrawerItem(
            label = { Text("Thùng rác") },
            icon = { Icon(Icons.Filled.Delete, null) },
            selected = false,
            onClick = onTrash,
            colors = itemColors,
            modifier = itemPadding,
        )

        HorizontalDivider(Modifier.padding(horizontal = 28.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

        Row(
            Modifier
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(28.dp))
                .clickable { expanded = !expanded }
                .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.KeyboardArrowDown, if (expanded) "Thu gọn thư mục" else "Mở rộng thư mục",
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.rotate(arrow))
            Spacer(Modifier.width(12.dp))
            Text("Thư mục", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("${folders.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onClick = onNewFolder) {
                Icon(rememberVectorPainter(NcIcons.FolderAdd), "Thư mục mới", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
        }
        AnimatedVisibility(expanded) {
            Column {
                if (folders.isEmpty()) {
                    Text(
                        "Chạm + để tạo thư mục cho dự án, môn học hoặc chủ đề.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
                    )
                }
                folders.forEach { folder ->
                    val linkedSpaces = spaceLinksByFolder[folder.id].orEmpty()
                    NavigationDrawerItem(
                        label = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        icon = { FolderIcon(folder.color) },
                        badge = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (linkedSpaces.isNotEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        onClick = { onOpenLinkedSpaces(folder, linkedSpaces) },
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(
                                                rememberVectorPainter(NcIcons.People),
                                                contentDescription = "Mở phòng liên kết",
                                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.size(13.dp),
                                            )
                                            val badgeCount = if (linkedSpaces.size == 1 && linkedSpaces[0].memberCount > 0) {
                                                linkedSpaces[0].memberCount
                                            } else {
                                                linkedSpaces.size
                                            }
                                            Text(
                                                "$badgeCount",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                        }
                                    }
                                }
                                Text("${folder.count}", style = MaterialTheme.typography.labelMedium)
                            }
                        },
                        selected = selected == folder.id,
                        onClick = { onFolder(folder.id) },
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = folderTone(folder.color).container,
                            selectedTextColor = folderTone(folder.color).content,
                            unselectedContainerColor = Color.Transparent,
                        ),
                        modifier = itemPadding,
                    )
                }
                TextButton(onClick = onManage, modifier = Modifier.padding(start = 20.dp, top = 4.dp)) {
                    Text("Quản lý thư mục")
                }
            }
        }

    }
        // Dòng tài khoản ghim ở đáy: chưa đăng nhập thì mời đăng nhập, đã đăng nhập thì chào theo tên.
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onAccount)
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.AccountCircle, null, tint = if (name == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (name == null) "Đăng nhập" else "Xin chào, $name",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (name == null) "Để đồng bộ ghi chú giữa các máy" else "Tài khoản",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
        }
    }
}
