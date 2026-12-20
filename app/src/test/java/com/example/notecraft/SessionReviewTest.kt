package com.example.notecraft.ui.spaces

import com.example.notecraft.data.remote.SessionIdea
import com.example.notecraft.data.remote.SessionOption
import org.junit.Assert.*
import org.junit.Test

class SessionReviewTest {
    private val date = SessionIdea("Hạn", listOf(
        SessionOption("Ngày 15", listOf("a", "b")),
        SessionOption("Ngày 16", listOf("c")),
    ), choice = -3)

    @Test fun notebookStatusShowsTheBroadestActiveSharing() {
        fun link(mode: String, closed: Boolean = false) =
            com.example.notecraft.data.remote.NotebookLink("s","Buổi","Phòng",mode,closed)
        assertTrue(notebookLabel(listOf(link("private"))).contains("Riêng tư"))
        assertTrue(notebookLabel(listOf(link("room",true),link("ai"))).contains("Chỉ góp tổng hợp"))
        assertTrue(notebookLabel(listOf(link("ai"),link("room"))).contains("Chia sẻ phòng"))
    }

    @Test fun unresolvedDoesNotPublishAValue() {
        assertFalse(date.ready())
        val later = date.copy(choice = -1)
        assertTrue(later.ready())
        assertNull(later.answer())
        assertFalse(listOf(later).markdown().contains("Ngày"))
    }

    @Test fun hostCanCorrectOrChoose() {
        assertFalse(date.copy(choice = -2, custom = " ").ready())
        assertEquals("Ngày 17", date.copy(choice = -2, custom = "Ngày 17").answer())
        assertEquals("Ngày 16", date.copy(choice = 1).answer())
    }

    @Test fun appendOnlySelectedConfirmedAndNewIdeas() {
        val ideas = listOf(date.copy(choice = 0), date.copy(choice = 1), date.copy(choice = -1))
        assertEquals("### Hạn\n\nNgày 16", additions(ideas, setOf(0,1,2), "Ngày 15"))
        assertEquals("", additions(ideas, emptySet(), ""))
    }

    @Test fun modelLabelsMustMatchTheInput() {
        assertEquals(listOf(Match.MISSING), parseMatches("""["MISSING"]""", 1))
        assertTrue(runCatching { parseMatches("""["MISSING"]""", 2) }.isFailure)
        assertTrue(runCatching { parseMatches("""["untrusted text"]""", 1) }.isFailure)
    }

    @Test fun revokedSourcesArePrunedSoTheHostCanStillEdit() {
        // Nguồn "a" của phương án đã chọn còn, "b" bị gỡ.
        val chosen = date.copy(choice = 0)
        val (kept, dropped) = listOf(chosen).pruneSources(setOf("a", "c"))
        assertEquals(0, dropped)
        assertEquals(listOf("a"), kept[0].options[0].sourceIds)
        assertEquals(0, kept[0].choice)

        // Phương án đã chọn mất hết nguồn, còn một phương án: thành ý thống nhất theo nguồn còn lại.
        val (single, _) = listOf(chosen).pruneSources(setOf("c"))
        assertEquals(1, single[0].options.size)
        assertEquals(0, single[0].choice)
        assertEquals("Ngày 16", single[0].options[0].text)

        // Không còn nguồn nào: bỏ ý và báo lại.
        val (none, gone) = listOf(chosen).pruneSources(emptySet())
        assertTrue(none.isEmpty())
        assertEquals(1, gone)

        // Ba phương án, mất phương án đã chọn: quay về Cần chốt, chưa công bố được.
        val three = SessionIdea("Phòng", listOf(
            SessionOption("A1", listOf("a")), SessionOption("B2", listOf("b")), SessionOption("C3", listOf("c")),
        ), choice = 0)
        val (again, _) = listOf(three).pruneSources(setOf("b", "c"))
        assertEquals(listOf("B2", "C3"), again[0].options.map { it.text })
        assertEquals(-3, again[0].choice)
        assertFalse(again[0].ready())

        // Phương án đã chọn vẫn còn: chỉ số được dời theo.
        val (moved, _) = listOf(three.copy(choice = 2)).pruneSources(setOf("b", "c"))
        assertEquals(1, moved[0].choice)
        assertEquals("C3", moved[0].answer())
    }

}
