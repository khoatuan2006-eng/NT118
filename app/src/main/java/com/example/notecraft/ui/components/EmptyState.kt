package com.example.notecraft.ui.components

import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.notecraft.ui.theme.Spacing

/**
 * Trạng thái trống dùng chung: biểu tượng trong khối màu, tiêu đề, mô tả và (tùy chọn) một hành động.
 * Cuộn được để không bị cắt khi cỡ chữ lớn hoặc màn hình thấp.
 */
@Composable
fun EmptyState(
    icon: Painter,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    tint: Color = MaterialTheme.colorScheme.primary,
    action: (@Composable () -> Unit)? = null,
) {
    Box(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.xxl),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 360.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Surface(color = container, shape = MaterialTheme.shapes.extraLarge) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(18.dp).size(32.dp))
            }
            Spacer(Modifier.height(Spacing.xs))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (action != null) {
                Spacer(Modifier.height(Spacing.sm))
                action()
            }
        }
    }
}

/** Trạng thái đang tải toàn màn hình, có nhãn cho TalkBack. */
@Composable
fun LoadingState(label: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.semantics { contentDescription = label })
    }
}

// ---------- Preview ----------
@ThemePreviews
@Composable
private fun EmptyStatePreview() = PreviewSurface(padding = 0.dp) {
    EmptyState(
        icon = rememberVectorPainter(Icons.Filled.Delete),
        title = "Thùng rác trống",
        body = "Ghi chú bạn xóa sẽ nằm ở đây để có thể khôi phục.",
        action = { Button(onClick = {}) { Text("Tạo ghi chú") } },
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 200)
@Composable
private fun LoadingStatePreview() = PreviewSurface(padding = 0.dp) { LoadingState("Đang tải") }
