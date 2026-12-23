package com.example.notecraft.ui.agent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.notecraft.data.remote.AgentStep
import com.example.notecraft.ui.editor.label
import kotlinx.coroutines.delay

/** Tên phần việc của từng agent, nói theo điều người dùng nhận được. */
internal val AGENT_NAMES = mapOf(
    "dieu-phoi" to "Điều phối", "hoc-tap" to "Ôn tập", "kiem-tra" to "Kiểm tra ghi chú", "thu-ky" to "Việc cần làm",
)

private const val READING = "Đọc ghi chú liên quan"

internal enum class RowState { ACTIVE, DONE, PARTIAL, FAILED }

/** Một dòng tiến độ: [detail] nói agent đang làm gì hoặc đã soạn được gì. */
internal data class ProgressRow(val title: String, val detail: String?, val state: RowState)

/**
 * Gộp các bước rời rạc của "Hỏi agent" thành vài dòng dễ theo dõi: tìm ghi chú, từng phần việc đã giao, tổng hợp.
 * Trạng thái lấy từ kết quả thật của từng agent con, không suy ra từ việc gọi công cụ.
 */
internal fun askProgress(steps: List<AgentStep>): List<ProgressRow> {
    val main = steps.filter { it.agent == "dieu-phoi" }
    // Máy chủ bản cũ không gửi targets, target: suy từ agent nào đang có bước, xong khi mọi phần việc đã trả về.
    val delegated = main.filter { it.kind == "tool" && it.tool == "delegate" }
    // Máy chủ chặn phần việc người dùng không nhờ (refused): coi như chưa từng giao, không phải lỗi.
    val (refused, returned) = delegated.partition { it.status == "refused" }
    val planned = main.flatMap { it.targets.orEmpty() }.toMutableList()
        .apply { refused.forEach { remove(it.target) } }
        .ifEmpty { steps.mapNotNull { it.agent }.filter { it != "dieu-phoi" }.distinct() }
    val results = if (returned.none { it.target == null }) returned
        else if (returned.size < planned.size) emptyList()
        else planned.map { returned.first().copy(target = it, ok = true, status = "done") }
    val rows = mutableListOf<ProgressRow>()
    if (planned.isEmpty()) {
        return listOf(ProgressRow(READING, null, RowState.ACTIVE))
    }
    rows += ProgressRow(READING, null, RowState.DONE)
    for (agent in planned.distinct()) {
        val mine = results.filter { it.target == agent }
        val state = when {
            mine.size < planned.count { it == agent } -> RowState.ACTIVE
            mine.any { it.status == "failed" || it.ok == false } -> RowState.FAILED
            mine.any { it.status != "done" } -> RowState.PARTIAL
            else -> RowState.DONE
        }
        rows += ProgressRow(AGENT_NAMES[agent] ?: agent, detailOf(steps.filter { it.agent == agent }, state), state)
    }
    val waiting = rows.any { it.state == RowState.ACTIVE }
    rows += if (waiting) emptyList() else listOf(ProgressRow("Tổng hợp câu trả lời", null, RowState.ACTIVE))
    return rows
}

private fun detailOf(steps: List<AgentStep>, state: RowState): String? {
    fun made(tool: String) = steps.count { it.tool == tool && it.ok == true }
    val drafted = listOf(
        made("propose_note_edit") to "đề xuất sửa",
        made("share_task") to "đề xuất giao việc",
        made("create_reminder") to "lời nhắc",
    ).filter { it.first > 0 }.joinToString(", ") { "${it.first} ${it.second}" }
    return when (state) {
        RowState.FAILED -> "gặp lỗi, chưa làm được"
        RowState.PARTIAL -> "mới làm được một phần" + if (drafted.isEmpty()) "" else ": $drafted"
        RowState.ACTIVE -> if (drafted.isEmpty()) "đang đọc ghi chú" else "đã soạn $drafted"
        RowState.DONE -> drafted.ifEmpty { null }
    }
}

/** Các bước của agent gọi trực tiếp: gộp bước trùng nhau ("… ×3") để danh sách không dài ra vô ích. */
internal fun stepRows(steps: List<AgentStep>): List<ProgressRow> =
    steps.filterNot { it.kind == "model" }
        .groupBy { it.label() to (it.ok != false) }
        .map { (key, same) ->
            ProgressRow(key.first + if (same.size > 1) " ×${same.size}" else "", null, if (key.second) RowState.DONE else RowState.PARTIAL)
        }

/** Danh sách tiến độ; đang chờ AI thì nói rõ còn bao lâu để người dùng không tưởng app bị treo. */
@Composable
internal fun AgentProgress(rows: List<ProgressRow>, waitUntil: Long?) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { row ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                when (row.state) {
                    RowState.ACTIVE -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    RowState.DONE -> Icon(Icons.Filled.Check, "Xong", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    RowState.PARTIAL -> Icon(Icons.Filled.Warning, "Chưa trọn", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    RowState.FAILED -> Icon(Icons.Filled.Warning, "Lỗi", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
                }
                Column {
                    Text(row.title, style = MaterialTheme.typography.bodyMedium)
                    row.detail?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        val left by produceState(secondsLeft(waitUntil), waitUntil) {
            while (secondsLeft(waitUntil) > 0) { value = secondsLeft(waitUntil); delay(500) }
            value = 0
        }
        if (left > 0) Text(
            "AI đang bận, agent sẽ tự làm tiếp sau khoảng $left giây. Bạn không cần gửi lại.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun secondsLeft(until: Long?): Long =
    if (until == null) 0 else ((until - System.currentTimeMillis() + 999) / 1000).coerceAtLeast(0)
