package com.example.notecraft

import com.example.notecraft.ai.FormulaCheck
import com.example.notecraft.ai.FormulaMeaning
import com.example.notecraft.data.remote.FormulaIssue
import com.example.notecraft.data.remote.CheckRequest
import com.example.notecraft.data.remote.CheckResponse
import com.example.notecraft.data.remote.NumericCheck
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class FormulaCheckTest {

    @Test
    fun danhDauDungViTriKyHieuKhongChac() {
        val marked = FormulaCheck.marked(
            tokens = listOf("\\frac", "{", "b", "}", "{", "b", "}"),
            confidences = listOf(0.99f, 0.99f, 0.95f, 0.99f, 0.99f, 0.42f, 0.99f),
            threshold = 0.6f,
        )
        // Hai chữ b giống nhau: chỉ chữ ở mẫu số bị đánh dấu.
        assertEquals("\\frac{b}{⟦b|0.42⟧}", marked)
    }

    @Test
    fun docPhanHoiDayDu() {
        val check = FormulaCheck.from(
            CheckResponse(
                corrected = "$$(a+b)^2=a^2+b^2$$",
                recognitionChanges = listOf("b → 6", "", null),
                kind = "identity",
                meaning = "incorrect",
                issues = listOf(FormulaIssue("a^2+b^2", "Thiếu 2ab", "a^2+2ab+b^2"), FormulaIssue("x", "", ""), null),
                correctFormula = "(a+b)^2=a^2+2ab+b^2",
                numericCheck = NumericCheck(false, "Với a = 1: các vế ra 4 và 2, không bằng nhau."),
                note = "  Thiếu hạng tử 2ab.  ",
            ),
            fallback = "x",
        )
        assertEquals("(a+b)^2=a^2+b^2", check.formula)
        assertEquals(listOf("b → 6"), check.changes)
        assertEquals(FormulaMeaning.INCORRECT, check.meaning)
        assertEquals("Hằng đẳng thức", check.kindLabel)
        assertEquals(listOf(FormulaCheck.Issue("a^2+b^2", "Thiếu 2ab", "a^2+2ab+b^2")), check.issues)
        assertEquals("(a+b)^2=a^2+2ab+b^2", check.correctFormula)
        assertEquals(false, check.numericHolds)
        assertEquals("Thiếu hạng tử 2ab.", check.note)
    }

    @Test
    fun dinhNghiaCoNhanRieng() {
        val check = FormulaCheck.from(CheckResponse(corrected = "X=[x_{1}]^{T}", kind = "definition", meaning = "correct", note = ""), "X")
        assertEquals("Định nghĩa", check.kindLabel)
        assertNull("note rỗng coi như không có", check.note)
    }

    @Test
    fun mayChuBanCuChiTraCorrected() {
        val check = FormulaCheck.from(CheckResponse(corrected = "x^2"), fallback = "x^3")
        assertEquals("x^2", check.formula)
        assertEquals(FormulaMeaning.UNKNOWN, check.meaning)
        assertEquals("Biểu thức", check.kindLabel)
        assertNull(check.correctFormula)
        assertNull(check.numericDetail)
    }

    @Test
    fun congThucDungKhongKemBanSua() {
        val check = FormulaCheck.from(CheckResponse(corrected = "x", meaning = "correct", correctFormula = "y"), "x")
        assertNull("chỉ đề xuất công thức đúng khi kết luận là sai", check.correctFormula)
    }

    @Test
    fun khongGuiTruongNullLenMayChu() {
        val json = Gson().toJson(CheckRequest(latex = "x^2", uncertain = listOf("2")))
        assertEquals("""{"latex":"x^2","uncertain":["2"]}""", json)
        assertFalse(json.contains("image"))
    }
}
