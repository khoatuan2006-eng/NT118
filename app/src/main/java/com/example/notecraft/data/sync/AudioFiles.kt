package com.example.notecraft.data.sync

import android.content.Context
import java.io.File
import java.util.UUID

/** Bản ghi âm gắn vào ghi chú: `[🎤 Ghi âm 0:12](audio/<uuid>.m4a)`, đồng bộ qua /api/v1/audio/:name. */
internal val audioPath = Regex("audio/[a-f0-9-]{36}\\.m4a")
internal const val AUDIO_LIMIT = 5 * 1024 * 1024
private val audioLink = Regex("""\[[^\]\r\n]*]\(audio/([0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\.m4a)\)""")

internal fun audioNames(notes: List<String>): Set<String> =
    notes.asSequence().flatMap { audioLink.findAll(it) }.map { it.groupValues[1] }.toSet()

internal fun audioDirectory(context: Context, uid: String) =
    File(context.filesDir, "audio/" + UUID.nameUUIDFromBytes(uid.toByteArray()))

/** Làm tròn xuống như trình phát của WebView, để nhãn khớp với thời lượng nó hiển thị. */
internal fun formatDuration(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

internal fun audioMarkdown(fileName: String, millis: Long) =
    "[🎤 Ghi âm ${formatDuration(millis)}](audio/$fileName)"

/** File MPEG-4: hộp đầu tiên là 'ftyp' (byte 4..7). */
internal fun validateM4a(bytes: ByteArray) {
    require(bytes.size in 12..AUDIO_LIMIT)
    require(String(bytes, 4, 4, Charsets.ISO_8859_1) == "ftyp")
}
