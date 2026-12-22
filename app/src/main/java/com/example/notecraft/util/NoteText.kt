package com.example.notecraft.util

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Xử lý chuỗi Markdown thuần Kotlin (không phụ thuộc Android) để viết unit test được. */
object NoteText {

    private val listMarker = Regex("""^\s*([-+*]|\d+\.)\s+(\[[ xX]]\s*)?""", RegexOption.MULTILINE)
    private val checkedTask = Regex("""^\s*[-+*]\s+\[[xX]]\s+""", RegexOption.MULTILINE)
    private val uncheckedTask = Regex("""^\s*[-+*]\s+\[ ]\s+""", RegexOption.MULTILINE)
    private val plainBullet = Regex("""^\s*([-+*]|\d+\.)\s+""", RegexOption.MULTILINE)
    private val symbols = Regex("[#>*_`~]")
    // Khối $$...$$ hoặc $...$ trên một dòng: giữ nguyên bên trong (_ và * là cú pháp LaTeX, không phải Markdown).
    private val math = Regex("""\$\$[\s\S]*?\$\$|\$[^$\n]+\$""")
    // Rút gọn link nội bộ [nhãn](audio/...) và ![nhãn](photos/...) trên thẻ danh sách.
    private val mediaLink = Regex("""!?\[([^\]]*)]\((?:audio|photos)/[^)]+\)""")
    private val badFileChars = Regex("""[\\/:*?"<>|]""")

    fun displayTitle(title: String): String = title.ifBlank { "(Không có tiêu đề)" }

    /** Đoạn xem trước ở danh sách: bỏ ký hiệu Markdown, rút gọn link ảnh/ghi âm, giữ nguyên LaTeX. */
    fun snippet(markdown: String, max: Int = 160): String =
        stripOutsideMath(
            markdown
                .replace(mediaLink) { it.groupValues[1] }
                .replace(listMarker, ""),
        )
            .replace("$$", "")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .take(max)

    /**
     * Xem trước thân thiện cho thẻ ghi chú trên giao diện:
     * - Thay công thức LaTeX phức tạp (\int, \frac, nhiều dòng...) bằng "∑ Công thức"
     * - Giữ ô ☐ / ☑ cho việc cần làm và ngăn cách từng dòng để không dính chữ.
     */
    fun cardPreview(markdown: String, max: Int = 160): String =
        markdown
            .replace(mediaLink) { it.groupValues[1] }
            .replace(math) { m ->
                val raw = m.value.trim('$').trim()
                if (raw.contains('\\') || raw.contains('\n') || raw.length > 24) "∑ Công thức" else raw
            }
            .replace(checkedTask, "☑ ")
            .replace(uncheckedTask, "☐ ")
            .replace(plainBullet, "• ")
            .replace(symbols, "")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .take(max)

    /** Bỏ ký hiệu Markdown ở phần chữ thường, còn công thức giữ nguyên. */
    private fun stripOutsideMath(text: String): String {
        val out = StringBuilder()
        var last = 0
        for (m in math.findAll(text)) {
            out.append(text.substring(last, m.range.first).replace(symbols, ""))
            out.append(m.value)
            last = m.range.last + 1
        }
        return out.append(text.substring(last).replace(symbols, "")).toString()
    }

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
     * "Thứ 6 · 20:00" (trong tuần tới), "25/12 · 20:00", hoặc "Đến giờ nhắc" nếu đã tới giờ.
     */
    fun reviewLabel(at: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        if (at <= now) return "Đến giờ nhắc"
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
