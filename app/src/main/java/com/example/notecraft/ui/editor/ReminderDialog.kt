package com.example.notecraft.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import com.example.notecraft.util.NoteText
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.notecraft.reminder.ReminderScheduler
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

private const val CHOOSE = 0
private const val DATE = 1
private const val TIME = 2
private const val SPACED = 3

/** Chọn lịch nhắc: tối mai, ôn tập ngắt quãng 1-3-7 ngày, tự chọn, hoặc thử sau 1 phút. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderDialog(
    reminderAt: Long?,
    onDismiss: () -> Unit,
    onPick: (List<Long>) -> Unit,
    onCancelReminder: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(CHOOSE) }
    val today = java.time.LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val dateState = rememberDatePickerState(initialSelectedDateMillis = today)
    val timeState = rememberTimePickerState(initialHour = 20, initialMinute = 0, is24Hour = true)

    when (step) {
        CHOOSE -> ModalBottomSheet(
            onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
                Text("Nhắc ôn tập", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(reminderAt?.let { "Lần tới · ${NoteText.formatTime(it)}" } ?: "Chọn thời điểm ôn lại ghi chú này",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((minutes, label) in listOf(1 to "1 phút", 15 to "15 phút", 60 to "1 giờ")) {
                        AssistChip(onClick = { onPick(listOf(System.currentTimeMillis() + minutes * 60_000L)) },
                            label = { Text(label) })
                    }
                }
                androidx.compose.material3.Surface(onClick = { step = SPACED }, color = MaterialTheme.colorScheme.primaryContainer,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Ôn tập ngắt quãng", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text("Sau 1, 3 và 7 ngày · Chọn giờ ôn", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                Option("Tối mai lúc 20:00") { onPick(listOf(ReminderScheduler.daysFromNow(1))) }
                Option("Chọn ngày và giờ…") { step = DATE }
                if (reminderAt != null) TextButton(onClick = onCancelReminder) { Text("Tắt lịch nhắc", color = MaterialTheme.colorScheme.error) }
                Text("Lịch lưu trên thiết bị này. Chế độ tiết kiệm pin có thể làm thông báo đến muộn.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        DATE -> DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = { TextButton(onClick = { step = TIME }) { Text("Tiếp") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
        ) {
            DatePicker(state = dateState)
        }

        TIME, SPACED -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(if (step == SPACED) "Giờ ôn cho cả 3 buổi" else "Chọn giờ") },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(onClick = {
                    // DatePicker trả về 0h UTC của ngày được chọn
                    val day = Instant.ofEpochMilli(dateState.selectedDateMillis ?: System.currentTimeMillis())
                        .atZone(ZoneOffset.UTC).toLocalDate()
                    val at = day.atTime(timeState.hour, timeState.minute)
                        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    if (step == SPACED) onPick(ReminderScheduler.spacedRepetition(timeState.hour, timeState.minute))
                    else onPick(listOf(at))
                }) { Text("Đặt nhắc") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
        )
    }
}

@Composable
private fun Option(title: String, subtitle: String? = null, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
