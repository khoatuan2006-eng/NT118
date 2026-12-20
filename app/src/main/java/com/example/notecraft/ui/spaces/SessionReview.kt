package com.example.notecraft.ui.spaces

import com.example.notecraft.ui.components.NcIcons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.notecraft.data.remote.SessionIdea
import com.example.notecraft.data.remote.SpacePostDto
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.components.MarkdownText
import kotlinx.coroutines.launch

internal fun SessionIdea.answer(): String? = when (choice) {
    -2 -> custom?.trim()?.takeIf { it.isNotEmpty() }
    else -> options.getOrNull(choice)?.text
}

/**
 * Bỏ các nguồn đã bị gỡ khỏi buổi (ghi chú bị thu hồi, thành viên rời phòng) để chủ phòng vẫn sửa
 * được bản chung đã công bố. Phương án không còn nguồn bị bỏ: nội dung của người đã thu hồi không
 * được giữ lại dưới tên người khác. Nếu mất đúng phương án đã chọn, ý quay về "Cần chốt" để chủ phòng
 * chọn lại. Ý không còn nguồn nào bị bỏ hẳn.
 * Trả về danh sách đã lọc và số ý bị bỏ.
 */
internal fun List<SessionIdea>.pruneSources(available: Set<String>): Pair<List<SessionIdea>, Int> {
    var dropped = 0
    val kept = mapNotNull { idea ->
        val indexed = idea.options.withIndex()
            .map { (i, o) -> i to o.copy(sourceIds = o.sourceIds.filter { it in available }) }
            .filter { it.second.sourceIds.isNotEmpty() }
        if (indexed.isEmpty()) {
            dropped++
            return@mapNotNull null
        }
        val options = indexed.map { it.second }
        // Một phương án duy nhất nghĩa là đã thống nhất: máy chủ yêu cầu choice = 0.
        if (options.size == 1) return@mapNotNull idea.copy(options = options, choice = 0, custom = null)
        val choice = when {
            idea.choice < 0 -> idea.choice
            else -> indexed.indexOfFirst { it.first == idea.choice }.takeIf { it >= 0 } ?: -3
        }
        idea.copy(options = options, choice = choice)
    }
    return kept to dropped
}

internal fun List<SessionIdea>.markdown() = joinToString("\n\n") {
    "### ${it.topic}\n\n" + (it.answer() ?: "**Chưa xác định**")
}

internal fun SessionIdea.ready() = choice == -1 || !answer().isNullOrBlank()

@Composable
internal fun IdeaCards(
    ideas: List<SessionIdea>,
    posts: List<SpacePostDto>,
    onChange: ((Int, SessionIdea) -> Unit)? = null,
) {
    val byId = remember(posts) { posts.associateBy { it.id } }
    var source by remember { mutableStateOf<SpacePostDto?>(null) }

    val indexed = remember(ideas) { ideas.withIndex().toList() }
    val (disputed, agreed) = remember(indexed) { indexed.partition { it.value.options.size > 1 } }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1. Nổi bật trên cùng: các thông tin có mâu thuẫn / cần xác nhận
        if (disputed.isNotEmpty()) {
            val unresolvedCount = disputed.count { it.value.choice == -3 || it.value.choice == -1 }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconLabel(
                    if (unresolvedCount > 0) NcIcons.Warning else NcIcons.Done,
                    if (unresolvedCount > 0) "Có ${disputed.size} thông tin cần xác nhận"
                    else "Thông tin đã đối chiếu (${disputed.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (unresolvedCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            disputed.forEach { (index, idea) ->
                DisputedIdeaCard(
                    idea = idea,
                    byId = byId,
                    editable = onChange != null,
                    onUpdate = { updated -> onChange?.invoke(index, updated) },
                    onOpenSource = { source = it },
                )
            }
        }

        // 2. Bên dưới: Kiến thức chung đã thống nhất đánh số 01, 02...
        if (agreed.isNotEmpty()) {
            IconLabel(
                NcIcons.Knowledge,
                "Kiến thức chung (${agreed.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = if (disputed.isNotEmpty()) 4.dp else 0.dp),
            )
            agreed.forEachIndexed { displayPos, (index, idea) ->
                AgreedIdeaCard(
                    number = displayPos + 1,
                    idea = idea,
                    byId = byId,
                    editable = onChange != null,
                    onUpdate = { updated -> onChange?.invoke(index, updated) },
                    onOpenSource = { source = it },
                )
            }
        }
    }

    source?.let { post ->
        AlertDialog(
            onDismissRequest = { source = null },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    InitialAvatar(name = post.authorName, seed = post.authorUid, size = 32.dp)
                    Text(post.authorName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (post.title.isNotBlank()) {
                        Text(post.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    RichSessionContent(post.content, appContainer().spaces)
                }
            },
            confirmButton = { TextButton(onClick = { source = null }) { Text("Đóng") } },
        )
    }
}

@Composable
private fun DisputedIdeaCard(
    idea: SessionIdea,
    byId: Map<String, SpacePostDto>,
    editable: Boolean,
    onUpdate: (SessionIdea) -> Unit,
    onOpenSource: (SpacePostDto) -> Unit,
) {
    val needsDecision = idea.choice == -3
    val containerColor = if (needsDecision) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = if (needsDecision) {
        MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.2.dp, borderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    idea.topic,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(
                    text = when {
                        idea.choice == -3 -> "Cần chốt"
                        idea.choice == -1 -> "Chưa xác định"
                        idea.choice == -2 -> "Chủ phòng chốt"
                        else -> "Đã thống nhất"
                    },
                    containerColor = if (needsDecision) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.primaryContainer,
                    contentColor = if (needsDecision) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            if (!editable && idea.choice == -2 && !idea.custom.isNullOrBlank()) {
                MarkdownText(idea.custom, Modifier.fillMaxWidth())
            }

            var expanded by remember(idea.topic) { mutableStateOf(false) }
            if (!editable) {
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    Text(if (expanded) "Thu gọn các phương án" else "Đối chiếu ${idea.options.size} phương án khác nhau")
                }
            }

            idea.options.forEachIndexed { optionIndex, option ->
                if (!editable && !expanded && idea.choice != optionIndex) return@forEachIndexed
                val selected = idea.choice == optionIndex
                val sources = option.sourceIds.distinct().mapNotNull { byId[it] }

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(
                        if (selected) 1.5.dp else 1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    onClick = { if (editable) onUpdate(idea.copy(choice = optionIndex, custom = null)) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (editable) {
                                RadioButton(selected = selected, onClick = null)
                            }
                            Box(Modifier.weight(1f)) {
                                MarkdownText(option.text, Modifier.fillMaxWidth())
                            }
                        }
                        if (sources.isNotEmpty()) {
                            SourceChipsRow(
                                sources = sources,
                                missingCount = (option.sourceIds.distinct().size - sources.size).coerceAtLeast(0),
                                onOpenSource = onOpenSource,
                            )
                        }
                    }
                }
            }

            if (editable) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = idea.choice == -1,
                        onClick = { onUpdate(idea.copy(choice = -1, custom = null)) },
                        label = { Text("Chưa xác định") },
                    )
                    FilterChip(
                        selected = idea.choice == -2,
                        onClick = { onUpdate(idea.copy(choice = -2)) },
                        label = { Text("Nhập thông tin khác") },
                    )
                }
                if (idea.choice == -2) {
                    OutlinedTextField(
                        value = idea.custom.orEmpty(),
                        onValueChange = { onUpdate(idea.copy(custom = it.take(2000))) },
                        label = { Text("Thông tin đã kiểm chứng") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun AgreedIdeaCard(
    number: Int,
    idea: SessionIdea,
    byId: Map<String, SpacePostDto>,
    editable: Boolean,
    onUpdate: (SessionIdea) -> Unit,
    onOpenSource: (SpacePostDto) -> Unit,
) {
    val option = idea.options.firstOrNull() ?: return
    val sources = option.sourceIds.distinct().mapNotNull { byId[it] }
    val missingCount = (option.sourceIds.distinct().size - sources.size).coerceAtLeast(0)

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        "%02d".format(number),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Text(
                    idea.topic,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
            }

            MarkdownText(option.text, Modifier.fillMaxWidth())

            if (sources.isNotEmpty() || missingCount > 0) {
                SourceChipsRow(
                    sources = sources,
                    missingCount = missingCount,
                    onOpenSource = onOpenSource,
                )
            }

            if (editable) {
                var editing by remember(idea.topic) { mutableStateOf(false) }
                TextButton(
                    onClick = { editing = !editing },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    Icon(
                        if (editing) Icons.Rounded.Check else Icons.Rounded.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (editing) "Xong" else "Sửa", style = MaterialTheme.typography.labelLarge)
                }
                if (editing) {
                    OutlinedTextField(
                        value = option.text,
                        onValueChange = { value ->
                            onUpdate(idea.copy(options = listOf(option.copy(text = value.take(2000)))))
                        },
                        isError = option.text.isBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceChipsRow(
    sources: List<SpacePostDto>,
    missingCount: Int,
    onOpenSource: (SpacePostDto) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Nguồn",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        sources.forEach { post ->
            // Bản "Chỉ góp tổng hợp" không mở được bản gốc: chip chỉ ghi tên, kèm icon chế độ.
            val openable = post.visibility != ShareMode.Summary.id
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                onClick = { if (openable) onOpenSource(post) },
                enabled = openable,
            ) {
                Row(
                    Modifier.padding(start = 3.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    InitialAvatar(name = post.authorName, seed = post.authorUid, size = 20.dp)
                    Text(
                        post.authorName,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (openable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!openable) {
                        Icon(
                            ShareMode.Summary.icon,
                            contentDescription = ShareMode.Summary.label,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
        if (missingCount > 0) {
            Text(
                "+$missingCount nguồn đã gỡ",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReviewDialog(
    previous: List<SessionIdea>,
    posts: List<SpacePostDto>,
    onDismiss: () -> Unit,
    save: suspend (List<SessionIdea>) -> Unit,
) {
    val pruned = remember(previous, posts) { previous.pruneSources(posts.map { it.id }.toSet()) }
    var draft by remember(pruned) { mutableStateOf(pruned.first) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { !saving },
        ),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Cập nhật bản chung", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (pruned.second > 0) {
                Text(
                    "${pruned.second} ý chỉ đến từ ghi chú đã gỡ khỏi buổi nên sẽ không còn trong bản chung.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IdeaCards(draft, posts) { index, value ->
                draft = draft.toMutableList().also { it[index] = value }
            }
            Row(
                Modifier.fillMaxWidth().padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(enabled = !saving, onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Hủy") }
                Button(
                    enabled = !saving && draft.isNotEmpty() && draft.all { it.ready() },
                    modifier = Modifier.weight(1f),
                    onClick = {
                        saving = true
                        scope.launch {
                            try { save(draft) }
                            catch (e: Exception) { failure = friendlyError(e) }
                            finally { saving = false }
                        }
                    },
                ) { Text("Công bố") }
            }
        }
    }
}
