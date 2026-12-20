package com.example.notecraft.ui.editor

import com.example.notecraft.ui.components.NcIcons
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.TextFieldValue
import com.example.notecraft.R
import androidx.compose.material3.MaterialTheme
import com.example.notecraft.util.insert

internal fun TextFieldValue.insertSpeech(result: String): TextFieldValue {
    val phrase = result.trim()
    if (phrase.isEmpty()) return this
    val before = text.getOrNull(selection.min - 1)
    val after = text.getOrNull(selection.max)
    val left = if (before != null && (before.isLetterOrDigit() || before in ".,;:!?)]") &&
        phrase.first().isLetterOrDigit()) " " else ""
    val right = if (after?.isLetterOrDigit() == true &&
        (phrase.last().isLetterOrDigit() || phrase.last() in ".,;:!?)]")) " " else ""
    return insert(left + phrase + right)
}

@Composable
internal fun VoiceInput(enabled: Boolean, onInsert: (String) -> Unit) {
    val context = LocalContext.current
    var transcript by rememberSaveable { mutableStateOf<String?>(null) }
    fun message(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val words = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull { it.isNotBlank() }
            if (words == null) message("Chưa nghe rõ. Hãy thử đọc lại.") else transcript = words.trim()
        } else if (result.resultCode != Activity.RESULT_CANCELED) {
            message("Không nhận được giọng nói. Kiểm tra mạng và dịch vụ giọng nói trên máy.")
        }
    }

    IconButton(enabled = enabled, onClick = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Đọc nội dung ghi chú bằng tiếng Việt")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        try {
            launcher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            message("Máy chưa có dịch vụ nhận dạng giọng nói.")
        } catch (_: SecurityException) {
            message("Hãy kiểm tra quyền micro của dịch vụ nhận dạng giọng nói.")
        }
    }) {
        Icon(rememberVectorPainter(NcIcons.Mic), "Nhập bằng giọng nói", tint = MaterialTheme.colorScheme.primary)
    }

    transcript?.let { phrase ->
        AlertDialog(
            onDismissRequest = { transcript = null },
            title = { Text("Nhập bằng giọng nói") },
            text = {
                OutlinedTextField(value = phrase, onValueChange = { transcript = it },
                    label = { Text("Nội dung nhận được") }, minLines = 3, maxLines = 7)
            },
            confirmButton = {
                TextButton(enabled = enabled && phrase.isNotBlank(), onClick = {
                    onInsert(phrase)
                    transcript = null
                }) { Text("Chèn vào ghi chú") }
            },
            dismissButton = { TextButton(onClick = { transcript = null }) { Text("Hủy") } },
        )
    }
}
