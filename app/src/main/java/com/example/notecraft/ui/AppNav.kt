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
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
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
import com.example.notecraft.ui.login.LoginScreen
import com.example.notecraft.ui.notes.NoteListScreen
import com.example.notecraft.ui.spaces.SessionFeedScreen
import com.example.notecraft.ui.spaces.SpaceDetailScreen
import com.example.notecraft.ui.spaces.SpaceListScreen
import kotlinx.coroutines.flow.MutableStateFlow

object Routes {
    const val LOGIN = "login"
    const val NOTES = "notes"
    const val EDITOR = "editor?noteId={noteId}&folder={folder}"
    const val FORMULA = "formula?context={context}"
    const val ACCOUNT = "account"
    const val CHAT = "chat?noteId={noteId}"
    const val SPACES = "spaces"
    const val SPACE_DETAIL = "spaces/{spaceId}"
    const val SESSION_FEED = "sessions/{sessionId}"
    const val INSERT_KEY = "chat_insert_text"

    fun spaceDetail(spaceId: String) = "spaces/$spaceId"
    fun sessionFeed(sessionId: String) = "sessions/$sessionId"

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
fun AppNav(openNoteId: MutableStateFlow<String?>) {
    val container = appContainer()
    val nav = rememberNavController()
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

    NavHost(navController = nav, startDestination = start) {
        composable(Routes.LOGIN) {
            LoginScreen(onDone = { nav.resetTo(Routes.NOTES) })
        }
        composable(Routes.NOTES) {
            NoteListScreen(
                onOpenNote = { nav.navigate(Routes.editor(it)) },
                onNewNote = { folder -> nav.navigate(Routes.editor(null, folder)) },
                onAccount = { nav.navigate(Routes.ACCOUNT) },
                onChat = { nav.navigate(Routes.chat(null)) },
                onSpaces = { nav.navigate(Routes.SPACES) },
            )
        }
        composable(Routes.SPACES) {
            SpaceListScreen(
                onBack = { nav.popBackStack() },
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
                onOpenSession = { id -> nav.navigate(Routes.sessionFeed(id)) },
            )
        }
        composable(
            Routes.SESSION_FEED,
            arguments = listOf(navArgument("sessionId") { type = NavType.StringType }),
        ) { entry ->
            val sessionId = entry.arguments?.getString("sessionId").orEmpty()
            val latex by entry.savedStateHandle
                .getStateFlow<String?>(FormulaContract.RESULT_KEY, null)
                .collectAsStateWithLifecycle()
            SessionFeedScreen(
                sessionId = sessionId,
                formulaResult = latex,
                onFormulaConsumed = { entry.savedStateHandle[FormulaContract.RESULT_KEY] = null },
                onInsertFormula = { title -> nav.navigate(Routes.formula(title)) },
                onOpenNote = { id -> nav.navigate(Routes.editor(id)) },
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
            // Kết quả LaTeX do màn hình công thức (phần của Người 2) trả về
            val latex by entry.savedStateHandle
                .getStateFlow<String?>(FormulaContract.RESULT_KEY, null)
                .collectAsStateWithLifecycle()
            // Văn bản chatbot trả về khi người dùng bấm "Chèn vào ghi chú"
            val inserted by entry.savedStateHandle
                .getStateFlow<String?>(Routes.INSERT_KEY, null)
                .collectAsStateWithLifecycle()
            NoteEditorScreen(
                formulaResult = latex,
                onFormulaConsumed = { entry.savedStateHandle[FormulaContract.RESULT_KEY] = null },
                onInsertFormula = { title -> nav.navigate(Routes.formula(title)) },
                insertedText = inserted,
                onInsertedTextConsumed = { entry.savedStateHandle[Routes.INSERT_KEY] = null },
                onAskAi = { id -> nav.navigate(Routes.chat(id)) },
                onBack = { nav.popBackStack() },
            )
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
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { inclusive = true }
        launchSingleTop = true
    }
}

@Composable
fun appContainer() = (LocalContext.current.applicationContext as NoteCraftApp).container

fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
