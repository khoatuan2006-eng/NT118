package com.example.notecraft.ai

import com.example.notecraft.data.remote.CheckResponse
import java.util.Locale

/** Kết luận về ý nghĩa của công thức. UNKNOWN: AI không đủ thông tin, hoặc AI và phép thay số mâu thuẫn. */
enum class FormulaMeaning { CORRECT, INCORRECT, UNKNOWN }

/**
 * Kết quả "Kiểm tra bằng AI", tách hai phần như trên máy chủ:
 * - đọc lại chữ viết: [formula] là thứ người dùng thực sự viết, [changes] là các chỗ đã đọc lại;
 * - ý nghĩa: [meaning], [issues], [correctFormula], và [numericDetail] nếu máy chủ đã thay số kiểm tra.
 * Chỉ là gợi ý: app không tự đổi công thức của người dùng.
 */
data class FormulaCheck(
    val formula: String,
    val changes: List<String> = emptyList(),
    val kind: String = "expression",
    val meaning: FormulaMeaning = FormulaMeaning.UNKNOWN,
    val issues: List<Issue> = emptyList(),
    val correctFormula: String? = null,
    val numericHolds: Boolean? = null,
    val numericDetail: String? = null,
    val note: String? = null,
) {
    data class Issue(val part: String, val problem: String, val suggestion: String)

    val kindLabel: String
        get() = when (kind) {
            "identity" -> "Hằng đẳng thức"
            "formula" -> "Công thức"
            "definition" -> "Định nghĩa"
            "equation" -> "Phương trình"
            else -> "Biểu thức"
        }

    companion object {
        /** Đổi phản hồi của máy chủ (mọi trường có thể null, kể cả từ máy chủ bản cũ) thành kết quả hiển thị. */
        fun from(response: CheckResponse, fallback: String): FormulaCheck {
            val meaning = when (response.meaning) {
                "correct" -> FormulaMeaning.CORRECT
                "incorrect" -> FormulaMeaning.INCORRECT
                else -> FormulaMeaning.UNKNOWN
            }
            return FormulaCheck(
                formula = LatexPostProcess.cleanGeminiLatex(response.corrected.orEmpty()).ifEmpty { fallback },
                changes = response.recognitionChanges.orEmpty().mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) },
                kind = response.kind ?: "expression",
                meaning = meaning,
                issues = response.issues.orEmpty().mapNotNull { i ->
                    val problem = i?.problem?.trim().orEmpty()
                    if (problem.isEmpty()) null
                    else Issue(i?.part?.trim().orEmpty(), problem, i?.suggestion?.trim().orEmpty())
                },
                correctFormula = response.correctFormula
                    ?.let(LatexPostProcess::cleanGeminiLatex)
                    ?.takeIf { it.isNotEmpty() && meaning == FormulaMeaning.INCORRECT },
                numericHolds = response.numericCheck?.holds,
                numericDetail = response.numericCheck?.detail?.trim()?.takeIf(String::isNotEmpty),
                note = response.note?.trim()?.takeIf(String::isNotEmpty),
            )
        }

        /**
         * LaTeX có đánh dấu chỗ mô hình không chắc tại đúng vị trí, ví dụ \frac{a}{⟦b|0.42⟧}.
         * Danh sách token rời (như "uncertain" cũ) không cho AI biết ký hiệu nào trong nhiều ký hiệu giống nhau.
         */
        fun marked(tokens: List<String>, confidences: List<Float>, threshold: Float): String =
            buildString {
                tokens.forEachIndexed { i, token ->
                    val p = confidences.getOrNull(i) ?: 1f
                    if (p < threshold) append("⟦").append(token).append('|').append(String.format(Locale.US, "%.2f", p)).append("⟧")
                    else append(token)
                }
            }
    }
}
