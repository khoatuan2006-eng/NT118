package com.example.notecraft

import com.example.notecraft.data.sync.audioMarkdown
import com.example.notecraft.data.sync.audioNames
import com.example.notecraft.data.sync.audioPath
import com.example.notecraft.data.sync.formatDuration
import com.example.notecraft.data.sync.validateM4a
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFilesTest {
    private val name = "123e4567-e89b-12d3-a456-426614174000.m4a"

    @Test fun formatsDurationRoundingDownLikeThePlayer() {
        assertEquals("0:00", formatDuration(-5))
        assertEquals("0:11", formatDuration(11_950))
        assertEquals("12:05", formatDuration(725_000))
    }

    @Test fun buildsLinkTheReaderAccepts() {
        val link = audioMarkdown(name, 65_000)
        assertEquals("[🎤 Ghi âm 1:05](audio/$name)", link)
        assertTrue(audioPath.matches(link.substringAfter('(').removeSuffix(")")))
    }

    @Test fun findsRecordingsInNotes() {
        val notes = listOf("a\n${audioMarkdown(name, 1000)}\nb", "[x](audio/../evil.m4a) ![Ảnh](photos/$name)")
        assertEquals(setOf(name), audioNames(notes))
    }

    @Test fun acceptsOnlyMpeg4() {
        validateM4a(byteArrayOf(0, 0, 0, 24) + "ftypM4A ".toByteArray())
        assertThrows(IllegalArgumentException::class.java) { validateM4a("not audio at all".toByteArray()) }
    }
}
