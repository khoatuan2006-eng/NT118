package com.example.notecraft.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.NavBackStackEntry
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.notecraft.ui.editor.NoteEditorViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.notecraft.NoteCraftApp
import com.example.notecraft.ai.FormulaContract
import com.example.notecraft.ai.FormulaScreen
import com.example.notecraft.ui.account.AccountScreen
import com.example.notecraft.ui.chat.ChatScreen
import com.example.notecraft.ui.editor.NoteEditorScreen
import com.example.notecraft.ui.login.CodeScreen
import com.example.notecraft.ui.login.EmailLoginViewModel
import com.example.notecraft.ui.login.LoginScreen
import com.example.notecraft.ui.notes.NoteListScreen
import com.example.notecraft.ui.onboarding.OnboardingScreen
import com.example.notecraft.ui.spaces.SessionFeedScreen
import com.example.notecraft.ui.spaces.SpaceDetailScreen
import com.example.notecraft.ui.spaces.SpaceListScreen
import kotlinx.coroutines.flow.MutableStateFlow

object Routes {
    const val LOGIN = "login"
    const val LOGIN_CODE = "login/code"
    const val ONBOARDING = "onboarding?email={email}"
    const val NOTES = "notes"
    const val EDITOR = "editor?noteId={noteId}&folder={folder}"
    const val FORMULA = "formula?context={context}"
    const val ACCOUNT = "account"
    const val CHAT = "chat?noteId={noteId}"
    const val SPACES = "spaces"
    const val SPACE_DETAIL = "spaces/{spaceId}"
    const val SESSION_FEED = "sessions/{sessionId}?compare={compare}&noteId={noteId}"
    const val INSERT_KEY = "chat_insert_text"

    /** [email] chỉ để gợi ý tên hiển thị. */
    fun onboarding(email: String) = "onboarding?email=${android.net.Uri.encode(email)}"
    fun spaceDetail(spaceId: String) = "spaces/$spaceId"
    fun sessionFeed(sessionId: String, compare: Boolean = false, noteId: String? = null): String {
        if (!compare && noteId.isNullOrBlank()) return "sessions/$sessionId"
        val params = buildList {
            if (compare) add("compare=true")
            if (!noteId.isNullOrBlank()) add("noteId=${android.net.Uri.encode(noteId)}")
        }
        return "sessions/$sessionId?${params.joinToString("&")}"
    }

    fun editor(noteId: String?, folder: String? = null) = when {
        noteId != null -> "editor?noteId=$noteId"
        !folder.isNullOrBlank() -> "editor?folder=${android.net.Uri.encode(folder)}"
        else -> "editor"
    }
    fun chat(noteId: String?) = if (noteId == null) "chat" else "chat?noteId=$noteId"
    /** [context] = tiêu đề ghi chú, để AI giải thích công thức đúng môn học. */
    fun formula(context: String?) =
        if (context.isNullOrBlank()) "formula" else "formula?context=${android.net.Uri.encode(context)}"
}

@Composable
fun AppNav(openNoteId: MutableStateFlow<String?>, invitation: MutableStateFlow<String?>) {
    val container = appContainer()
    val nav = rememberNavController()
    val pendingFolderId = remember { MutableStateFlow<String?>(null) }
    val folderToOpen by pendingFolderId.collectAsStateWithLifecycle()
    val start = remember {
        if (container.auth.uid.isNotEmpty() || container.auth.guestChosen) Routes.NOTES else Routes.LOGIN
    }

    // Mở ghi chú từ thông báo nhắc ôn tập
    val pendingNote by openNoteId.collectAsStateWithLifecycle()
    LaunchedEffect(pendingNote) {
        pendingNote?.let {
            if (container.auth.uid.isNotEmpty() || container.auth.guestChosen) {
                if (it == com.example.notecraft.MainActivity.NEW_NOTE) nav.navigate(Routes.editor(null))
                else if (container.notes.get(it)?.isDeleted == false) nav.navigate(Routes.editor(it))
            }
            openNoteId.value = null
        }
    }

    val pendingInvite by invitation.collectAsStateWithLifecycle()
    LaunchedEffect(pendingInvite) {
        if (pendingInvite != null) {
            if (container.spaces.isSignedIn) nav.navigate(Routes.SPACES) { launchSingleTop = true }
            else nav.navigate(Routes.LOGIN) { launchSingleTop = true }
        }
    }

    NavHost(navController = nav, startDestination = start) {
        // Vào app sau khi đăng nhập xong (hoặc chọn dùng không cần tài khoản).
        fun enterApp() {
            nav.resetTo(Routes.NOTES)
            if (invitation.value != null && container.spaces.isSignedIn) nav.navigate(Routes.SPACES)
            else invitation.value = null
        }
        composable(Routes.LOGIN) { entry ->
            LoginScreen(
                emailVm = emailLoginViewModel(entry),
                onCode = { nav.navigate(Routes.LOGIN_CODE) { launchSingleTop = true } },
                onDone = ::enterApp,
            )
        }
        composable(Routes.LOGIN_CODE) { entry ->
            // Chung ViewModel với màn chào để quay lại vẫn còn email.
            val login = remember(entry) { nav.getBackStackEntry(Routes.LOGIN) }
            val vm = emailLoginViewModel(login) ?: return@composable
            CodeScreen(
                vm = vm,
                onBack = { nav.popBackStack(Routes.LOGIN, inclusive = false) },
                onDone = { done ->
                    // Máy chủ chưa cấp phiên cho đăng nhập email: tạm dùng app ở chế độ không tài khoản.
                    container.auth.guestChosen = true
                    if (done.isNewUser) nav.resetTo(Routes.onboarding(done.email)) else enterApp()
                },
            )
        }
        composable(
            Routes.ONBOARDING,
            arguments = listOf(navArgument("email") {
                type = NavType.StringType
                defaultValue = ""
            }),
        ) {
            OnboardingScreen(onDone = ::enterApp)
        }
        composable(Routes.NOTES) {
            NoteListScreen(
                onOpenNote = { nav.navigate(Routes.editor(it)) },
                onNewNote = { folder -> nav.navigate(Routes.editor(null, folder)) },
                onAccount = { nav.navigate(Routes.ACCOUNT) },
                onChat = { nav.navigate(Routes.chat(null)) },
                onSpaces = { nav.navigate(Routes.SPACES) { launchSingleTop = true; restoreState = true } },
                onOpenSpace = { spaceId -> nav.navigate(Routes.spaceDetail(spaceId)) },
                pendingFolderId = folderToOpen,
                onFolderConsumed = { pendingFolderId.value = null },
            )
        }
        composable(Routes.SPACES) {
            fun returnToNotes() {
                nav.popBackStack(Routes.NOTES, inclusive = false, saveState = true)
            }
            androidx.activity.compose.BackHandler { returnToNotes() }
            SpaceListScreen(
                inviteCode = pendingInvite,
                consumeInvite = { invitation.value = null },
                onOpenSession = { id -> nav.navigate(Routes.sessionFeed(id)) { launchSingleTop = true } },
                onBack = ::returnToNotes,
                onLogin = { nav.navigate(Routes.LOGIN) },
                onOpenSpace = { id -> nav.navigate(Routes.spaceDetail(id)) },
            )
        }
        composable(
            Routes.SPACE_DETAIL,
            arguments = listOf(navArgument("spaceId") { type = NavType.StringType }),
        ) { entry ->
            val spaceId = entry.arguments?.getString("spaceId").orEmpty()
            SpaceDetailScreen(
                spaceId = spaceId,
                onBack = { nav.popBackStack() },
                onOpenSession = { id -> nav.navigate(Routes.sessionFeed(id)) { launchSingleTop = true } },
                onOpenFolder = { folderId ->
                    pendingFolderId.value = folderId
                    if (!nav.popBackStack(Routes.NOTES, inclusive = false)) {
                        nav.navigate(Routes.NOTES) { launchSingleTop = true }
                    }
                },
            )
        }
        composable(
            Routes.SESSION_FEED,
            arguments = listOf(
                navArgument("sessionId") { type = NavType.StringType },
                navArgument("compare") {
                    type = NavType.BoolType
                    defaultValue = false
                },
                navArgument("noteId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { entry ->
            val sessionId = entry.arguments?.getString("sessionId").orEmpty()
            val startInCompare = entry.arguments?.getBoolean("compare") == true
            val compareNoteId = entry.arguments?.getString("noteId")
            val previous = remember(entry) { nav.previousBackStackEntry }
            val requestedTab by entry.savedStateHandle.getStateFlow("sessionTab", -1).collectAsStateWithLifecycle()
            SessionFeedScreen(
                requestedTab = requestedTab,
                consumeTab = { entry.savedStateHandle["sessionTab"] = -1 },
                onHome = { nav.popBackStack(Routes.NOTES, false) },
                editor = { id, active, header, showSummary ->
                    val owner = previous?.takeIf {
                        it.destination.route == Routes.EDITOR && it.savedStateHandle.get<String>("editingId") == id
                    } ?: entry
                    EditorRoute(nav, entry, owner, id, header, showSummary, active)
                },
                sessionId = sessionId,
                startInCompare = startInCompare,
                initialCompareNoteId = compareNoteId,
                onOpenNote = { id ->
                    if (previous?.destination?.route == Routes.EDITOR && previous.savedStateHandle.get<String>("editingId") == id) {
                        nav.popBackStack()
                    } else nav.navigate(Routes.editor(id)) { launchSingleTop = true }
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable(
            Routes.EDITOR,
            arguments = listOf("noteId", "folder").map { name ->
                navArgument(name) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            },
        ) { entry ->
            EditorRoute(nav, entry, entry)
        }
        composable(
            Routes.CHAT,
            arguments = listOf(navArgument("noteId") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            }),
        ) { entry ->
            val fromNote = entry.arguments?.getString("noteId") != null
            ChatScreen(
                onBack = { nav.popBackStack() },
                onInsert = if (fromNote) { text ->
                    nav.previousBackStackEntry?.savedStateHandle?.set(Routes.INSERT_KEY, text)
                    nav.popBackStack()
                } else null,
            )
        }
        composable(
            Routes.FORMULA,
            arguments = listOf(navArgument("context") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            }),
        ) { entry ->
            FormulaScreen(
                noteTitle = entry.arguments?.getString("context"),
                onCancel = { nav.popBackStack() },
                onResult = { latex ->
                    nav.previousBackStackEntry?.savedStateHandle?.set(FormulaContract.RESULT_KEY, latex)
                    nav.popBackStack()
                },
            )
        }
        composable(Routes.ACCOUNT) {
            AccountScreen(
                onBack = { nav.popBackStack() },
                onLogin = { nav.navigate(Routes.LOGIN) },
                onSignedOut = { nav.resetTo(Routes.LOGIN) },
            )
        }
    }
}

/** Xóa toàn bộ back stack rồi mở [route]. */
private fun NavHostController.resetTo(route: String) {
    clearBackStack(Routes.SPACES)
    navigate(route) {
        popUpTo(graph.id) { inclusive = false }
        launchSingleTop = true
    }
}

/** ViewModel đăng nhập email gắn với màn chào; null nếu bản này chưa có đăng nhập email. */
@Composable
private fun emailLoginViewModel(owner: NavBackStackEntry): EmailLoginViewModel? {
    val login = appContainer().emailLogin ?: return null
    return viewModel(
        viewModelStoreOwner = owner,
        factory = viewModelFactory { initializer { EmailLoginViewModel(login, createSavedStateHandle()) } },
    )
}

@Composable
fun appContainer() = (LocalContext.current.applicationContext as NoteCraftApp).container

fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}


@Composable
private fun EditorRoute(
    nav: NavHostController,
    entry: NavBackStackEntry,
    owner: NavBackStackEntry,
    linkedId: String? = null,
    header: (@Composable (NoteEditorViewModel) -> Unit)? = null,
    showSummary: ((Boolean) -> Unit)? = null,
    active: Boolean = true,
) {
    val container = appContainer()
    val embedded = owner.destination.route == Routes.SESSION_FEED
    val vm: NoteEditorViewModel = viewModel(
        viewModelStoreOwner = owner,
        key = if (embedded) "session-editor:$linkedId" else null,
        factory = viewModelFactory {
            initializer {
                val state = if (embedded) SavedStateHandle(mapOf("noteId" to requireNotNull(linkedId))) else createSavedStateHandle()
                NoteEditorViewModel(container, state)
            }
        },
    )
    val handle = entry.savedStateHandle
    val latex by handle.getStateFlow<String?>(FormulaContract.RESULT_KEY, null).collectAsStateWithLifecycle()
    val inserted by handle.getStateFlow<String?>(Routes.INSERT_KEY, null).collectAsStateWithLifecycle()
    NoteEditorScreen(
        editorModel = vm,
        workspaceHeader = if (header == null) null else ({ header(vm) }),
        active = active,
        formulaResult = latex,
        onFormulaConsumed = { handle[FormulaContract.RESULT_KEY] = null },
        onInsertFormula = { nav.navigate(Routes.formula(it)) },
        insertedText = inserted,
        onInsertedTextConsumed = { handle[Routes.INSERT_KEY] = null },
        onAskAi = { nav.navigate(Routes.chat(it)) },
        onOpenSession = { sid, compare ->
            if (nav.currentBackStackEntry === entry) {
                val previous = nav.previousBackStackEntry
                val id = vm.currentNoteId
                if (!embedded) owner.savedStateHandle["editingId"] = id
                when (sessionJump(sid, entry.arguments?.getString("sessionId"), previous?.arguments?.getString("sessionId"))) {
                    SessionJump.STAY -> showSummary?.invoke(compare)
                    SessionJump.RETURN -> {
                        requireNotNull(previous).savedStateHandle["sessionTab"] = if (compare) 2 else 0
                        nav.popBackStack()
                    }
                    SessionJump.OPEN -> nav.navigate(Routes.sessionFeed(sid, compare, id))
                }
            }
        },
        onBack = {
            if (nav.currentBackStackEntry === entry) {
                // The standalone and embedded editors are displaying the very same draft.
                if (owner !== entry && nav.previousBackStackEntry === owner) {
                    nav.popBackStack(Routes.EDITOR, inclusive = true)
                } else nav.popBackStack()
            }
        },
    )
}

internal enum class SessionJump { STAY, RETURN, OPEN }

internal fun sessionJump(target: String, active: String?, previous: String?) = when (target) {
    active -> SessionJump.STAY
    previous -> SessionJump.RETURN
    else -> SessionJump.OPEN
}
