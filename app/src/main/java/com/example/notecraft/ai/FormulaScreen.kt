package com.example.notecraft.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.notecraft.ui.components.MarkdownText
import com.example.notecraft.ui.theme.Indigo50
import com.example.notecraft.ui.theme.Indigo600
import com.example.notecraft.ui.theme.Indigo900
import com.example.notecraft.ui.theme.PureWhite
import com.example.notecraft.ui.theme.Slate200
import com.example.notecraft.ui.theme.Slate50
import com.example.notecraft.ui.theme.Slate500

/**
 * Điểm nối giữa phần ghi chú (Người 1) và phần AI (Người 2).
 *
 * Màn hình này trả về một chuỗi LaTeX THÔ (không kèm $$) qua [onResult];
 * màn hình soạn thảo tự bọc thành $$...$$ và chèn vào vị trí con trỏ.
 */
object FormulaContract {
    const val RESULT_KEY = "formula_latex"
}

/**
 * TẠM THỜI: nhập LaTeX bằng bàn phím để phần ghi chú chạy được.
 * Người 2 thay nội dung màn hình này bằng bảng viết tay + mô hình LiteRT,
 * chỉ cần giữ nguyên chữ ký hàm và gọi onResult(latex).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormulaScreen(onCancel: () -> Unit, onResult: (String) -> Unit) {
    var latex by rememberSaveable { mutableStateOf("") }
    val samples = listOf("\\frac{a}{b}", "x^{2}", "\\sqrt{x}", "\\sum_{i=1}^{n} i", "\\int_{a}^{b} f(x)\\,dx", "\\lim_{x \\to 0}")

    Scaffold(
        containerColor = Slate50,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Slate50),
                title = { Text("Chèn công thức", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, contentDescription = "Hủy") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .imePadding()
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                color = Indigo50,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Indigo600.copy(alpha = 0.15f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "Bảng viết tay & nhận diện CameraX + LiteRT sẽ tích hợp tại đây. Hiện tại có thể nhập hoặc chọn nhanh mẫu LaTeX.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Indigo900,
                    modifier = Modifier.padding(12.dp),
                )
            }

            OutlinedTextField(
                value = latex,
                onValueChange = { latex = it },
                label = { Text("Biểu thức LaTeX") },
                placeholder = { Text("\\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}", fontFamily = FontFamily.Monospace) },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = PureWhite,
                    unfocusedContainerColor = PureWhite,
                    focusedBorderColor = Indigo600,
                    unfocusedBorderColor = Slate200,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(samples) { s ->
                    AssistChip(
                        onClick = { latex += s },
                        shape = RoundedCornerShape(10.dp),
                        colors = AssistChipDefaults.assistChipColors(containerColor = PureWhite),
                        border = BorderStroke(1.dp, Slate200),
                        label = { Text(s, fontFamily = FontFamily.Monospace) },
                    )
                }
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = PureWhite),
                border = BorderStroke(1.dp, Slate200),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Xem trước công thức", style = MaterialTheme.typography.labelMedium, color = Slate500)
                    Spacer(Modifier.height(8.dp))
                    if (latex.isNotBlank()) {
                        MarkdownText("$$\n${latex.trim()}\n$$", Modifier.fillMaxWidth())
                    } else {
                        Text("Công thức hiển thị ở đây", style = MaterialTheme.typography.bodyMedium, color = Slate500.copy(alpha = 0.7f))
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            Button(
                onClick = { onResult(latex.trim()) },
                enabled = latex.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Indigo600, contentColor = PureWhite),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Text("Chèn vào ghi chú", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
