package com.example.notecraft.util

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Xử lý chuỗi Markdown thuần Kotlin (không phụ thuộc Android) để viết unit test được. */
object NoteText {

    private val listMarker = Regex("""^\s*([-+*]|\d+\.)\s+(\[[ xX]]\s*)?""", RegexOption.MULTILINE)
    private val symbols = Regex("[#>*_`~]")
    private val badFileChars = Regex("""[\\/:*?"<>|]""")

    fun displayTitle(title: String): String = title.ifBlank { "(Không có tiêu đề)" }

    /** Đoạn xem trước ở danh sách: bỏ ký hiệu Markdown, giữ nguyên LaTeX. */
    fun snippet(markdown: String, max: Int = 160): String =
        markdown.replace("$$", "")
            .replace(listMarker, "")
            .replace(symbols, "")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .take(max)

    /**
     * Nhập file .md: nếu dòng đầu là "# Tiêu đề" thì lấy làm tiêu đề,
     * nếu không thì lấy tên file. Trả về (tiêu đề, nội dung).
     */
    fun parseImported(fileName: String, text: String): Pair<String, String> {
        val clean = text.removePrefix("\uFEFF").replace("\r\n", "\n")
        val lines = clean.lines()
        val firstIndex = lines.indexOfFirst { it.isNotBlank() }
        if (firstIndex >= 0 && lines[firstIndex].startsWith("# ")) {
            val title = lines[firstIndex].removePrefix("# ").trim()
            val content = lines.drop(firstIndex + 1).joinToString("\n").trim('\n')
            return title to content
        }
        return fileName.substringBeforeLast('.').trim() to clean.trim('\n')
    }

    /** Xuất file .md: thêm tiêu đề thành dòng "# ..." ở đầu file. */
    fun toMarkdownFile(title: String, content: String): String =
        if (title.isBlank()) content else "# ${title.trim()}\n\n$content"

    fun fileName(title: String): String =
        title.ifBlank { "ghi-chu" }.replace(badFileChars, "_").trim().take(60) + ".md"

    private val timeFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

    fun formatTime(millis: Long): String =
        timeFormat.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

    private val hourFormat = DateTimeFormatter.ofPattern("HH:mm")
    private val dayFormat = DateTimeFormatter.ofPattern("dd/MM")
    private val fullDayFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    /**
     * Mốc ôn tập dạng dễ đọc cho widget: "Hôm nay · 20:00", "Ngày mai · 08:30",
     * "Thứ 6 · 20:00" (trong tuần tới), "25/12 · 20:00", hoặc "Đến giờ ôn" nếu đã tới giờ.
     */
    fun reviewLabel(at: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        if (at <= now) return "Đến giờ ôn"
        val time = Instant.ofEpochMilli(at).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val days = java.time.temporal.ChronoUnit.DAYS.between(today, time.toLocalDate())
        val day = when {
            days == 0L -> "Hôm nay"
            days == 1L -> "Ngày mai"
            days < 7 -> weekday(time.dayOfWeek)
            time.year == today.year -> dayFormat.format(time)
            else -> fullDayFormat.format(time)
        }
        return "$day · ${hourFormat.format(time)}"
    }

    private fun weekday(day: DayOfWeek) = if (day == DayOfWeek.SUNDAY) "Chủ nhật" else "Thứ ${day.value + 1}"
}
