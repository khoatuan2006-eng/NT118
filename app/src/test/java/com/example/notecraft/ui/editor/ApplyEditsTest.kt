package com.example.notecraft.ui.editor

import com.example.notecraft.data.remote.NoteEdit
import com.example.notecraft.data.remote.TaskProposal
import org.junit.Assert.assertEquals
import org.junit.Test

class ApplyEditsTest {
    private fun e(id: String, find: String, replace: String) = NoteEdit(id, "n", find, replace, "r")

    @Test fun appliesUniqueMatches() {
        val (text, skipped) = applyEdits("OSPF dùng Bellman-Ford. RIP 16 hop.", listOf(e("1", "Bellman-Ford", "Dijkstra"), e("2", "16 hop", "15 hop")))
        assertEquals("OSPF dùng Dijkstra. RIP 15 hop.", text)
        assertEquals(0, skipped)
    }

    @Test fun skipsMissingOrRepeatedText() {
        val (text, skipped) = applyEdits("a b a", listOf(e("1", "a", "x"), e("2", "c", "y"), e("3", "b", "z")))
        assertEquals("a z a", text)
        assertEquals(2, skipped)
    }

    @Test fun tasksBecomeChecklist() {
        val md = tasksMarkdown(listOf(
            TaskProposal("1", "n", "lan@x.com", "Lan", "Làm slide", "2026-12-23"),
            TaskProposal("2", "n", "minh@x.com", null, "Viết báo cáo", null),
        ))
        assertEquals("## Việc cần làm\n- [ ] Làm slide (@Lan, hạn 23/12)\n- [ ] Viết báo cáo (@minh@x.com)", md)
    }
}
