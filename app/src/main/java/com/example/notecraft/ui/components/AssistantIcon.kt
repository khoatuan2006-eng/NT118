package com.example.notecraft.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.notecraft.ui.preview.PreviewSurface

/**
 * Nút mở trợ lý trên thanh tiêu đề: cùng cỡ và kiểu với các nút khác (nút tròn tông nhạt),
 * không gradient, không chữ chạy, để trợ lý là một công cụ chứ không phải điểm nhấn.
 * Nhấn giữ để xem tên chức năng.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AssistantButton(
    onClick: () -> Unit,
    icon: ImageVector = NcIcons.Assistant,
    description: String = "Hỏi trợ lý về ghi chú",
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(description) } },
        state = rememberTooltipState(),
    ) {
        FilledTonalIconButton(
            onClick = onClick,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        ) {
            Icon(icon, contentDescription = description)
        }
    }
}

/** Biểu tượng trợ lý cỡ lớn (đầu màn hình hỏi đáp). */
@Composable
fun AssistantIcon(modifier: Modifier, description: String? = null) {
    Box(
        modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            NcIcons.Assistant,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.fillMaxSize().padding(10.dp),
        )
    }
}



// ---------- Preview ----------
@Preview(name = "Nút trợ lý", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun AssistantButtonPreview() = PreviewSurface { AssistantButton(onClick = {}) }
