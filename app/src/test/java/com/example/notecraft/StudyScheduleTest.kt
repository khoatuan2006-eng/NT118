package com.example.notecraft

import com.example.notecraft.reminder.ReminderScheduler
import com.example.notecraft.util.NoteText
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.*

class StudyScheduleTest {
    @Test fun spacedPlanKeepsLocalHourAcrossClockChanges() {
        val zone = ZoneId.of("Europe/Paris")
        val start = LocalDate.of(2026, 3, 27)
        val times = ReminderScheduler.spacedRepetition(19, 35, start, zone)
        assertEquals(listOf("2026-03-28T19:35", "2026-03-30T19:35", "2026-04-03T19:35"),
            times.map { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime().toString() })
    }

    @Test fun widgetLabelsAreRelativeAndReadable() {
        val zone = ZoneId.of("Asia/Ho_Chi_Minh")
        fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
        val now = at("2026-12-16T09:00") // thứ Tư
        fun label(text: String) = NoteText.reviewLabel(at(text), now, zone)
        assertEquals("Đến giờ nhắc", label("2026-12-16T08:59"))
        assertEquals("Hôm nay · 20:00", label("2026-12-16T20:00"))
        assertEquals("Ngày mai · 08:30", label("2026-12-17T08:30"))
        assertEquals("Thứ 6 · 20:00", label("2026-12-18T20:00"))
        assertEquals("Chủ nhật · 20:00", label("2026-12-20T20:00"))
        assertEquals("25/12 · 20:00", label("2026-12-25T20:00"))
        assertEquals("05/01/2027 · 07:00", label("2027-01-05T07:00"))
    }
}
