package com.example.notecraft.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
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

/** Chọn lịch nhắc: tối mai, ôn tập ngắt quãng 1-3-7 ngày, tự chọn, hoặc thử sau 1 phút. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderDialog(
    hasReminder: Boolean,
    onDismiss: () -> Unit,
    onPick: (List<Long>) -> Unit,
    onCancelReminder: () -> Unit,
) {
    var step by remember { mutableIntStateOf(CHOOSE) }
    val dateState = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
    val timeState = rememberTimePickerState(initialHour = 20, initialMinute = 0, is24Hour = true)

    when (step) {
        CHOOSE -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Nhắc ôn tập") },
            text = {
                Column {
                    Option("Tối mai lúc 20:00") { onPick(listOf(ReminderScheduler.daysFromNow(1))) }
                    Option("Ôn tập ngắt quãng", "Sau 1, 3 và 7 ngày, lúc 20:00") {
                        onPick(ReminderScheduler.spacedRepetition())
                    }
                    Option("Chọn ngày giờ…") { step = DATE }
                    Option("Thử sau 1 phút", "Dùng khi demo") {
                        onPick(listOf(System.currentTimeMillis() + 60_000))
                    }
                    if (hasReminder) Option("Tắt nhắc") { onCancelReminder() }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } },
        )

        DATE -> DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = { TextButton(onClick = { step = TIME }) { Text("Tiếp") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
        ) {
            DatePicker(state = dateState)
        }

        TIME -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Chọn giờ") },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(onClick = {
                    // DatePicker trả về 0h UTC của ngày được chọn
                    val day = Instant.ofEpochMilli(dateState.selectedDateMillis ?: System.currentTimeMillis())
                        .atZone(ZoneOffset.UTC).toLocalDate()
                    val at = day.atTime(timeState.hour, timeState.minute)
                        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    onPick(listOf(at))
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
