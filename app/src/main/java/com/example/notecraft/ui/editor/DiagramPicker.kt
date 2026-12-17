package com.example.notecraft.ui.editor

import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

private val templates = mapOf(
    "Lưu đồ" to """
        flowchart TD
            A[Bắt đầu] --> B{Đã hiểu bài?}
            B -->|Có| C[Làm bài tập]
            B -->|Chưa| D[Ôn lại]
            D --> B
    """,
    "Sơ đồ tư duy" to """
        mindmap
          root((Chủ đề))
            Khái niệm
              Định nghĩa
              Ví dụ
            Ứng dụng
            Bài tập
    """,
    "Sơ đồ tuần tự" to """
        sequenceDiagram
            participant A as Sinh viên
            participant B as Giảng viên
            A->>B: Đặt câu hỏi
            B-->>A: Giải thích
    """,
    "Biểu đồ tròn" to """
        pie title Thời gian học
            "Lý thuyết" : 30
            "Thực hành" : 50
            "Ôn tập" : 20
    """,
)

@Composable
internal fun DiagramPicker(onDismiss: () -> Unit, onInsert: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chèn sơ đồ") },
        text = {
            Column {
                Text("Chọn mẫu, sửa nội dung Mermaid trong phần Soạn rồi mở Xem trước để xem kết quả.")
                templates.forEach { (label, code) ->
                    TextButton(onClick = { onInsert(code.trimIndent()) }, modifier = Modifier.fillMaxWidth()) {
                        Text(label, Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
    )
}

// ---------- Preview ----------
@Preview(name = "Chèn sơ đồ", showBackground = true)
@Composable
private fun DiagramPickerPreview() = PreviewSurface { DiagramPicker(onDismiss = {}, onInsert = {}) }
