package com.example.notecraft.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionNavigationTest {
    @Test fun switchingBetweenEditorAndSummaryDoesNotPushAnotherSession() {
        repeat(20) {
            assertEquals(SessionJump.STAY, sessionJump("one", "one", null))
        }
    }

    @Test fun linkedNoteReturnsToTheSessionThatOpenedIt() {
        assertEquals(SessionJump.RETURN, sessionJump("one", null, "one"))
    }

    @Test fun unrelatedSessionIsPreserved() {
        assertEquals(SessionJump.OPEN, sessionJump("two", null, "one"))
        assertEquals(SessionJump.OPEN, sessionJump("two", "one", null))
    }
}
