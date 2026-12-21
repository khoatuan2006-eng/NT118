package com.example.notecraft.ui.editor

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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.notecraft.data.sync.audioDirectory
import com.example.notecraft.data.sync.audioMarkdown
import com.example.notecraft.data.sync.formatDuration
import com.example.notecraft.ui.components.NcIcons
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

/**
 * Ghi âm ngay trên thanh công cụ (không mở AlertDialog che khuất vùng viết chữ).
 * Nếu màn hình xoay hoặc đóng bất ngờ khi đã ghi >= 0,5 giây, tự lưu và chèn thay vì xóa mất file.
 */
@Composable
internal fun VoiceRecorder(enabled: Boolean, owner: String, onInsert: (String) -> Unit) {
    val context = LocalContext.current
    val latestOnInsert by rememberUpdatedState(onInsert)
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

    DisposableEffect(Unit) {
        onDispose {
            val active = recording ?: return@onDispose
            recording = null
            val length = active.stop()
            if (length != null && length >= 500) {
                latestOnInsert(audioMarkdown(active.file.name, length))
            } else {
                active.file.delete()
            }
        }
    }

    LaunchedEffect(recording) {
        val r = recording ?: return@LaunchedEffect
        while (true) {
            elapsed = SystemClock.elapsedRealtime() - r.startedAt
            delay(250)
        }
    }

    fun finish(r: Recording) {
        recording = null
        val length = r.stop()
        if (length == null || length < 500) {
            r.file.delete()
            message("Bản ghi quá ngắn hoặc bị lỗi")
        } else latestOnInsert(audioMarkdown(r.file.name, length))
    }

    LaunchedEffect(limitReached) {
        val r = recording
        if (limitReached && r != null) {
            finish(r)
            message("Đã đạt giới hạn 10 phút, bản ghi đã được chèn")
        }
    }

    val active = recording
    if (active == null) {
        IconButton(
            enabled = enabled,
            onClick = {
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
                else permission.launch(Manifest.permission.RECORD_AUDIO)
            },
        ) {
            Icon(
                rememberVectorPainter(NcIcons.Record),
                contentDescription = "Ghi âm",
                tint = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            )
        }
    } else {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.errorContainer,
        ) {
            Row(
                Modifier.padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    rememberVectorPainter(NcIcons.Record),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    formatDuration(elapsed),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                TextButton(
                    onClick = { finish(active) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text("Lưu", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
                TextButton(
                    onClick = { recording = null; active.cancel() },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                ) {
                    Text("Hủy", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
