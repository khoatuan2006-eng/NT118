package com.example.notecraft

import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.NoteEdit
import com.example.notecraft.data.remote.ReminderProposal
import com.example.notecraft.data.remote.TaskProposal
import com.example.notecraft.ui.agent.*
import com.example.notecraft.ui.editor.AgentApproval
import com.example.notecraft.data.remote.AgentOutput
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class AgentApprovalsTest {
    @Test fun coordinatorKeepsOnlyChosenQuestionsFromCompletedDelegates() {
        val output = Gson().fromJson("""
            {"id":"o","agent":"dieu-phoi","content":{"parts":[
              {"agent":"hoc-tap","status":"failed","output":{"questions":[{"question":"failed"}]}},
              {"agent":"hoc-tap","status":"done","output":{"questions":[
                {"question":"TCP?","answer":"A","noteId":"a","level":"de","approvalId":"q1"},
                {"question":"UDP?","answer":"B","noteId":"a","level":"de","approvalId":"q2"}
              ]}}
            ]}}
        """, AgentOutput::class.java)
        val choices = output.quizChoices()
        assertEquals(2, choices.size)
        val selection = AgentApproval(questions = choices.take(1))
        assertEquals(listOf("q1"), selection.ids())
        val text = selection.updatedText(note, null)
        assertTrue(text.contains("TCP?"))
        assertFalse(text.contains("UDP?"))
        assertEquals("abc", selection.updatedText(note.copy(id = "b"), null))
    }
    private val note = NoteEntity(id = "a", userId = "u", content = "abc")
    private val edit = NoteEdit("1", "a", "abc", "xyz", "test")
    private val task = TaskProposal("2", "b", "lan@example.test", "Lan", "Báo cáo", null)
    private val reminder = ReminderProposal("3", "b", "2030-01-01T01:00:00Z", "Họp")
    private val approval = AgentApproval(listOf(edit), listOf(task), listOf(reminder))

    @Test fun separatesSelectedNotes() {
        assertEquals(listOf("a", "b"), approval.noteIds())
        assertEquals(listOf("1","2","3"), approval.ids())
        assertEquals("xyz", approval.updatedText(note, null))
        assertTrue(approval.updatedText(note.copy(id = "b"), null).contains("Báo cáo"))
        assertEquals("b", approval.alarms(0).single().noteId)
    }

    @Test fun rejectsStaleOrAmbiguousEdits() {
        for (value in listOf("abcd abc", "replaced")) {
            assertThrows(IllegalStateException::class.java) { approval.updatedText(note.copy(content = value), null) }
        }
    }

    @Test fun rejectsReadOnlyAndDeleted() {
        for (n in listOf(note.copy(isDeleted = true), note.copy(isPurged = true), note.copy(access = "view"), note.copy(access = "none"))) {
            assertThrows(IllegalStateException::class.java) { approval.updatedText(n, null) }
        }
    }

    @Test fun rejectsExpiredAndMalformedTimes() {
        assertThrows(IllegalStateException::class.java) { approval.alarms(Long.MAX_VALUE) }
        assertThrows(IllegalStateException::class.java) { approval.copy(reminders = listOf(reminder.copy(at="bad"))).alarms(0) }
    }
}
