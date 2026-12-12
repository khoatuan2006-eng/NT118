package com.example.notecraft.util

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/* Các thao tác của thanh công cụ Markdown trên ô soạn thảo. */

/** Bọc phần đang chọn, ví dụ **đậm**. Không chọn gì thì chèn [placeholder] và bôi đen nó. */
fun TextFieldValue.wrap(before: String, after: String = before, placeholder: String = ""): TextFieldValue {
    val start = selection.min
    val end = selection.max
    val inner = text.substring(start, end).ifEmpty { placeholder }
    val newText = text.substring(0, start) + before + inner + after + text.substring(end)
    val innerStart = start + before.length
    return TextFieldValue(newText, TextRange(innerStart, innerStart + inner.length))
}

/** Thêm tiền tố vào đầu dòng chứa con trỏ, ví dụ "# ", "- ", "> ". */
fun TextFieldValue.prefixLine(prefix: String): TextFieldValue {
    val pos = selection.min
    val lineStart = if (pos == 0) 0 else text.lastIndexOf('\n', pos - 1) + 1
    val newText = text.substring(0, lineStart) + prefix + text.substring(lineStart)
    return TextFieldValue(
        newText,
        TextRange(selection.start + prefix.length, selection.end + prefix.length),
    )
}

/** Thay phần đang chọn bằng [value], đặt con trỏ ngay sau. */
fun TextFieldValue.insert(value: String): TextFieldValue {
    val start = selection.min
    val newText = text.substring(0, start) + value + text.substring(selection.max)
    return TextFieldValue(newText, TextRange(start + value.length))
}
