package com.example.notecraft.ui.spaces

import com.example.notecraft.ui.theme.SuccessText
import com.example.notecraft.ui.theme.SuccessTint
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
import android.content.Context
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.SessionDetailResponse
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.theme.Spacing
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import retrofit2.HttpException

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
    val context = androidx.compose.ui.platform.LocalContext.current
    val owner = remember { repo.currentUid }
    val session = detail.session
    val link = detail.notebook
    val writable = !session.isClosed && !session.isArchived && !session.isLocked
    val scope = rememberCoroutineScope()
    val draftPrefs = remember(context) {
        context.applicationContext.getSharedPreferences("session_note_drafts", Context.MODE_PRIVATE)
    }
    val draftKey = remember(owner, session.id) { "draft_${owner}_${session.id}" }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var choices by remember { mutableStateOf<List<NoteEntity>?>(null) }
    var showPrivacySheet by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var pending by remember(link?.id, link?.visibility) { mutableStateOf<String?>(null) }
    var draftId by rememberSaveable(session.id, owner) {
        mutableStateOf(draftPrefs.getString(draftKey, null))
    }
    // Xung đột khi thiết bị khác vừa gắn một bài khác vào cùng buổi: không thay ngầm, hỏi người dùng.
    var conflictNote by remember { mutableStateOf<Pair<NoteEntity, Boolean>?>(null) }

    val folders by remember(owner) {
        if (owner.isNotEmpty()) container.folders.observe(owner) else flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val localFolderLink by remember(owner, session.spaceId) {
        if (owner.isNotEmpty()) repo.observeFolderLinkForSpace(owner, session.spaceId) else flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    val linkedFolder = remember(folders, localFolderLink, detail.linkedFolderId) {
        val fid = localFolderLink?.folderId ?: detail.linkedFolderId
        folders.firstOrNull { it.id == fid }
    }

    LaunchedEffect(link?.noteId, draftKey) {
        if (link != null) {
            draftPrefs.edit().remove(draftKey).apply()
            draftId = null
        } else {
            val savedDraft = draftPrefs.getString(draftKey, null)
            val valid = savedDraft?.let { container.notes.get(it) }?.takeIf { !it.isDeleted && !it.isPurged }
            if (savedDraft != null && valid == null) {
                draftPrefs.edit().remove(draftKey).apply()
            }
            draftId = valid?.id
        }
    }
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

    suspend fun attach(note: NoteEntity, edit: Boolean, forceLatestLink: Boolean = false) {
        require(note.userId == owner && !note.isShared && !note.isDeleted)
        try {
            val prev = if (forceLatestLink) repo.getSession(session.id).notebook else link
            repo.setNotebook(session.id, note.id, prev)
            draftPrefs.edit().remove(draftKey).apply()
            draftId = null
            reload()
            if (edit) open(note.id)
        } catch (e: Exception) {
            val http = (e as? HttpException) ?: (e.cause as? HttpException)
            if (!forceLatestLink && http?.code() == 409) {
                reload()
                conflictNote = note to edit
            } else {
                throw e
            }
        }
    }

    fun choose() = perform {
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
            NotebookEmptyCard(
                writable = writable,
                enabled = !busy && online,
                hasDraft = draftId != null,
                linkedFolderName = linkedFolder?.name,
                onStart = {
                    perform {
                        val existing = (draftId ?: draftPrefs.getString(draftKey, null))
                            ?.let { container.notes.get(it) }
                            ?.takeIf { !it.isDeleted && !it.isPurged }
                        val targetFolderId = repo.resolveLinkedFolderId(session.spaceId, detail.linkedFolderId)
                        val note = existing ?: container.notes.save(
                            NoteEntity(
                                userId = owner,
                                title = session.title.take(300),
                                folderId = targetFolderId,
                            ),
                        )
                        draftPrefs.edit().putString(draftKey, note.id).apply()
                        draftId = note.id
                        attach(note, edit = true)
                    }
                },
                onOpenDraft = draftId?.let { id -> { open(id) } },
                onChoose = { choose() },
            )
        } else {
            val currentMode = ShareMode.of(link.visibility)
            val modeBg = when (link.visibility) {
                "room" -> SuccessTint.copy(alpha = 0.14f)
                "ai" -> MaterialTheme.colorScheme.tertiaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val modeFg = when (link.visibility) {
                "room" -> SuccessText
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

            NotebookPreviewCard(
                title = localNote?.title ?: link.title,
                content = localNote?.content.orEmpty(),
                enabled = !busy,
                onOpen = { openLinkedNote() },
            )

            if (link.visibility == "private" && writable) {
                PrivateShareHint(enabled = !busy && online, onPick = { pending = it })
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
        NotebookPrivacySheet(
            visibility = link.visibility,
            busy = busy,
            writable = writable,
            onPick = { pending = it },
            onDismiss = { showPrivacySheet = false },
        )
    }

    choices?.let { notes ->
        NotePickerSheet(
            notes = notes,
            onDismiss = { choices = null },
            onPick = { note ->
                choices = null
                perform { attach(note, false) }
            },
        )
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
    conflictNote?.let { (candidate, shouldOpen) ->
        val currentTitle = link?.title?.ifBlank { "Ghi chú không tiêu đề" } ?: "một ghi chú khác"
        AlertDialog(
            onDismissRequest = { if (!busy) conflictNote = null },
            title = { Text("Buổi đã gắn ghi chú khác") },
            text = {
                Text(
                    "Buổi này hiện đang gắn với \"$currentTitle\" (có thể từ thiết bị khác). " +
                        "Bạn muốn giữ liên kết hiện hành hay thay bằng \"${candidate.title.ifBlank { "Ghi chú không tiêu đề" }}\"?",
                )
            },
            dismissButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        conflictNote = null
                    },
                ) { Text("Giữ liên kết hiện hành") }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        conflictNote = null
                        perform { attach(candidate, shouldOpen, forceLatestLink = true) }
                    },
                ) { Text("Thay bằng ghi chú này") }
            },
        )
    }
}

internal fun notebookShortMode(visibility: String): String = ShareMode.of(visibility).label

internal fun notebookLabel(links: List<com.example.notecraft.data.remote.NotebookLink>): String = when {
    links.isEmpty() -> "Liên kết với buổi"
    links.any { it.hasMaster } -> "Đã có bản chung · Đối chiếu ngay"
    links.any { !it.isClosed && it.visibility == "room" } -> "Đã liên kết · " + ShareMode.Room.label
    links.any { !it.isClosed && it.visibility == "ai" } -> "Đã liên kết · " + ShareMode.Summary.label
    links.all { it.isClosed } -> "Buổi đã kết thúc · Đang chờ bản chung"
    else -> "Đã liên kết · " + ShareMode.Private.label
}


/** Ảnh trong ghi chú của buổi: 1 ảnh hiện lớn, nhiều ảnh hiện dải thu nhỏ. Ảnh của mình có sẵn trên máy. */
@Composable
internal fun NotebookPhotos(names: List<String>) {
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
