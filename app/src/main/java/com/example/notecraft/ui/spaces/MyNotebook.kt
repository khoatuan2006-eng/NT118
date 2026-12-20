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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MyNotebook(
    detail: SessionDetailResponse,
    open: (String) -> Unit,
    online: Boolean = true,
    reload: suspend () -> Unit,
) {
    val container = appContainer()
    val repo = container.spaces
    val owner = remember { repo.currentUid }
    val session = detail.session
    val link = detail.notebook
    val writable = !session.isClosed && !session.isArchived && !session.isLocked
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var choices by remember { mutableStateOf<List<NoteEntity>?>(null) }
    var query by remember { mutableStateOf("") }
    var showPrivacySheet by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var pending by remember(link?.id, link?.visibility) { mutableStateOf<String?>(null) }
    var draftId by rememberSaveable(session.id, owner) { mutableStateOf<String?>(null) }
    // Theo dõi trực tiếp để biết bản trên máy đã đồng bộ chưa (nhóm chỉ thấy bản đã đồng bộ).
    val localNote by remember(link?.noteId, owner) {
        link?.noteId?.let { container.notes.observe(owner, it) } ?: flowOf(null)
    }.collectAsState(initial = null)
    var syncing by remember { mutableStateOf(false) }
    var syncError by remember { mutableStateOf<String?>(null) }

    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                check(owner == repo.currentUid && owner.isNotBlank()) { "Tài khoản đã thay đổi." }
                block()
            } catch (e: Exception) {
                error = friendlyError(e)
            } finally {
                busy = false
            }
        }
    }

    suspend fun attach(note: NoteEntity, edit: Boolean) {
        require(note.userId == owner && !note.isShared && !note.isDeleted)
        repo.setNotebook(session.id, note.id, link)
        draftId = null
        reload()
        if (edit) open(note.id)
    }

    fun choose() = perform {
        query = ""
        choices = container.notes.observeNotes(owner, "", null).first().filter {
            !it.isShared && !it.isPurged && it.id != link?.noteId && !it.title.trim().equals("@Memory", true)
        }
    }

    fun openLinkedNote() {
        val currentLink = link ?: return
        perform {
            if (container.notes.get(currentLink.noteId) == null) container.sync.sync()
            check(container.notes.get(currentLink.noteId)?.isDeleted == false) {
                "Chưa tải được ghi chú. Hãy đồng bộ lại."
            }
            open(currentLink.noteId)
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

        if (link == null) {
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
                        if (writable) "Gắn một ghi chú trong sổ cá nhân vào buổi này. Mặc định Riêng tư, bạn tự chọn khi nào góp tổng hợp hoặc chia sẻ phòng."
                        else "Buổi đã kết thúc và bạn chưa gắn ghi chú nào. Bạn vẫn có thể xem tab Tổng hợp hoặc đối chiếu với sổ riêng.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (writable) {
                        Button(
                            enabled = !busy && online,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                perform {
                                    val note = draftId?.let { container.notes.get(it) } ?: container.notes.save(
                                        NoteEntity(userId = owner, title = (detail.spaceName + " · " + session.title).take(300))
                                    )
                                    draftId = note.id
                                    attach(note, true)
                                }
                            },
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (draftId == null) "Bắt đầu ghi chép" else "Thử liên kết lại")
                        }
                        OutlinedButton(
                            enabled = !busy && online,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { choose() },
                        ) {
                            Text("Chọn ghi chú có sẵn từ sổ")
                        }
                    }
                }
            }
        } else {
            val currentMode = ShareMode.of(link.visibility)
            val modeBg = when (link.visibility) {
                "room" -> Color(0xFF16A34A).copy(alpha = 0.14f)
                "ai" -> MaterialTheme.colorScheme.tertiaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val modeFg = when (link.visibility) {
                "room" -> Color(0xFF15803D)
                "ai" -> MaterialTheme.colorScheme.onTertiaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            // Thanh quyền chia sẻ thu gọn thành 1 dropdown pill + trạng thái lưu + menu phụ
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = modeBg,
                    onClick = { if (!busy && online) showPrivacySheet = true },
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconLabel(
                            currentMode.icon,
                            currentMode.label,
                            color = modeFg,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription = "Đổi quyền chia sẻ",
                            tint = modeFg,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                val unsynced = localNote?.dirty == true
                when {
                    syncing -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    localNote == null -> Text(
                        "Chưa tải về máy",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    unsynced -> TextButton(
                        onClick = {
                            syncing = true
                            syncError = null
                            scope.launch {
                                try {
                                    container.sync.sync()
                                } catch (e: Exception) {
                                    syncError = friendlyError(e)
                                } finally {
                                    syncing = false
                                }
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        IconLabel(NcIcons.Unsynced, "Chưa đồng bộ · Gửi", style = MaterialTheme.typography.labelMedium, iconSize = 16.dp)
                    }
                    else -> IconLabel(
                        NcIcons.Synced,
                        "Đã đồng bộ",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        iconSize = 16.dp,
                    )
                }
                Box {
                    IconButton(onClick = { showMoreMenu = true }, enabled = !busy && online) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Tùy chọn ghi chú")
                    }
                    DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Đổi quyền chia sẻ") },
                            onClick = { showMoreMenu = false; showPrivacySheet = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Gỡ liên kết khỏi buổi", color = MaterialTheme.colorScheme.error) },
                            onClick = { showMoreMenu = false; pending = "unlink" },
                        )
                    }
                }
            }

            syncError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (localNote?.dirty == true && link.visibility != "private" && !session.isClosed) {
                Text(
                    "Nhóm và Thư ký AI chỉ thấy bản đã đồng bộ. Các thay đổi mới trên máy chưa được gửi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // Trang giấy xem trước ghi chú cá nhân — chạm để mở trình soạn thảo toàn màn hình
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !busy) { openLinkedNote() },
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        (localNote?.title ?: link.title).ifBlank { "Ghi chú không tiêu đề" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val content = localNote?.content.orEmpty()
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
                            "Chưa có nội dung. Chạm để bắt đầu ghi bài (hỗ trợ Markdown, công thức LaTeX, chụp ảnh bảng và ghi âm)…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Button(
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { openLinkedNote() },
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (isEmptyNote) "Viết bài ngay" else "Mở để viết tiếp")
                    }
                }
            }

            if (link.visibility == "private" && writable) {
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
                                enabled = !busy && online,
                                onClick = { pending = "ai" },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                IconLabel(ShareMode.Summary.icon, ShareMode.Summary.label, style = MaterialTheme.typography.labelMedium, iconSize = 16.dp)
                            }
                            OutlinedButton(
                                enabled = !busy && online,
                                onClick = { pending = "room" },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                IconLabel(ShareMode.Room.icon, ShareMode.Room.label, style = MaterialTheme.typography.labelMedium, iconSize = 16.dp)
                            }
                        }
                    }
                }
            } else {
                Text(
                    if (session.isClosed) "Buổi đã kết thúc. Chỉnh sửa tiếp theo chỉ lưu trong sổ cá nhân của bạn."
                    else "Ghi chú lưu tự động trong sổ cá nhân và đồng bộ theo quyền bạn chọn phía trên.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        val legacy = detail.posts.filter { it.visibility == "legacy" && it.authorUid == owner }
        if (legacy.isNotEmpty()) {
            LegacyPosts(legacy, enabled = !busy && online) { post ->
                perform {
                    repo.deletePost(post.id)
                    reload()
                }
            }
        }
    }

    if (showPrivacySheet && link != null) {
        ModalBottomSheet(
            onDismissRequest = { showPrivacySheet = false },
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
                    val selected = link.visibility == option.id
                    OutlinedCard(
                        onClick = {
                            showPrivacySheet = false
                            if (!selected) pending = option.id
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

    choices?.let { notes ->
        ModalBottomSheet(onDismissRequest = { choices = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            LazyColumn(Modifier.fillMaxWidth().imePadding().navigationBarsPadding(), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text("Chọn ghi chú từ sổ cá nhân", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    if (notes.isEmpty()) Text("Bạn chưa có ghi chú cá nhân khả dụng.")
                    else OutlinedTextField(query, { query = it }, label = { Text("Tìm ghi chú") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                items(notes.filter { it.title.contains(query, true) || it.content.contains(query, true) }, key = { it.id }) { note ->
                    OutlinedCard(onClick = {
                        choices = null
                        perform { attach(note, false) }
                    }, modifier = Modifier.fillMaxWidth()) {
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

    pending?.let { mode ->
        val option = ShareMode.entries.firstOrNull { it.id == mode }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(option?.let { "Đổi sang " + it.label + "?" } ?: "Gỡ liên kết?") },
            text = {
                Text(
                    detail.spaceName + " · " + session.title + "\n\n" +
                        (option?.description ?: "Ghi chú vẫn còn trong sổ cá nhân. Bạn có thể liên kết ghi chú khác khi buổi đang mở.") +
                        if (mode == "private" || mode == "unlink") "\n\nBản chung và bản sao đã lưu vẫn được giữ."
                        else "\n\nÁp dụng cho cả nội dung hiện có và các lần chỉnh sửa khi buổi mở."
                )
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Hủy") } },
            confirmButton = {
                Button(onClick = {
                    pending = null
                    perform {
                        if (mode == "unlink") repo.setNotebook(session.id, null, link)
                        else repo.setNotebook(session.id, requireNotNull(link).noteId, link, mode)
                        reload()
                    }
                }) { Text("Xác nhận") }
            },
        )
    }
}

internal fun notebookLabel(links: List<com.example.notecraft.data.remote.NotebookLink>): String = when {
    links.isEmpty() -> "Liên kết với buổi"
    links.any { !it.isClosed && it.visibility == "room" } -> "Đã liên kết · " + ShareMode.Room.label
    links.any { !it.isClosed && it.visibility == "ai" } -> "Đã liên kết · " + ShareMode.Summary.label
    links.all { it.isClosed } -> "Buổi đã kết thúc"
    else -> "Đã liên kết · " + ShareMode.Private.label
}


/** Ảnh trong ghi chú của buổi: 1 ảnh hiện lớn, nhiều ảnh hiện dải thu nhỏ. Ảnh của mình có sẵn trên máy. */
@Composable
private fun NotebookPhotos(names: List<String>) {
    val repo = appContainer().spaces
    val context = androidx.compose.ui.platform.LocalContext.current
    val shown = names.take(3)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEachIndexed { i, name ->
            val bitmap by produceState<android.graphics.Bitmap?>(null, name) {
                value = repo.loadPhoto(context.applicationContext, name)
            }
            Box(
                Modifier
                    .weight(1f)
                    .height(if (shown.size == 1) 180.dp else 110.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                bitmap?.let {
                    androidx.compose.foundation.Image(
                        it.asImageBitmap(),
                        contentDescription = "Ảnh trong ghi chú",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } ?: Icon(NcIcons.Camera, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                if (i == shown.lastIndex && names.size > shown.size) {
                    Box(
                        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("+${names.size - shown.size}", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

/**
 * Đoạn đã chia sẻ thẳng vào buổi theo cách cũ (trước khi có ghi chú gắn với buổi). Chúng vẫn hiện
 * ở Mọi người và được Thư ký tổng hợp, nên tab Ghi chú phải cho thấy và cho gỡ.
 */
@Composable
private fun LegacyPosts(
    posts: List<com.example.notecraft.data.remote.SpacePostDto>,
    enabled: Boolean,
    remove: (com.example.notecraft.data.remote.SpacePostDto) -> Unit,
) {
    var confirm by remember { mutableStateOf<com.example.notecraft.data.remote.SpacePostDto?>(null) }
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconLabel(
                NcIcons.People,
                "Đoạn bạn đã chia sẻ trước đây (${posts.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Chia sẻ theo cách cũ, không gắn với ghi chú nào. Cả phòng vẫn xem được và Thư ký AI vẫn tổng hợp.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            posts.forEach { post ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        NoteText.snippet(post.title.ifBlank { post.content }.ifBlank { "Không có nội dung" }, max = 120),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(enabled = enabled, onClick = { confirm = post }) {
                        Text("Gỡ", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    confirm?.let { post ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Gỡ đoạn đã chia sẻ?") },
            text = { Text("Đoạn này sẽ biến mất khỏi buổi và không được tổng hợp nữa. Bản chung đã công bố không đổi.") },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Hủy") } },
            confirmButton = {
                Button(onClick = { confirm = null; remove(post) }) { Text("Gỡ") }
            },
        )
    }
}
