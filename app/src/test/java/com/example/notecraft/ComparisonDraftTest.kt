package com.example.notecraft

import com.example.notecraft.ui.spaces.ComparisonDraft
import com.example.notecraft.ui.spaces.ComparisonSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComparisonDraftTest {
    @Test fun resumeOnlyWithSameInputs() {
        val draft = ComparisonDraft("a")
        val saved = ComparisonSnapshot("a", "note", "master", setOf(2), true, true)
        draft.snapshot = saved
        assertEquals(saved, draft.restore("a", "note", "master"))
        assertNull(draft.restore("b", "note", "master"))
        assertNull(draft.restore("a", "edited", "master"))
        assertNull(draft.restore("a", "note", "republished"))
        assertNull(ComparisonDraft("a").restore("a", "note", "master"))
    }
}
