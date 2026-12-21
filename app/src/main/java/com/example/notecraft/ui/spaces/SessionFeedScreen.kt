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

internal val photoMarkdownLine = Regex("""!\[[^\]\r\n]*]\(photos/[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\.jpg\)""")
internal val audioMarkdownPattern = Regex("""\[([^\]\r\n]*)]\(audio/([0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\.m4a)\)""")

private data class SessionAiMode(
    val id: String,
    val label: String,
    val request: String,
    val skillSlug: String? = null,
    val skillPrompt: String? = null,
)

private val BUILTIN_SESSION_MODES = listOf(
    SessionAiMode(
        id = "study",
        label = "Buổi học",
        request = "Tổng hợp buổi học này thành bản chốt chuẩn (Tóm tắt, Kiến thức & Công thức LaTeX, Câu hỏi tự ôn) và kiểm tra mọi mâu thuẫn giữa các ghi chú.",
        skillPrompt = "Chế độ BUỔI HỌC: giữ chính xác mọi công thức toán trong cặp \$\$...\$\$, liệt kê rõ các điểm ghi lệch nhau (ngày thi, công thức, định nghĩa) vào conflicts, và thêm mục 'Câu hỏi tự ôn' gồm 3-5 câu ngắn gọn ở cuối bản tổng hợp.",
    ),
    SessionAiMode(
        id = "meeting",
        label = "Cuộc họp",
        request = "Chốt biên bản cuộc họp từ các ghi chú trong buổi (Quyết định đã chốt, Việc cần làm kèm người phụ trách & hạn) và kiểm tra mâu thuẫn ngày tháng/số liệu.",
        skillPrompt = "Chế độ CUỘC HỌP: cấu trúc bản tổng hợp gồm 3 phần rõ ràng: 1) Quyết định đã chốt, 2) Việc cần làm (ai làm, hạn nào), 3) Điểm cần xác nhận lại (nêu rõ mọi hạn chót/số liệu ghi lệch nhau trong conflicts).",
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionFeedScreen(
    sessionId: String,
    onOpenNote: (String) -> Unit,
    onBack: () -> Unit,
) {
    val container = appContainer()
    val repo = container.spaces
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var detail by remember { mutableStateOf<SessionDetailResponse?>(null) }
    var loading by remember { mutableStateOf(true) }
    // Đang xem bản tải gần nhất vì không gọi được máy chủ.
    var offline by remember { mutableStateOf(false) }
    val personalList = androidx.compose.foundation.lazy.rememberLazyListState()
    val feedList = androidx.compose.foundation.lazy.rememberLazyListState()
    val summaryList = androidx.compose.foundation.lazy.rememberLazyListState()
    var tab by rememberSaveable(sessionId) { mutableStateOf(0) }
    var autoSelectedTab by rememberSaveable(sessionId) { mutableStateOf(false) }
    var compare by remember { mutableStateOf(false) }
    var showEditMaster by remember { mutableStateOf(false) }
    var showAgentSheet by remember { mutableStateOf(false) }
    var autoStartAgent by remember { mutableStateOf(false) }
    var showHostMenu by remember { mutableStateOf(false) }
    var showCloseDialog by remember { mutableStateOf(false) }
    var closingSession by remember { mutableStateOf(false) }
    var commentPost by remember { mutableStateOf<SpacePostDto?>(null) }
    var reportTargetId by remember { mutableStateOf<String?>(null) }

    suspend fun fetchQuietly(showSpinner: Boolean) {
        if (showSpinner) loading = true
        try {
            detail = repo.getSession(sessionId)
            offline = false
        } catch (e: Exception) {
            // Máy chủ trả lời (vd. bị mời khỏi phòng) thì không dùng bản cũ; chỉ mất kết nối mới xem bản lưu.
            val reachedServer = e.cause is retrofit2.HttpException
            if (!reachedServer && detail == null) detail = repo.cachedSession(sessionId)
            offline = !reachedServer && detail != null
            if (!offline && (showSpinner || detail == null)) snackbar.showSnackbar(friendlyError(e))
        } finally {
            if (showSpinner) loading = false
        }
    }

    // Tự làm mới nhẹ mỗi 15 giây khi đang mở Buổi (thuần REST, khớp HTTPS LAN).
    LaunchedEffect(sessionId) {
        fetchQuietly(showSpinner = true)
        while (true) {
            delay(15_000L)
            fetchQuietly(showSpinner = false)
        }
    }

    // Tự chọn tab Tổng hợp khi buổi đã kết thúc (buổi đang diễn ra vẫn mở tab Ghi chú để ghi bài ngay).
    LaunchedEffect(detail?.session?.id, detail?.session?.isClosed) {
        val loaded = detail ?: return@LaunchedEffect
        if (!autoSelectedTab) {
            autoSelectedTab = true
            if (loaded.session.isClosed) {
                tab = 2
            }
        }
    }

    val current = detail
    val isHost = current?.myRole == "host"
    val spaceWritable = current != null && !current.session.isArchived && !current.session.isLocked
    val summaryTab = tab == 2

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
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
                            current?.session?.title ?: "Buổi học / họp",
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
                    // Chỉ chủ phòng gọi Thư ký (máy chủ cũng chặn): thành viên xem bản đã công bố.
                    if (current != null && isHost && spaceWritable && current.posts.isNotEmpty() && !offline) {
                        AssistantButton(
                            onClick = { autoStartAgent = false; showAgentSheet = true },
                            icon = NcIcons.Summary,
                            description = "Thư ký AI tổng hợp buổi",
                        )
                    }
                    IconButton(
                        onClick = { scope.launch { fetchQuietly(showSpinner = true) } },
                        enabled = !loading,
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Làm mới")
                    }
                    if (isHost && spaceWritable) {
                        Box {
                            IconButton(onClick = { showHostMenu = true }, enabled = !offline) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Tùy chọn chủ phòng")
                            }
                            DropdownMenu(expanded = showHostMenu, onDismissRequest = { showHostMenu = false }) {
                                if (!current.session.isClosed) {
                                    DropdownMenuItem(
                                        text = { Text("Kết thúc buổi") },
                                        onClick = { showHostMenu = false; showCloseDialog = true },
                                    )
                                } else {
                                    DropdownMenuItem(
                                        text = { Text("Mở lại buổi") },
                                        onClick = {
                                            showHostMenu = false
                                            scope.launch {
                                                try {
                                                    repo.setSessionClosed(sessionId, false)
                                                    fetchQuietly(showSpinner = false)
                                                    snackbar.showSnackbar("Đã mở lại buổi học / họp.")
                                                } catch (e: Exception) {
                                                    snackbar.showSnackbar(friendlyError(e))
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (current != null) {
                val hasUnresolved = current.session.review.orEmpty().any { it.options.size > 1 && (it.choice == -3 || it.choice == -1) }
                val summaryIcon = when {
                    hasUnresolved -> NcIcons.Warning
                    !current.session.masterMarkdown.isNullOrBlank() -> NcIcons.Done
                    else -> null
                }
                androidx.compose.material3.PrimaryTabRow(selectedTabIndex = tab) {
                    listOf("Ghi chú", "Mọi người", "Tổng hợp")
                        .forEachIndexed { index, label ->
                            androidx.compose.material3.Tab(
                                selected = tab == index,
                                onClick = { tab = index },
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
            when {
                loading && current == null -> LoadingState("Đang tải buổi")
                current == null -> EmptyState(
                    icon = rememberVectorPainter(NcIcons.Notes),
                    title = "Không tải được buổi này",
                    body = "Kiểm tra kết nối mạng hoặc thử tải lại.",
                    action = {
                        FilledTonalButton(onClick = { scope.launch { fetchQuietly(true) } }) {
                            Text("Thử lại")
                        }
                    },
                )
                else -> LazyColumn(
                    state = when (tab) { 0 -> personalList; 1 -> feedList; else -> summaryList },
                    contentPadding = PaddingValues(
                        start = Spacing.lg,
                        end = Spacing.lg,
                        top = Spacing.sm,
                        bottom = 96.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    if (offline) {
                        item(key = "offline_banner") {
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
                                    TextButton(onClick = { scope.launch { fetchQuietly(true) } }) { Text("Thử lại") }
                                }
                            }
                        }
                    }
                    if (current.session.isClosed) {
                        item(key = "closed_banner") {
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
                                    if (isHost && spaceWritable) {
                                        TextButton(
                                            onClick = {
                                                scope.launch {
                                                    try {
                                                        repo.setSessionClosed(sessionId, false)
                                                        fetchQuietly(showSpinner = false)
                                                        snackbar.showSnackbar("Đã mở lại buổi học / họp.")
                                                    } catch (e: Exception) {
                                                        snackbar.showSnackbar(friendlyError(e))
                                                    }
                                                }
                                            },
                                        ) { Text("Mở lại") }
                                    }
                                }
                            }
                        }
                    }

                    if (summaryTab) item(key = "master") {
                        val approved = current.session.review.orEmpty()
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                            if (approved.any { it.answer() != null }) {
                                Card(
                                    shape = MaterialTheme.shapes.large,
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                                    modifier = Modifier.fillMaxWidth().clickable { compare = true },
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
                                                "So sánh sổ cá nhân với ${approved.count { it.answer() != null }} ý đã chốt và bổ sung ngay",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                            )
                                        }
                                        Button(onClick = { compare = true }) {
                                            Text("Đối chiếu")
                                        }
                                    }
                                }
                            }
                            MasterNoteCard(
                                markdown = current.session.masterMarkdown,
                                ideas = approved,
                                posts = current.posts,
                                repo = repo,
                                isHost = isHost && spaceWritable,
                                canSummarize = isHost && spaceWritable && current.posts.isNotEmpty(),
                                onEdit = { showEditMaster = true },
                                onSummarizeAi = { autoStartAgent = false; showAgentSheet = true },
                                onFork = {
                                    scope.launch {
                                        try {
                                            val forked = repo.forkMaster(sessionId)
                                            val res = snackbar.showSnackbar(
                                                "Đã lưu bản tổng hợp về sổ riêng",
                                                actionLabel = "Mở ngay",
                                                duration = SnackbarDuration.Short,
                                            )
                                            if (res == SnackbarResult.ActionPerformed) onOpenNote(forked.noteId)
                                        } catch (e: Exception) {
                                            snackbar.showSnackbar(friendlyError(e))
                                        }
                                    }
                                },
                            )
                        }
                    }

                    if (tab == 0) {
                        item(key = "mine") {
                            MyNotebook(current, onOpenNote, online = !offline) { fetchQuietly(true) }
                        }
                    } else if (tab == 1) {
                        val members = current.members.orEmpty()
                        val postsByAuthor = current.posts.groupBy { it.authorUid }
                        val memberUids = members.map { it.uid }.toSet()
                        val sortedMembers = members.sortedWith(
                            compareBy<com.example.notecraft.data.remote.SpaceMemberDto> { it.uid != repo.currentUid }
                                .thenBy {
                                    val list = postsByAuthor[it.uid].orEmpty()
                                    when {
                                        list.any { p -> p.visibility != "ai" } -> 0
                                        list.any { p -> p.visibility == "ai" } -> 1
                                        else -> 2
                                    }
                                },
                        )
                        val orphanPosts = current.posts.filter { it.authorUid !in memberUids }

                        item(key = "roster-header") {
                            val sharedCount = postsByAuthor.keys.size
                            Row(
                                Modifier.fillMaxWidth().padding(top = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    "Mọi người · ${members.size} thành viên",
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

                        items(sortedMembers, key = { "member-${it.uid}" }) { member ->
                            val memberPosts = postsByAuthor[member.uid].orEmpty()
                            val memberName = member.displayName?.takeIf(String::isNotBlank) ?: member.email ?: "Thành viên"
                            val isMe = member.uid == repo.currentUid
                            val isMemberHost = member.role == "host"

                            if (memberPosts.isEmpty()) {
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
                                        InitialAvatar(name = memberName, seed = member.uid, size = 36.dp)
                                        Column(Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(memberName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                                if (isMe) {
                                                    StatusPill("Bạn", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                                                } else if (isMemberHost) {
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
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                    memberPosts.forEach { post ->
                                        PostCard(
                                            post = post,
                                            repo = repo,
                                            isAuthorHost = isMemberHost,
                                            canDelete = post.visibility == "legacy" && (post.authorUid == repo.currentUid || isHost),
                                            onComment = { commentPost = post },
                                            onFork = {
                                                scope.launch {
                                                    try {
                                                        val forked = repo.forkPost(post.id)
                                                        val res = snackbar.showSnackbar(
                                                            "Đã lưu về sổ riêng",
                                                            actionLabel = "Mở ngay",
                                                            duration = SnackbarDuration.Short,
                                                        )
                                                        if (res == SnackbarResult.ActionPerformed) onOpenNote(forked.noteId)
                                                    } catch (e: Exception) {
                                                        snackbar.showSnackbar(friendlyError(e))
                                                    }
                                                }
                                            },
                                            onDelete = {
                                                scope.launch {
                                                    try {
                                                        repo.deletePost(post.id)
                                                        fetchQuietly(showSpinner = false)
                                                    } catch (e: Exception) {
                                                        snackbar.showSnackbar(friendlyError(e))
                                                    }
                                                }
                                            },
                                            onReport = { reportTargetId = post.id },
                                        )
                                    }
                                }
                            }
                        }

                        if (orphanPosts.isNotEmpty()) {
                            items(orphanPosts, key = { it.id }) { post ->
                                PostCard(
                                    post = post,
                                    repo = repo,
                                    isAuthorHost = false,
                                    canDelete = post.visibility == "legacy" && (post.authorUid == repo.currentUid || isHost),
                                    onComment = { commentPost = post },
                                    onFork = {
                                        scope.launch {
                                            try {
                                                val forked = repo.forkPost(post.id)
                                                val res = snackbar.showSnackbar(
                                                    "Đã lưu về sổ riêng",
                                                    actionLabel = "Mở ngay",
                                                    duration = SnackbarDuration.Short,
                                                )
                                                if (res == SnackbarResult.ActionPerformed) onOpenNote(forked.noteId)
                                            } catch (e: Exception) {
                                                snackbar.showSnackbar(friendlyError(e))
                                            }
                                        }
                                    },
                                    onDelete = {
                                        scope.launch {
                                            try {
                                                repo.deletePost(post.id)
                                                fetchQuietly(showSpinner = false)
                                            } catch (e: Exception) {
                                                snackbar.showSnackbar(friendlyError(e))
                                            }
                                        }
                                    },
                                    onReport = { reportTargetId = post.id },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (compare && current != null) {
        androidx.compose.runtime.key(current.session.masterUpdatedAt, repo.currentUid) {
            SessionCompare(current, close = { compare = false }, open = onOpenNote)
        }
    }
    if (showEditMaster && current != null) {
        val previous = current.session.review.orEmpty()
        if (previous.isNotEmpty()) {
            ReviewDialog(previous, current.posts, onDismiss = { showEditMaster = false }) { edits ->
                repo.updateMaster(sessionId, edits.markdown(), edits)
                showEditMaster = false
                fetchQuietly(false)
            }
        } else EditMasterDialog(
            initial = current.session.masterMarkdown.orEmpty(),
            onDismiss = { showEditMaster = false },
            onSubmit = { markdown ->
                try {
                    repo.updateMaster(sessionId, markdown)
                    showEditMaster = false
                    fetchQuietly(showSpinner = false)
                    null
                } catch (e: Exception) {
                    friendlyError(e)
                }
            },
        )
    }

    commentPost?.let { post ->
        CommentsSheet(
            post = post,
            onDismiss = { commentPost = null },
            onLoad = { repo.listComments(post.id) },
            onSend = { text ->
                val created = repo.createComment(post.id, text)
                fetchQuietly(showSpinner = false)
                created
            },
        )
    }

    reportTargetId?.let { targetId ->
        ReportDialog(
            onDismiss = { reportTargetId = null },
            onSubmit = { reason ->
                try {
                    repo.report("post", targetId, reason)
                    reportTargetId = null
                    scope.launch { snackbar.showSnackbar("Đã gửi báo cáo cho quản trị viên.") }
                    null
                } catch (e: Exception) {
                    friendlyError(e)
                }
            },
        )
    }

    if (showCloseDialog && current != null) {
        val canAutoSummarize = current.posts.size >= 2
        fun closeSession(summarize: Boolean) {
            scope.launch {
                closingSession = true
                try {
                    repo.setSessionClosed(sessionId, true)
                    showCloseDialog = false
                    fetchQuietly(showSpinner = false)
                    if (summarize) {
                        autoStartAgent = true
                        showAgentSheet = true
                    } else {
                        snackbar.showSnackbar("Đã đóng buổi.")
                    }
                } catch (e: Exception) {
                    snackbar.showSnackbar(friendlyError(e))
                } finally {
                    closingSession = false
                }
            }
        }
        AlertDialog(
            onDismissRequest = { if (!closingSession) showCloseDialog = false },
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
                        enabled = !closingSession,
                        onClick = { closeSession(summarize = canAutoSummarize) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (closingSession) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(if (canAutoSummarize) "Đóng & gọi Thư ký AI" else "Đóng buổi")
                        }
                    }
                    if (canAutoSummarize) {
                        OutlinedButton(
                            enabled = !closingSession,
                            onClick = { closeSession(summarize = false) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Chỉ đóng, tổng hợp sau") }
                    }
                    TextButton(
                        enabled = !closingSession,
                        onClick = { showCloseDialog = false },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Hủy") }
                }
            },
        )
    }

    if (showAgentSheet && current != null) {
        SessionAgentSheet(
            sessionId = sessionId,
            sessionTitle = current.session.title,
            posts = current.posts,
            repo = repo,
            isHost = isHost && spaceWritable,
            sessionOpen = !current.session.isClosed,
            autoStart = autoStartAgent,
            onDismiss = { showAgentSheet = false; autoStartAgent = false },
            onApplyMaster = { masterMarkdown, outputId, review, versions ->
                repo.updateMaster(sessionId, masterMarkdown, review, current.posts.map { it.id }, versions)
                tab = 2
                if (outputId != null) {
                    runCatching { container.agents.decide(outputId, accepted = true) }
                }
                showAgentSheet = false
                autoStartAgent = false
                fetchQuietly(showSpinner = false)
                snackbar.showSnackbar("Đã công bố bản chung.")
            },
            onSavePersonal = { masterMarkdown ->
                val saved = container.notes.save(
                    NoteEntity(
                        userId = container.auth.uid,
                        title = "${current.session.title} (AI tổng hợp)",
                        content = masterMarkdown,
                    ),
                )
                showAgentSheet = false
                autoStartAgent = false
                val res = snackbar.showSnackbar(
                    "Đã lưu bản tổng hợp về sổ riêng",
                    actionLabel = "Mở ngay",
                    duration = SnackbarDuration.Short,
                )
                if (res == SnackbarResult.ActionPerformed) onOpenNote(saved.id)
            },
        )
    }
}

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
private fun SessionAudioCard(label: String, fileName: String, repo: SpaceRepository) {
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

@Composable
private fun MasterNoteCard(
    ideas: List<SessionIdea>,
    posts: List<SpacePostDto>,
    markdown: String?,
    repo: SpaceRepository,
    isHost: Boolean,
    canSummarize: Boolean,
    onEdit: () -> Unit,
    onSummarizeAi: () -> Unit,
    onFork: () -> Unit,
) {
    val hasContent = !markdown.isNullOrBlank()
    // Khi đã có các thẻ ý (ideas), bỏ khung Card bọc ngoài để không lồng 3 lớp viền và giữ đủ chiều ngang cho công thức LaTeX.
    if (hasContent && ideas.isNotEmpty()) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    IconLabel(
                        NcIcons.Summary,
                        "Bản tổng hợp",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        iconSize = 20.dp,
                    )
                    Text(
                        "Từ ${posts.size} đóng góp · ${ideas.size} ý kiến thức",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isHost) {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Filled.Edit, contentDescription = "Sửa bản tổng hợp", modifier = Modifier.size(18.dp))
                    }
                }
            }
            IdeaCards(ideas, posts)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedButton(onClick = onFork) { Text("Lưu về sổ") }
                if (canSummarize) {
                    TextButton(onClick = onSummarizeAi) { Text("Tổng hợp lại") }
                }
            }
        }
        return
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    IconLabel(
                        NcIcons.Summary,
                        "Bản tổng hợp",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        iconSize = 20.dp,
                    )
                    if (hasContent) {
                        Text(
                            "Từ ${posts.size} đóng góp",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (isHost) {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Filled.Edit, contentDescription = "Sửa bản tổng hợp", modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (hasContent) {
                RichSessionContent(markdown = markdown!!, repo = repo)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedButton(onClick = onFork) { Text("Lưu về sổ") }
                    if (canSummarize) {
                        TextButton(onClick = onSummarizeAi) { Text("Tổng hợp lại") }
                    }
                }
            } else {
                Text(
                    if (isHost) "Chưa có bản tổng hợp. Thư ký AI sẽ gom các ghi chú được góp, chỉ ra chỗ ghi lệch nhau để bạn chốt."
                    else "Chủ phòng chưa công bố bản tổng hợp cho buổi này.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (canSummarize) {
                    Button(onClick = onSummarizeAi, modifier = Modifier.fillMaxWidth()) {
                        Icon(NcIcons.Summary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Gọi Thư ký AI tổng hợp")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionAgentSheet(
    posts: List<SpacePostDto>,
    sessionId: String,
    sessionTitle: String,
    repo: SpaceRepository,
    isHost: Boolean,
    sessionOpen: Boolean = false,
    autoStart: Boolean = false,
    onDismiss: () -> Unit,
    onApplyMaster: suspend (masterMarkdown: String, outputId: String?, review: List<SessionIdea>, versions: Map<String, String>?) -> Unit,
    onSavePersonal: suspend (masterMarkdown: String) -> Unit,
) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val steps = remember { mutableStateListOf<String>() }
    var modes by remember { mutableStateOf(BUILTIN_SESSION_MODES) }
    var selectedMode by remember { mutableStateOf(BUILTIN_SESSION_MODES.first()) }
    var running by remember { mutableStateOf(false) }
    var finishedRun by remember { mutableStateOf<AgentRun?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var acting by remember { mutableStateOf(false) }
    var autoStarted by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val dynamic = runCatching { container.agents.skills() }.getOrDefault(emptyList()).map {
            SessionAiMode(
                id = "sys:${it.slug}",
                label = "@${it.title}",
                request = "Tổng hợp buổi '$sessionTitle' theo quy trình @${it.title} và kiểm tra các điểm ghi lệch nhau giữa các ghi chú.",
                skillSlug = it.slug,
            )
        }
        modes = BUILTIN_SESSION_MODES + dynamic
    }

    fun startRun(mode: SessionAiMode) {
        if (running) return
        scope.launch {
            steps.clear()
            finishedRun = null
            error = null
            running = true
            try {
                container.agents.runSession(
                    sessionId = sessionId,
                    request = mode.request,
                    skillSlug = mode.skillSlug,
                    skillPrompt = mode.skillPrompt,
                ).collect { ev ->
                    when (ev) {
                        is AgentEvent.Started -> steps += "Thư ký AI đã nhận việc"
                        is AgentEvent.Step -> {
                            val label = when {
                                ev.step.kind == "tool" && ev.step.tool == "read_session_posts" -> "Đang đọc các ghi chú được góp"
                                ev.step.kind == "tool" && ev.step.tool == "search_notes" -> "Đang đối chiếu với ghi chú cũ"
                                ev.step.kind == "tool" && ev.step.tool == "propose_session_master" -> "Đang soạn bản tổng hợp"
                                ev.step.kind == "tool" && ev.step.tool == "create_reminder" -> "Đang đề xuất lịch nhắc"
                                ev.step.kind == "model" -> "Đang so sánh các ý"
                                else -> return@collect
                            }
                            steps += label
                        }
                        is AgentEvent.Finished -> {
                            finishedRun = ev.run
                            if (ev.run.status != "done" || ev.run.output == null) {
                                error = "Thư ký AI chưa tổng hợp xong (${ev.run.reason ?: ev.run.status}). Hãy thử lại."
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                error = friendlyError(e)
            } finally {
                running = false
            }
        }
    }

    LaunchedEffect(autoStart) {
        if (autoStart && !autoStarted) {
            autoStarted = true
            startRun(selectedMode)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            IconLabel(
                NcIcons.Summary,
                "Thư ký AI · $sessionTitle",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                iconSize = 20.dp,
            )

            // Chỉ chọn chế độ trước khi chạy; đang chạy hoặc đã có kết quả thì ẩn cho gọn.
            if (!running && finishedRun == null) {
                var showMoreModes by remember { mutableStateOf(selectedMode !in BUILTIN_SESSION_MODES) }
                val extraModes = modes - BUILTIN_SESSION_MODES.toSet()
                Text(
                    "Tổng hợp theo kiểu:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.material3.SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    BUILTIN_SESSION_MODES.forEachIndexed { i, mode ->
                        SegmentedButton(
                            selected = selectedMode.id == mode.id,
                            onClick = { selectedMode = mode },
                            shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(i, BUILTIN_SESSION_MODES.size),
                        ) { Text(mode.label) }
                    }
                }
                if (extraModes.isNotEmpty()) {
                    TextButton(
                        onClick = { showMoreModes = !showMoreModes },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    ) { Text(if (showMoreModes) "Ẩn quy trình riêng" else "Quy trình riêng của bạn (${extraModes.size})") }
                    if (showMoreModes) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(extraModes, key = { it.id }) { mode ->
                                FilterChip(
                                    selected = selectedMode.id == mode.id,
                                    onClick = { selectedMode = mode },
                                    label = { Text(mode.label.removePrefix("@")) },
                                )
                            }
                        }
                    }
                }
                Button(
                    onClick = { startRun(selectedMode) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Bắt đầu tổng hợp")
                }
            }

            // Chỉ hiện bước đang làm cạnh vòng xoay; xong thì ẩn hết.
            if (running) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(steps.lastOrNull()?.plus("…") ?: "Đang chuẩn bị…", style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (error != null) {
                Text(error!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { startRun(selectedMode) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Thử lại")
                }
            }

            val output = finishedRun?.output
            val content = output?.content
            val masterProposal = content?.sessionMasters?.firstOrNull { it.sessionId == sessionId }
            var review by remember(output?.id) { mutableStateOf(masterProposal?.ideas.orEmpty().map {
                it.copy(choice = if (it.options.size > 1) -3 else 0)
            }) }
            val read = masterProposal?.readIds.orEmpty().toSet()
            val upToDate = read == posts.map { it.id }.toSet() && posts.all {
                it.visibility == "legacy" || masterProposal?.readVersions?.get(it.id) == it.revision
            }
            val ready = review.isNotEmpty() && review.all { it.ready() } && upToDate
            val masterMarkdown = if (review.isEmpty()) masterProposal?.masterMarkdown ?: content?.masterMarkdown else review.markdown()
            val conflicts = (masterProposal?.conflicts ?: content?.conflicts).orEmpty()
            val reminders = content?.reminders.orEmpty()

            if (output != null && content != null) {
                if (!content.summary.isNullOrBlank()) {
                    Text(content.summary, style = MaterialTheme.typography.bodyMedium)
                }

                // Đã có danh sách ý thì các ô "Cần chốt" bên dưới đã nêu từng chỗ lệch kèm nguồn: không lặp lại.
                if (conflicts.isNotEmpty() && review.isEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconLabel(
                                NcIcons.Warning,
                                "Phát hiện thông tin ghi lệch nhau (${conflicts.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            conflicts.forEach { item ->
                                Text(
                                    "• $item",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }

                Text(
                    "Đã đọc " + read.size + "/" + posts.size + " ghi chú · chỉ đọc chữ, không đọc ảnh hay ghi âm.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!upToDate || review.isEmpty()) {
                    val changed = posts.count {
                        it.visibility != "legacy" && it.id in read && masterProposal?.readVersions?.get(it.id) != it.revision
                    }
                    val added = posts.count { it.id !in read }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                when {
                                    review.isEmpty() -> "Bản nháp chưa có danh sách ý để chốt."
                                    changed + added > 0 -> buildString {
                                        append("Sau khi Thư ký đọc, ")
                                        if (changed > 0) append("$changed ghi chú đã được sửa")
                                        if (changed > 0 && added > 0) append(" và ")
                                        if (added > 0) append("$added ghi chú mới được góp")
                                        append(".")
                                    }
                                    else -> "Có ghi chú đã gỡ khỏi buổi sau khi Thư ký đọc."
                                } + if (sessionOpen) " Buổi còn mở nên mọi người vẫn sửa được; đóng buổi trước để chốt ổn định." else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            TextButton(
                                enabled = !acting && !running,
                                onClick = { startRun(selectedMode) },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            ) { Text("Tổng hợp lại với bản mới nhất") }
                        }
                    }
                }
                if (!masterMarkdown.isNullOrBlank()) {
                    if (review.isNotEmpty()) {
                        if (isHost && review.any { !it.ready() }) Text("Xác nhận từng điểm lệch hoặc chọn Chưa xác định trước khi công bố.")
                        IdeaCards(review, posts, if (!isHost || acting) null else { index, value ->
                            review = review.toMutableList().also { it[index] = value }
                        })
                    } else Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(Spacing.md)) {
                            Text(
                                "Xem trước Bản tổng hợp chuẩn",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(6.dp))
                            RichSessionContent(markdown = masterMarkdown, repo = repo)
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        if (isHost) {
                            Button(
                                enabled = !acting && ready,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        acting = true
                                        try {
                                            onApplyMaster(masterMarkdown, output.id, review, masterProposal?.readVersions)
                                        } catch (e: Exception) {
                                            error = friendlyError(e)
                                        } finally {
                                            acting = false
                                        }
                                    }
                                },
                            ) { Text("Công bố") }
                        }
                        OutlinedButton(
                            enabled = !acting,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    acting = true
                                    try {
                                        onSavePersonal(masterMarkdown)
                                    } catch (e: Exception) {
                                        error = friendlyError(e)
                                    } finally {
                                        acting = false
                                    }
                                }
                            },
                        ) { Text("Lưu sổ riêng") }
                    }
                    TextButton(
                        enabled = !acting && !running,
                        onClick = { startRun(selectedMode) },
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Text("Tổng hợp lại")
                    }
                }

                if (reminders.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Đề xuất nhắc lịch", style = MaterialTheme.typography.titleSmall)
                    reminders.forEach { r ->
                        ReminderRow(r) {
                            val startMs = runCatching { Instant.parse(r.at).toEpochMilli() }
                                .getOrElse { System.currentTimeMillis() + 3_600_000L }
                            val intent = Intent(Intent.ACTION_INSERT).apply {
                                data = CalendarContract.Events.CONTENT_URI
                                putExtra(CalendarContract.Events.TITLE, r.text)
                                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
                                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMs + 3_600_000L)
                            }
                            runCatching { context.startActivity(intent) }
                        }
                    }
                }
            }

            Spacer(Modifier.height(Spacing.lg))
        }
    }
}

@Composable
private fun ReminderRow(reminder: ReminderProposal, onAddCalendar: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Column(Modifier.weight(1f)) {
            Text(reminder.text, style = MaterialTheme.typography.bodyMedium)
            Text(
                reminder.at,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onAddCalendar) { Text("Đặt lịch") }
    }
}

@Composable
private fun PostCard(
    post: SpacePostDto,
    repo: SpaceRepository,
    isAuthorHost: Boolean = false,
    canDelete: Boolean,
    onComment: () -> Unit,
    onFork: () -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val isMe = post.authorUid == repo.currentUid
    if (post.visibility == "ai") {
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                InitialAvatar(name = post.authorName, seed = post.authorUid, size = 36.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(post.authorName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (isMe) StatusPill("Bạn", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                        else if (isAuthorHost) StatusPill("Chủ phòng", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    IconLabel(
                        ShareMode.Summary.icon,
                        ShareMode.Summary.label + " · bản gốc riêng tư",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        iconSize = 14.dp,
                    )
                }
            }
        }
        return
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Spacing.lg)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                InitialAvatar(name = post.authorName, seed = post.authorUid, size = 36.dp)
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(post.authorName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (isMe) StatusPill("Bạn", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                        else if (isAuthorHost) StatusPill("Chủ phòng", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    Text(
                        buildString {
                            append(if (post.visibility == "legacy") "Đoạn đã chia sẻ trước đây" else "Đã chia sẻ")
                            post.updatedAt?.let { append(" · ${NoteText.formatTime(it)}") }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Tùy chọn ghi chú")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Báo cáo nội dung") },
                            onClick = { menuOpen = false; onReport() },
                        )
                        if (canDelete) {
                            DropdownMenuItem(
                                text = { Text("Xóa đoạn cũ") },
                                leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                onClick = { menuOpen = false; onDelete() },
                            )
                        }
                    }
                }
            }
            if (post.title.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(post.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            val isLong = remember(post.content) { post.content.length > 360 || post.content.lines().size > 7 }
            var expanded by remember(post.id) { mutableStateOf(false) }
            val shownContent = remember(post.content, isLong, expanded) {
                if (!isLong || expanded) post.content
                else post.content.lines().take(7).joinToString("\n").take(360).trimEnd() + "…"
            }
            RichSessionContent(markdown = shownContent, repo = repo)
            if (isLong) {
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    Text(if (expanded) "Thu gọn" else "Xem thêm")
                }
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(onClick = onComment) {
                    Text("Bình luận (${post.commentCount})")
                }
                TextButton(onClick = onFork) {
                    Text("Lưu về sổ")
                }
            }
        }
    }
}

@Composable
private fun EditMasterDialog(
    initial: String,
    onDismiss: () -> Unit,
    onSubmit: suspend (String) -> String?,
) {
    var text by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sửa bản tổng hợp") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    label = { Text("Markdown / LaTeX") },
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    scope.launch {
                        saving = true
                        error = onSubmit(text)
                        saving = false
                    }
                },
            ) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommentsSheet(
    post: SpacePostDto,
    onDismiss: () -> Unit,
    onLoad: suspend () -> List<PostCommentDto>,
    onSend: suspend (String) -> PostCommentDto,
) {
    var comments by remember { mutableStateOf<List<PostCommentDto>>(emptyList()) }
    var input by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(post.id) {
        loading = true
        try {
            comments = onLoad()
        } catch (e: Exception) {
            error = friendlyError(e)
        } finally {
            loading = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Text(
                post.title.ifBlank { "Bình luận về ghi chú" },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Spacing.sm))
            if (loading) {
                Text("Đang tải bình luận…", style = MaterialTheme.typography.bodySmall)
            } else if (comments.isEmpty()) {
                Text(
                    "Chưa có bình luận nào. Hỏi ngay chỗ chưa hiểu nhé.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 320.dp),
                ) {
                    items(comments, key = { it.id }) { c ->
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Text(c.authorName, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Text(c.content, style = MaterialTheme.typography.bodyMedium)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
            if (error != null) {
                Spacer(Modifier.height(4.dp))
                Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(Spacing.sm))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; error = null },
                    placeholder = { Text("Viết câu hỏi hoặc góp ý…") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = !sending && input.isNotBlank(),
                    onClick = {
                        scope.launch {
                            sending = true
                            try {
                                val created = onSend(input)
                                comments = comments + created
                                input = ""
                            } catch (e: Exception) {
                                error = friendlyError(e)
                            } finally {
                                sending = false
                            }
                        }
                    },
                ) { Text("Gửi") }
            }
            Spacer(Modifier.height(Spacing.md))
        }
    }
}

@Composable
private fun ReportDialog(
    onDismiss: () -> Unit,
    onSubmit: suspend (String) -> String?,
) {
    var reason by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Báo cáo nội dung") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it; error = null },
                    label = { Text("Lý do báo cáo") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    scope.launch {
                        saving = true
                        error = onSubmit(reason)
                        saving = false
                    }
                },
            ) { Text("Gửi") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
    )
}
