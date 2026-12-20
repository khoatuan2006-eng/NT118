package com.example.notecraft.ui.editor

import com.example.notecraft.ui.components.NcIcons
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.example.notecraft.R
import com.example.notecraft.data.sync.audioDirectory
import com.example.notecraft.data.sync.audioMarkdown
import com.example.notecraft.data.sync.formatDuration
import kotlinx.coroutines.delay
import java.io.File
import java.util.UUID

private const val MAX_RECORDING_MS = 10 * 60 * 1000

private class Recording(context: Context, owner: String, onLimit: () -> Unit) {
    val file = File(audioDirectory(context, owner), "${UUID.randomUUID()}.m4a")
    val startedAt = SystemClock.elapsedRealtime()
    private val recorder = (if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder())

    init {
        file.parentFile!!.mkdirs()
        try {
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(44100)
                setAudioEncodingBitRate(64_000) // 10 phút ≈ 4,8 MB, dưới giới hạn 5 MB của máy chủ
                setMaxDuration(MAX_RECORDING_MS)
                setOnInfoListener { _, what, _ ->
                    if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) onLimit()
                }
                setOutputFile(file.path)
                prepare()
                start()
            }
        } catch (e: Exception) {
            recorder.release()
            file.delete()
            throw e
        }
    }

    /** Dừng và trả về độ dài thật của file (ms), hoặc null nếu bản ghi hỏng. */
    fun stop(): Long? {
        runCatching { recorder.stop() } // đã tự dừng khi chạm giới hạn thì stop() báo lỗi, file vẫn dùng được
        recorder.release()
        val length = runCatching {
            MediaMetadataRetriever().run {
                try {
                    setDataSource(file.path)
                    extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                } finally { release() }
            }
        }.getOrNull()
        if (length == null || length <= 0 || file.length() == 0L) { file.delete(); return null }
        return length
    }

    fun cancel() {
        runCatching { recorder.stop() }
        recorder.release()
        file.delete()
    }
}

@Composable
internal fun VoiceRecorder(enabled: Boolean, owner: String, onInsert: (String) -> Unit) {
    val context = LocalContext.current
    var recording by remember { mutableStateOf<Recording?>(null) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var limitReached by remember { mutableStateOf(false) }
    fun message(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    fun start() {
        limitReached = false
        recording = runCatching { Recording(context.applicationContext, owner) { limitReached = true } }
            .onFailure { message("Không bắt đầu ghi âm được. Micro có thể đang bận.") }
            .getOrNull()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) start() else message("Cần quyền micro để ghi âm")
    }

    DisposableEffect(Unit) { onDispose { recording?.cancel() } }
    LaunchedEffect(recording) {
        val r = recording ?: return@LaunchedEffect
        while (true) {
            elapsed = SystemClock.elapsedRealtime() - r.startedAt
            delay(250)
        }
    }

    IconButton(enabled = enabled && recording == null, onClick = {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }) {
        Icon(rememberVectorPainter(NcIcons.Record), "Ghi âm", tint = MaterialTheme.colorScheme.error)
    }

    fun finish(r: Recording) {
        recording = null
        val length = r.stop()
        if (length == null || length < 500) {
            r.file.delete()
            message("Bản ghi quá ngắn hoặc bị lỗi")
        } else onInsert(audioMarkdown(r.file.name, length))
    }
    LaunchedEffect(limitReached) {
        val r = recording
        if (limitReached && r != null) {
            finish(r)
            message("Đã đạt giới hạn 10 phút, bản ghi đã được chèn")
        }
    }

    recording?.let { r ->
        AlertDialog(
            onDismissRequest = {},
            icon = { Icon(rememberVectorPainter(NcIcons.Record), null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Đang ghi âm") },
            text = { Text(formatDuration(elapsed), style = MaterialTheme.typography.displaySmall) },
            confirmButton = {
                TextButton(onClick = { finish(r) }) { Text("Dừng và chèn") }
            },
            dismissButton = {
                TextButton(onClick = { recording = null; r.cancel() }) { Text("Hủy") }
            },
        )
    }
}
