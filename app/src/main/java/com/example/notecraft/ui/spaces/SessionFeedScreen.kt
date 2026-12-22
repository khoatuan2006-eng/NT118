package com.example.notecraft.ui.spaces

import androidx.compose.foundation.layout.width
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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

internal val LocalSessionPaneVisible = androidx.compose.runtime.compositionLocalOf { true }

// An unplaced pane retains Compose state without drawing or receiving touch events.
@Composable
private fun SessionPane(visible: Boolean, content: @Composable () -> Unit) {
    val entrance = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(visible) {
        if (visible) entrance.animateTo(1f, androidx.compose.animation.core.tween(140))
        else entrance.snapTo(0f)
    }
    androidx.compose.ui.layout.Layout(content = {
        androidx.compose.runtime.CompositionLocalProvider(LocalSessionPaneVisible provides visible) {
            Box(Modifier.fillMaxSize()) { content() }
        }
    }) { children, constraints ->
        // Reuse the previous measurement when constraints haven't changed.
        val pane = children.single().measure(constraints)
        layout(pane.width, pane.height) {
            if (visible) pane.placeRelativeWithLayer(0, 0) {
                alpha = 0.88f + 0.12f * entrance.value
                translationY = 5.dp.toPx() * (1f - entrance.value)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionFeedScreen(
    sessionId: String,
    startInCompare: Boolean = false,
    initialCompareNoteId: String? = null,
    requestedTab: Int,
    consumeTab: () -> Unit,
    onHome: () -> Unit,
    editor: @Composable (String, Boolean, @Composable (com.example.notecraft.ui.editor.NoteEditorViewModel) -> Unit, (Boolean) -> Unit) -> Unit,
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
    var lostAccess by remember { mutableStateOf(false) }
    val personalList = androidx.compose.foundation.lazy.rememberLazyListState()
    val feedList = androidx.compose.foundation.lazy.rememberLazyListState()
    val summaryList = androidx.compose.foundation.lazy.rememberLazyListState()
    var tab by rememberSaveable(sessionId) { mutableStateOf(if (startInCompare) 2 else 0) }
    var summaryMode by rememberSaveable(sessionId) { mutableStateOf(if (startInCompare) 1 else 0) }
    var autoSelectedTab by rememberSaveable(sessionId) { mutableStateOf(startInCompare) }
    var showEditMaster by remember { mutableStateOf(false) }
    var showAgentSheet by remember { mutableStateOf(false) }
    var autoStartAgent by remember { mutableStateOf(false) }
    var showCloseDialog by remember { mutableStateOf(false) }
    var closingSession by remember { mutableStateOf(false) }
    var commentPost by remember { mutableStateOf<SpacePostDto?>(null) }
    var reportTargetId by remember { mutableStateOf<String?>(null) }

    suspend fun fetchQuietly(showSpinner: Boolean) {
        if (showSpinner) loading = true
        try {
            detail = repo.getSession(sessionId)
            offline = false
            lostAccess = false
        } catch (e: Exception) {
            // Máy chủ trả lời (vd. bị mời khỏi phòng) thì không dùng bản cũ; chỉ mất kết nối mới xem bản lưu.
            val http = (e as? retrofit2.HttpException) ?: (e.cause as? retrofit2.HttpException)
            val reachedServer = http != null
            if (http != null && (http.code() == 403 || http.code() == 404)) {
                detail = null
                offline = false
                lostAccess = true
                return
            }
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
            if (!lostAccess) fetchQuietly(showSpinner = false)
        }
    }

    // Vào buổi lần đầu: ưu tiên Ghi chú nếu đang học, ưu tiên Bản chung nếu đã công bố (không tự đổi khi đang thao tác).
    LaunchedEffect(detail?.session?.id) {
        val loaded = detail ?: return@LaunchedEffect
        if (!autoSelectedTab) {
            autoSelectedTab = true
            val hasPublished = !loaded.session.masterMarkdown.isNullOrBlank() ||
                loaded.session.review.orEmpty().any { it.answer() != null }
            if (hasPublished || loaded.session.isClosed) {
                tab = 2
            }
        }
    }

    val current = detail
    val isHost = current?.myRole == "host"
    val spaceWritable = current != null && !current.session.isArchived && !current.session.isLocked
    val summaryTab = tab == 2
    val link = current?.notebook
    val linkedId = link?.noteId
    val comparison = remember(container.auth.uid, sessionId, initialCompareNoteId, linkedId) {
        ComparisonDraft(initialCompareNoteId ?: linkedId)
    }
    val savedEditor = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var settings by rememberSaveable(sessionId) { mutableStateOf(false) }
    var available by remember(linkedId) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(linkedId) {
        if (linkedId != null) {
            available = container.notes.get(linkedId)?.isDeleted == false
        }
    }
    LaunchedEffect(requestedTab) {
        if (requestedTab >= 0) {
            tab = requestedTab
            settings = requestedTab == 0
            summaryMode = if (requestedTab == 2) 1 else 0
            consumeTab()
        }
    }
    fun showNote(id: String) {
        if (id == detail?.notebook?.noteId) {
            available = true
            settings = false
            tab = 0
        } else onOpenNote(id)
    }
    fun selectTab(index: Int) {
        if (index == 0) settings = false
        tab = index
    }
    fun back() {
        if (summaryTab && summaryMode == 1) summaryMode = 0
        else if (tab == 0 && settings && available == true) settings = false
        else onBack()
    }
    androidx.activity.compose.BackHandler(enabled = (summaryTab && summaryMode == 1) || (tab == 0 && settings && available == true)) {
        back()
    }
    val writing = tab == 0 && !settings && current != null && linkedId != null && available == true
    var editorVisited by remember(linkedId) { mutableStateOf(false) }
    var lastFeed by remember(sessionId) { mutableStateOf<Int?>(null) }
    androidx.compose.runtime.SideEffect {
        if (writing) editorVisited = true
        else if (tab != 0) lastFeed = tab
    }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    if ((writing || editorVisited) && current != null && link != null && linkedId != null && available == true) {
        SessionPane(writing) {
            savedEditor.SaveableStateProvider(linkedId) {
                editor(linkedId, writing, { model ->
                    SessionTabs(current, 0) { next ->
                        if (next != 0) {
                            focusManager.clearFocus(force = true)
                            model.saveThen { selectTab(next) }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        TextButton(
                            modifier = Modifier.weight(1f),
                            onClick = { focusManager.clearFocus(force = true); model.saveThen { settings = true } },
                        ) {
                            Text(
                                current.spaceName + " · " + notebookShortMode(link.visibility) +
                                    if (offline) " · Ngoại tuyến" else if (current.session.isClosed) " · Đã đóng" else "",
                                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { model.saveThen { onHome() } }) { Text("Về sổ") }
                    }
                }, { compare ->
                    if (compare) {
                        summaryMode = 1
                        tab = 2
                    } else settings = true
                })
            }
        }
    }

    fun reopenSession() {
        scope.launch {
            try {
                repo.setSessionClosed(sessionId, false)
                fetchQuietly(showSpinner = false)
                snackbar.showSnackbar("Đã mở lại buổi.")
            } catch (e: Exception) {
                snackbar.showSnackbar(friendlyError(e))
            }
        }
    }

    fun forkPost(post: SpacePostDto) {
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
    }

    fun deletePost(post: SpacePostDto) {
        scope.launch {
            try {
                repo.deletePost(post.id)
                fetchQuietly(showSpinner = false)
            } catch (e: Exception) {
                snackbar.showSnackbar(friendlyError(e))
            }
        }
    }

    @Composable
    fun FeedPostCard(post: SpacePostDto, isAuthorHost: Boolean) {
        PostCard(
            post = post,
            repo = repo,
            isAuthorHost = isAuthorHost,
            canDelete = post.visibility == "legacy" && (post.authorUid == repo.currentUid || isHost),
            onComment = { commentPost = post },
            onFork = { forkPost(post) },
            onDelete = { deletePost(post) },
            onReport = { reportTargetId = post.id },
        )
    }

    // Keep only the last feed, never run comparisons while the user is writing.
    if (!writing || (lastFeed != null && (lastFeed != 2 || summaryMode == 0))) {
        SessionPane(!writing) {
            val feedTab = if (writing) lastFeed ?: tab else tab
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    SessionTopBar(
                        current = current,
                        isHost = isHost,
                        spaceWritable = spaceWritable,
                        offline = offline,
                        loading = loading,
                        onBack = ::back,
                        onHome = onHome,
                        onOpenAgent = { autoStartAgent = false; showAgentSheet = true },
                        onRefresh = { scope.launch { fetchQuietly(showSpinner = true) } },
                        onRequestClose = { showCloseDialog = true },
                        onReopen = ::reopenSession,
                    )
                },
                snackbarHost = { SnackbarHost(snackbar) },
            ) { padding ->
                Column(Modifier.padding(padding).fillMaxSize()) {
                    if (current != null) {
                        SessionTabs(current, feedTab, onSelect = ::selectTab)
                    }
                    when {
                        loading && current == null -> LoadingState("Đang tải buổi")
                        lostAccess -> EmptyState(
                            icon = rememberVectorPainter(NcIcons.People),
                            title = "Không còn quyền mở buổi này",
                            body = "Bạn đã rời phòng, không còn trong danh sách thành viên hoặc buổi đã bị gỡ. Các ghi chú trong sổ cá nhân của bạn vẫn được giữ nguyên.",
                            action = {
                                Button(onClick = onBack) {
                                    Text("Quay lại sổ cá nhân")
                                }
                            },
                        )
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
                        !autoSelectedTab || (tab == 0 && linkedId != null && available == null) ->
                            LoadingState("Đang mở ghi chú")
                        else -> LazyColumn(
                            state = when (feedTab) { 0 -> personalList; 1 -> feedList; else -> summaryList },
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
                                    SessionOfflineBanner(onRetry = { scope.launch { fetchQuietly(true) } })
                                }
                            }
                            if (current.session.isClosed) {
                                item(key = "closed_banner") {
                                    SessionClosedBanner(canReopen = isHost && spaceWritable, onReopen = ::reopenSession)
                                }
                            }

                            if (feedTab == 2) item(key = "master") {
                                val approved = current.session.review.orEmpty()
                                val approvedCount = approved.count { it.answer() != null }
                                Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                        SegmentedButton(
                                            selected = summaryMode == 0,
                                            onClick = { summaryMode = 0 },
                                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                            label = { Text("Tất cả") },
                                        )
                                        SegmentedButton(
                                            selected = summaryMode == 1,
                                            onClick = { summaryMode = 1 },
                                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                            label = { Text("Đối chiếu với tôi") },
                                        )
                                    }
                                    if (summaryMode == 0) {
                                        if (approvedCount > 0) {
                                            CompareCallout(approvedCount, onCompare = { summaryMode = 1 })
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
                                    } else {
                                        SessionCompareInline(
                                            draft = comparison,
                                            detail = current,
                                            preferredNoteId = initialCompareNoteId,
                                            online = !offline,
                                            onReloadSession = { fetchQuietly(showSpinner = false) },
                                            onSwitchToAll = { summaryMode = 0 },
                                            open = ::showNote,
                                        )
                                    }
                                }
                            }

                            if (feedTab == 0) {
                                item(key = "mine") {
                                    MyNotebook(current, ::showNote, online = !offline) { fetchQuietly(true) }
                                }
                            } else if (feedTab == 1) {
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
                                    RosterHeader(memberCount = members.size, sharedCount = postsByAuthor.keys.size)
                                }

                                items(sortedMembers, key = { "member-${it.uid}" }) { member ->
                                    val memberPosts = postsByAuthor[member.uid].orEmpty()
                                    val memberName = member.displayName?.takeIf(String::isNotBlank) ?: member.email ?: "Thành viên"
                                    val isMemberHost = member.role == "host"

                                    if (memberPosts.isEmpty()) {
                                        SilentMemberCard(
                                            memberName = memberName,
                                            uid = member.uid,
                                            isMe = member.uid == repo.currentUid,
                                            isHost = isMemberHost,
                                        )
                                    } else {
                                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                            memberPosts.forEach { post -> FeedPostCard(post, isAuthorHost = isMemberHost) }
                                        }
                                    }
                                }

                                if (orphanPosts.isNotEmpty()) {
                                    items(orphanPosts, key = { it.id }) { post -> FeedPostCard(post, isAuthorHost = false) }
                                }
                            }
                        }
                    }
                }
            }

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
        CloseSessionDialog(
            canAutoSummarize = current.posts.size >= 2,
            closing = closingSession,
            onDismiss = { showCloseDialog = false },
            onClose = { summarize ->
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
