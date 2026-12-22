package com.example.notecraft.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import com.example.notecraft.ui.theme.Spacing

/**
 * Ô nhập mã: MỘT ô nhập thật vẽ thành [length] ô vuông, nên dán cả mã được và TalkBack chỉ đọc một ô.
 * [onChange] nhận nguyên văn nội dung mới; nơi gọi lọc chữ số và cắt độ dài.
 */
@Composable
fun OtpField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    length: Int = 6,
    enabled: Boolean = true,
    errorText: String? = null,
    onDone: () -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        // Con trỏ luôn ở cuối: chạm vào ô nào cũng gõ tiếp, xóa lùi từ số cuối.
        value = TextFieldValue(value, TextRange(value.length)),
        onValueChange = { onChange(it.text) },
        enabled = enabled,
        singleLine = true,
        interactionSource = interaction,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        // Chữ thật để trong suốt; các ô bên dưới vẽ lại từng số.
        textStyle = TextStyle(color = Color.Transparent),
        cursorBrush = SolidColor(Color.Transparent),
        modifier = modifier.semantics {
            contentDescription = "Mã xác minh, $length chữ số"
            if (errorText != null) error(errorText)
        },
        decorationBox = { innerTextField ->
            Box {
                Row(
                    Modifier.fillMaxWidth().clearAndSetSemantics { },
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
                ) {
                    repeat(length) { index ->
                        val active = enabled && focused && index == value.length.coerceAtMost(length - 1)
                        val border = when {
                            errorText != null -> colors.error
                            active -> colors.primary
                            enabled -> colors.outline
                            else -> colors.outlineVariant
                        }
                        Box(
                            Modifier
                                .weight(1f, fill = false)
                                .widthIn(max = 56.dp)
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .background(
                                    if (enabled) colors.surfaceContainerLowest else colors.surfaceContainer,
                                    MaterialTheme.shapes.small,
                                )
                                .border(if (active || errorText != null) 2.dp else 1.dp, border, MaterialTheme.shapes.small),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                value.getOrNull(index)?.toString().orEmpty(),
                                style = MaterialTheme.typography.headlineSmall,
                                color = if (enabled) colors.onSurface else colors.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                Box(Modifier.matchParentSize()) { innerTextField() }
            }
        },
    )
}

// ---------- Preview ----------
@ThemePreviews
@Composable
private fun OtpFieldPreview() = PreviewSurface { OtpField(value = "1234", onChange = {}) }
