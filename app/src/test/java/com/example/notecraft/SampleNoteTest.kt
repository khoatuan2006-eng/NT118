package com.example.notecraft

import com.example.notecraft.ui.onboarding.Purpose
import com.example.notecraft.ui.onboarding.SampleNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SampleNoteTest {
    @Test
    fun noiDungDoiTheoMucDich() {
        val all = Purpose.entries.map { SampleNote.content("An", it) }
        assertEquals(all.size, all.toSet().size)
        all.forEach { assertTrue(it.startsWith("Chào An! ")) }
        assertTrue("$$" in SampleNote.content("An", Purpose.STUDY))
    }

    @Test
    fun tenTrongHoacCoKyTuMarkdown() {
        assertTrue(SampleNote.content("  ", Purpose.WORK).startsWith("Chào bạn! "))
        assertTrue(SampleNote.content("**An**\n# x", Purpose.WORK).startsWith("Chào An x! "))
    }
}
