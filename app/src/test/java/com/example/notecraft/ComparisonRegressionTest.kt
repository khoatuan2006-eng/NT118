package com.example.notecraft.ui.spaces

import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.purgeSpaceSnapshots
import com.example.notecraft.data.remote.SessionIdea
import com.example.notecraft.data.remote.SessionOption
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ComparisonRegressionTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun pickerOpensEvenWhenTheNoteListHasNotChanged() {
        val notes = listOf(NoteEntity(id = "a"), NoteEntity(id = "b"))
        assertEquals("a", comparisonTarget(notes, "a", false)?.id)
        assertNull(comparisonTarget(notes, "a", true))
        assertEquals("b", comparisonTarget(notes, "b", false)?.id)
    }

    @Test fun neverRenderRowsFromADifferentResultSize() {
        val rows = listOf(Match.SAME, Match.MISSING)
        assertNull(matchingResults(rows, 3))
        assertNull(matchingResults(rows, 1))
        assertSame(rows, matchingResults(rows, 2))
    }

    @Test fun invalidateWhenPublishedVersionOrContentChanges() {
        val idea = SessionIdea("Hạn", listOf(SessionOption("25/12", listOf("a"))), choice = 0)
        val original = masterIdeasFingerprint(listOf(idea), 1)
        assertNotEquals(original, masterIdeasFingerprint(listOf(idea), 2))
        assertNotEquals(original, masterIdeasFingerprint(listOf(idea.copy(topic = "Thi")), 1))
        assertEquals(original, masterIdeasFingerprint(listOf(idea.copy()), 1))
    }

    @Test fun leavePurgesAllRoomSessionsOnlyForTheCurrentAccount() {
        val user = tmp.newFolder("A")
        val other = tmp.newFolder("B")
        for (dir in listOf(user, other)) {
            for (id in listOf("s1", "s2")) dir.resolve("$id.json").writeText("""{"session":{"spaceId":"room"}}""")
            dir.resolve("keep.json").writeText("""{"session":{"spaceId":"another"}}""")
        }
        assertEquals(setOf("keep"), purgeSpaceSnapshots(user, "room", Gson()))
        assertEquals(setOf("keep.json"), user.list()!!.toSet())
        assertEquals(3, other.list()!!.size)
    }
}
