package com.example.notecraft

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.notecraft.ui.editor.Draft
import com.example.notecraft.ui.editor.EditHistory
import org.junit.Assert.*
import org.junit.Test

class EditHistoryTest {
    private fun draft(text: String) = Draft("Toán", TextFieldValue(text, TextRange(text.length)))

    @Test fun groupsTypingAndRestoresCursor() {
        val history = EditHistory()
        history.record(draft(""), "type", 0)
        history.record(draft("a"), "type", 300)
        history.record(draft("ab"), "type", 1500)
        assertEquals(draft("ab"), history.move(draft("abc"), false))
        assertEquals(draft(""), history.move(draft("ab"), false))
        assertFalse(history.canUndo)
        assertEquals(draft("ab"), history.move(draft(""), true))
        assertEquals(draft("abc"), history.move(draft("ab"), true))
        assertFalse(history.canRedo)
    }

    @Test fun independentCommandsAndReplacementAfterUndo() {
        val history = EditHistory()
        history.record(draft(""), "type", 0)
        history.record(draft("a"))
        assertEquals(draft("a"), history.move(draft("**a**"), false))
        history.record(draft("a"), "title", 550)
        assertFalse(history.canRedo)
        assertEquals(draft("a"), history.move(draft("a").copy(title = "Vật lý"), false))
        assertEquals(draft(""), history.move(draft("a"), false))
    }

    @Test fun limitsHistory() {
        val history = EditHistory()
        repeat(100) { history.record(draft(it.toString())) }
        repeat(80) { assertNotNull(history.move(draft(""), false)) }
        assertNull(history.move(draft(""), false))
    }
}
