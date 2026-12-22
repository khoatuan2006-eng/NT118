package com.example.notecraft.ui.spaces

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.notecraft.data.remote.SessionSummary
import com.example.notecraft.data.remote.SpaceSummary
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.theme.Spacing
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Liên kết ghi chú với buổi, không tự mở quyền chia sẻ. Ưu tiên phòng gắn với thư mục hiện tại. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendToSessionSheet(
    noteTitle: String,
    noteFolderId: String? = null,
    linked: List<com.example.notecraft.data.remote.NotebookLink>,
    sourceNoteId: String?,
    onDismiss: () -> Unit,
    onSent: (sessionId: String, sessionTitle: String) -> Unit,
) {
    val container = appContainer()
    val repo = container.spaces
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences("space_quick_send", Context.MODE_PRIVATE)
    }
    val uid = remember { container.auth.uid }
    val lastSpaceKey = "last_space_$uid"
    val lastSessionKey = "last_session_$uid"

    var spaces by remember { mutableStateOf<List<SpaceSummary>>(emptyList()) }
    var folderMatchedSpaceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedSpaceId by remember { mutableStateOf<String?>(null) }
    var sessions by remember { mutableStateOf<List<SessionSummary>>(emptyList()) }
    var selectedSessionId by remember { mutableStateOf<String?>(null) }
    var loadingSpaces by remember { mutableStateOf(true) }
    var loadingSessions by remember { mutableStateOf(false) }
    var showNewSession by remember { mutableStateOf(false) }
    var newSessionTitle by remember { mutableStateOf("") }
    var creatingSession by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Buổi đã gắn ghi chú khác của bạn: hỏi trước khi thay, thay vì để máy chủ báo lỗi.
    var replace by remember { mutableStateOf<Pair<SessionSummary, com.example.notecraft.data.remote.SessionNotebook>?>(null) }

    suspend fun link(target: SessionSummary, previous: com.example.notecraft.data.remote.SessionNotebook?) {
        repo.setNotebook(target.id, requireNotNull(sourceNoteId), previous)
        prefs.edit()
            .putString(lastSpaceKey, target.spaceId)
            .putString(lastSessionKey, target.id)
            .apply()
        onSent(target.id, target.title)
    }

    LaunchedEffect(noteFolderId) {
        loadingSpaces = true
        error = null
        try {
            val localMatches = if (!noteFolderId.isNullOrBlank() && uid.isNotEmpty()) {
                runCatching {
                    repo.observeFolderLinks(uid).first()
                        .filter { it.folderId == noteFolderId }
                        .map { it.spaceId }
                        .toSet()
                }.getOrDefault(emptySet())
            } else {
                emptySet()
            }
            val rawLoaded = repo.listSpaces().filter { !it.isArchived && !it.isLocked }
            val matchedIds = localMatches + rawLoaded
                .filter { !noteFolderId.isNullOrBlank() && it.linkedFolderId == noteFolderId }
                .map { it.id }
            folderMatchedSpaceIds = matchedIds
            val loaded = rawLoaded.sortedByDescending { it.id in matchedIds }
            spaces = loaded
            val rememberedSpace = prefs.getString(lastSpaceKey, null)
            selectedSpaceId = loaded.firstOrNull { it.id in matchedIds }?.id
                ?: loaded.firstOrNull { it.id == rememberedSpace }?.id
                ?: loaded.firstOrNull()?.id
        } catch (e: Exception) {
            error = friendlyError(e)
        } finally {
            loadingSpaces = false
        }
    }

    LaunchedEffect(selectedSpaceId) {
        val spaceId = selectedSpaceId ?: run {
            sessions = emptyList()
            selectedSessionId = null
            return@LaunchedEffect
        }
        sessions = emptyList()
        selectedSessionId = null
        loadingSessions = true
        error = null
        showNewSession = false
        try {
            val open = repo.getSpace(spaceId).sessions.filter { !it.isClosed }
            sessions = open
            val rememberedSession = prefs.getString(lastSessionKey, null)
            selectedSessionId = open.firstOrNull { it.id == rememberedSession }?.id ?: open.firstOrNull()?.id
            if (open.isEmpty()) showNewSession = true
        } catch (e: Exception) {
            error = friendlyError(e)
            sessions = emptyList()
            selectedSessionId = null
        } finally {
            loadingSessions = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!sending && !creatingSession) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(
                "Liên kết với buổi",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                noteTitle.ifBlank { "Ghi chú không tiêu đề" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Liên kết ở chế độ Riêng tư: chỉ bạn xem được. Mở tab Ghi chú của buổi để đổi mức chia sẻ. Mỗi buổi gắn một ghi chú của bạn.",
                style = MaterialTheme.typography.bodySmall)
            linked.forEach { link ->
                Text(link.spaceName + " · " + link.title + " — " + notebookLabel(listOf(link)),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            when {
                loadingSpaces -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(vertical = Spacing.md),
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Đang tải danh sách phòng…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                spaces.isEmpty() -> {
                    Text(
                        "Bạn chưa tham gia phòng nhóm nào đang mở. Hãy tạo hoặc tham gia phòng ở mục Phòng nhóm trước.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    Text("Chọn phòng", style = MaterialTheme.typography.labelLarge)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        spaces.forEach { space ->
                            val selected = selectedSpaceId == space.id
                            val isFolderMatch = space.id in folderMatchedSpaceIds
                            OutlinedCard(
                                onClick = { if (!sending && !creatingSession) selectedSpaceId = space.id },
                                enabled = !sending && !creatingSession,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    RadioButton(selected = selected, onClick = null)
                                    Text(
                                        space.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 2,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (isFolderMatch) {
                                        StatusPill(
                                            text = "Cùng thư mục",
                                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Chọn buổi đang mở", style = MaterialTheme.typography.labelLarge)
                        if (selectedSpaceId != null && sessions.isNotEmpty()) {
                            TextButton(
                                enabled = !sending && !creatingSession,
                                onClick = { showNewSession = !showNewSession },
                            ) {
                                Text(if (showNewSession) "Ẩn tạo mới" else "+ Tạo buổi mới")
                            }
                        }
                    }

                    if (loadingSessions) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Đang tải các buổi…", style = MaterialTheme.typography.bodySmall)
                        }
                    } else if (sessions.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            sessions.forEach { session ->
                                val selected = selectedSessionId == session.id
                                OutlinedCard(
                                    onClick = { if (!sending && !creatingSession) selectedSessionId = session.id },
                                    enabled = !sending && !creatingSession,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        RadioButton(selected = selected, onClick = null)
                                        Text(
                                            session.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 2,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            "Phòng này chưa có buổi đang mở. Tạo buổi mới ngay bên dưới:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (showNewSession && selectedSpaceId != null) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = newSessionTitle,
                                onValueChange = { newSessionTitle = it; error = null },
                                label = { Text("Tên buổi mới") },
                                singleLine = true,
                                enabled = !creatingSession && !sending,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                enabled = !creatingSession && !sending && newSessionTitle.isNotBlank(),
                                onClick = {
                                    val sid = selectedSpaceId ?: return@TextButton
                                    scope.launch {
                                        creatingSession = true
                                        error = null
                                        try {
                                            val created = repo.createSession(sid, newSessionTitle)
                                            sessions = listOf(created) + sessions
                                            selectedSessionId = created.id
                                            newSessionTitle = ""
                                            showNewSession = false
                                        } catch (e: Exception) {
                                            error = friendlyError(e)
                                        } finally {
                                            creatingSession = false
                                        }
                                    }
                                },
                            ) {
                                Text(if (creatingSession) "Đang tạo…" else "Tạo")
                            }
                        }
                    }
                }
            }

            if (error != null) {
                Text(
                    error!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(4.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(enabled = !sending && !creatingSession, onClick = onDismiss) {
                    Text("Hủy")
                }
                val selectedSession = sessions.firstOrNull { it.id == selectedSessionId }
                Button(
                    enabled = linked.none { it.sessionId == selectedSessionId } && !sending && !creatingSession && !loadingSessions && selectedSession != null && selectedSession.spaceId == selectedSpaceId && sourceNoteId != null && repo.currentUid == uid,
                    onClick = {
                        val target = selectedSession ?: return@Button
                        scope.launch {
                            sending = true
                            error = null
                            try {
                                val existing = repo.getSession(target.id).notebook
                                if (existing != null && existing.noteId != sourceNoteId) replace = target to existing
                                else link(target, existing)
                            } catch (e: Exception) {
                                error = friendlyError(e)
                            } finally {
                                sending = false
                            }
                        }
                    },
                ) {
                    if (sending) {
                        CircularProgressIndicator(
                            Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.size(8.dp))
                        Text("Đang liên kết…")
                    } else {
                        Text(if (linked.any { it.sessionId == selectedSessionId }) "Đã liên kết" else "Liên kết riêng tư")
                    }
                }
            }
        }
    }

    replace?.let { (target, existing) ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (!sending) replace = null },
            title = { Text("Thay ghi chú của buổi?") },
            text = {
                Text(
                    "Bạn đã gắn \"" + existing.title.ifBlank { "Ghi chú không tiêu đề" } + "\" vào " + target.title + ". " +
                        "Ghi chú cũ sẽ được gỡ khỏi buổi (vẫn còn trong sổ của bạn), ghi chú này được gắn ở chế độ Riêng tư."
                )
            },
            dismissButton = { TextButton(enabled = !sending, onClick = { replace = null }) { Text("Giữ ghi chú cũ") } },
            confirmButton = {
                Button(enabled = !sending, onClick = {
                    scope.launch {
                        sending = true
                        error = null
                        try {
                            link(target, existing)
                            replace = null
                        } catch (e: Exception) {
                            error = friendlyError(e)
                            replace = null
                        } finally {
                            sending = false
                        }
                    }
                }) { Text("Thay bằng ghi chú này") }
            },
        )
    }

}
