package com.example.notecraft

import com.example.notecraft.data.AgentEvent
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.AgentOutput
import com.example.notecraft.data.remote.AgentStep
import com.example.notecraft.data.remote.AgentWait
import com.example.notecraft.data.remote.CheckIssue
import com.example.notecraft.data.remote.NoteEdit
import com.example.notecraft.ui.agent.*
import com.example.notecraft.ui.editor.AgentUi
import com.example.notecraft.ui.editor.running
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

/** "Hỏi agent": tiến độ nói đúng việc đã xảy ra, kết quả đầy đủ, một mục cũ không chặn cả lần duyệt. */
class AgentAskTest {
    private var seq = 0
    private fun model(agent: String, vararg targets: String) =
        AgentStep(++seq, "model", if (targets.isEmpty()) emptyList() else listOf("delegate"), null, null, agent, targets.toList().ifEmpty { null })
    private fun tool(agent: String, name: String, ok: Boolean = true) = AgentStep(++seq, "tool", null, name, ok, agent)
    private fun returned(target: String, status: String) =
        AgentStep(++seq, "tool", null, "delegate", status != "failed", "dieu-phoi", null, target, status)
    private fun states(steps: List<AgentStep>) = askProgress(steps).map { it.title to it.state }

    @Test fun progressFollowsEachDelegate() {
        assertEquals(listOf("Đọc ghi chú liên quan" to RowState.ACTIVE), states(listOf(tool("dieu-phoi", "search_notes"))))
        val steps = mutableListOf(
            tool("dieu-phoi", "search_notes"), model("dieu-phoi", "kiem-tra", "thu-ky"),
            tool("kiem-tra", "read_notes"), tool("thu-ky", "share_task"), tool("thu-ky", "share_task"),
            tool("thu-ky", "share_task", ok = false), tool("thu-ky", "create_reminder"),
        )
        assertEquals(listOf(null, "đang đọc ghi chú", "đã soạn 2 đề xuất giao việc, 1 lời nhắc"), askProgress(steps).map { it.detail })
        steps += returned("thu-ky", "done")
        assertEquals(
            listOf("Đọc ghi chú liên quan" to RowState.DONE, "Kiểm tra ghi chú" to RowState.ACTIVE, "Việc cần làm" to RowState.DONE),
            states(steps),
        )
        steps += returned("kiem-tra", "failed")
        assertEquals("Kiểm tra ghi chú" to RowState.FAILED, states(steps)[1])
        assertEquals("Tổng hợp câu trả lời" to RowState.ACTIVE, states(steps).last())
    }

    @Test fun partialDelegateIsNotShownAsDone() {
        val steps = listOf(model("dieu-phoi", "hoc-tap"), returned("hoc-tap", "incomplete"))
        assertEquals(RowState.PARTIAL, askProgress(steps)[1].state)
    }

    /** Phần việc máy chủ chặn vì người dùng không nhờ thì không hiện thành dòng lỗi. */
    @Test fun refusedDelegateIsNotShown() {
        val refused = listOf(model("dieu-phoi", "hoc-tap"), returned("hoc-tap", "refused"))
        assertEquals(listOf("Đọc ghi chú liên quan" to RowState.ACTIVE), states(refused))
        val again = refused + model("dieu-phoi", "hoc-tap") + returned("hoc-tap", "done")
        assertEquals("Ôn tập" to RowState.DONE, states(again)[1])
    }

    /** Máy chủ chưa cập nhật không gửi targets, target: app vẫn hiện được tiến độ. */
    @Test fun progressWorksWithOlderServer() {
        val delegated = AgentStep(1, "tool", null, "delegate", true, "dieu-phoi")
        val steps = listOf(tool("kiem-tra", "read_notes"), tool("thu-ky", "read_notes"), delegated)
        assertEquals(listOf(RowState.DONE, RowState.ACTIVE, RowState.ACTIVE), askProgress(steps).map { it.state })
        assertEquals(listOf(RowState.DONE, RowState.DONE, RowState.DONE, RowState.ACTIVE), askProgress(steps + delegated).map { it.state })
    }

    @Test fun directRunMergesRepeatedSteps() {
        val rows = stepRows(listOf(model("thu-ky"), tool("thu-ky", "share_task"), tool("thu-ky", "share_task"), tool("thu-ky", "share_task", ok = false)))
        assertEquals(listOf("Đã soạn một đề xuất giao việc ×2" to RowState.DONE, "Bỏ một đề xuất giao việc không hợp lệ" to RowState.PARTIAL), rows.map { it.title to it.state })
    }

    /** Gõ @ là lọc mẫu ngay, không cần gõ dấu; chọn xong chỉ bỏ phần đang gõ để tìm mẫu. */
    @Test fun typingAtFiltersSkills() {
        val minutes = SkillOption("1", "Chốt biên bản họp")
        val outline = SkillOption("2", "Soạn đề cương ôn thi")
        val skills = listOf(minutes, outline)
        assertEquals(skills, skills.matching("Tuần này làm gì?"))
        assertEquals(skills, skills.matching("@"))
        assertEquals(listOf(minutes), skills.matching("@bien ban"))
        assertEquals(listOf(outline), skills.matching("Giải tích @ĐỀ CƯƠNG"))
        assertEquals(skills, skills.matching("giao cho @Lan"))
        assertNull(skillTyped("gửi tới an@example.com"))
        assertEquals("Giải tích", outline.strippedFrom("Giải tích @đề"))
        assertEquals("", minutes.strippedFrom("@"))
        assertEquals("giao cho @Lan", minutes.strippedFrom("giao cho @Lan"))
        assertEquals("chương 3", outline.strippedFrom("chương 3"))
    }

    @Test fun waitingKeepsStepsAndTheLatestDeadline() {
        val step = tool("dieu-phoi", "search_notes")
        val first = AgentUi.Idle.running(AgentEvent.Step(step)).running(AgentEvent.Waiting(AgentWait("thu-ky", 30, "quota")), now = 1_000)
        assertEquals(listOf(step), first.steps)
        assertEquals(31_000L, first.waitUntil)
        assertEquals(31_000L, first.running(AgentEvent.Waiting(AgentWait("kiem-tra", 2, "busy")), now = 2_000).waitUntil)
    }

    private val output = Gson().fromJson("""
        {"id":"o","runId":"r","agent":"dieu-phoi","status":"suggested","content":{"answer":"x",
         "edits":[{"id":"1","noteId":"a","find":"abc","replace":"xyz","reason":"r"},{"id":"2","noteId":"a","find":"cũ","replace":"mới","reason":"r"}],
         "tasks":[{"id":"3","noteId":"b","email":"lan@example.test","name":"Lan","task":"Làm slide","due":null}],
         "reminders":[{"id":"4","noteId":"a","at":"2030-01-01T01:00:00Z","text":"Nộp"},{"id":"5","noteId":"a","at":"2020-01-01T01:00:00Z","text":"Qua rồi"}],
         "parts":[
          {"agent":"kiem-tra","objective":"","status":"incomplete","output":{"issues":[{"kind":"sai","detail":"d"}]}},
          {"agent":"thu-ky","objective":"","status":"done","output":{"decisions":["Chọn OSPF"],"actions":[{"task":"làm slide"},{"task":"Đặt phòng"}]}},
          {"agent":"hoc-tap","objective":"","status":"done","output":{"gaps":[{"topic":"LSA","reason":"r"}],"questions":[{"question":"q","answer":"a","level":"de","noteId":"a","approvalId":"q1"},{"question":"q2","answer":"a","level":"de"}]}}]}}
    """, AgentOutput::class.java)
    private val note = NoteEntity(id = "a", userId = "u", content = "abc")

    @Test fun everyFindingOfTheDelegatesIsShown() {
        val found = output.findings()
        assertEquals(listOf("d"), found.issues.map { it.detail })
        assertEquals(listOf("LSA"), found.gaps.map { it.topic })
        assertEquals(listOf("Chọn OSPF"), found.decisions)
        assertEquals(listOf("Đặt phòng"), found.otherActions.map { it.task }) // "làm slide" đã có trong đề xuất giao việc
    }

    /** Lỗi đã có thẻ đề xuất sửa thì không liệt kê thêm; thiếu đề xuất hoặc chỉ là lệch nhau thì vẫn phải hiện. */
    @Test fun errorsWithAFixAreNotListedTwice() {
        val wrong = CheckIssue("sai", "OSPF", listOf("a"))
        val clash = CheckIssue("mau_thuan", "Hạn nộp", listOf("a", "b"), known = false)
        val fix = NoteEdit("1", "a", "x", "y", "r")
        assertEquals(listOf(clash), listOf(wrong, clash).withoutEdits(listOf(fix)))
        assertEquals(emptyList<CheckIssue>(), listOf(clash.copy(known = true)).withoutEdits(listOf(fix)))
        assertEquals(listOf(wrong), listOf(wrong).withoutEdits(emptyList()))
        assertEquals(listOf(wrong), listOf(wrong).withoutEdits(listOf(fix.copy(noteId = "khác"))))
        // Hai lỗi trong cùng ghi chú mà chỉ có một đề xuất: không biết đề xuất nào của lỗi nào, hiện cả hai.
        val both = listOf(wrong, wrong.copy(detail = "TCP"))
        assertEquals(both, both.withoutEdits(listOf(fix)))
        assertEquals(emptyList<CheckIssue>(), both.withoutEdits(listOf(fix, fix.copy(id = "2"))))
    }

    @Test fun blocksOnlyWhatCannotBeApplied() {
        val now = 1_800_000_000_000
        val blocked = output.blocked(mapOf("a" to note, "b" to note.copy(id = "b")), now)
        assertEquals(setOf("2", "5", "local:1"), blocked.keys)
        assertEquals(setOf("a", "b"), output.targetNoteIds().toSet())
        for (gone in listOf(null, note.copy(isDeleted = true), note.copy(access = NoteEntity.ACCESS_VIEW))) {
            assertEquals(setOf("1", "2", "4", "5", "q1", "local:1"), output.blocked(mapOf("a" to gone, "b" to note), now).keys)
        }
    }
}
