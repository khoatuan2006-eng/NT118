package com.example.notecraft.ai

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/** Các nét đã vẽ, mỗi nét là danh sách điểm (giống ink của MathWriting). */
class InkState {
    val strokes: SnapshotStateList<List<Offset>> = mutableStateListOf()
    val isEmpty get() = strokes.isEmpty()
    fun undo() { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }
    fun clear() = strokes.clear()
    /** Đổi sang PointF cho FormulaPreprocessor.renderInk(). */
    fun toPoints(): List<List<PointF>> = strokes.map { s -> s.map { PointF(it.x, it.y) } }
}

/**
 * Bảng viết tay. Lưu tọa độ nét chứ không chụp màn hình: khi nhận dạng, nét được vẽ lại với
 * độ dày giống lúc train nên độ dày nét trên màn hình không ảnh hưởng kết quả.
 */
@OptIn(ExperimentalComposeUiApi::class)   // PointerInputChange.historical
@Composable
fun HandwritingPad(ink: InkState, onStrokeEnd: () -> Unit, modifier: Modifier = Modifier) {
    val current = remember { mutableStateListOf<Offset>() }
    val shape = MaterialTheme.shapes.medium
    val colors = MaterialTheme.colorScheme
    val inkColor = colors.onSurface
    val guideColor = colors.outlineVariant

    Box(
        modifier
            .clipToBounds()
            .background(colors.surfaceContainerLowest, shape)
            .border(1.dp, colors.outline, shape)
            .pointerInput(ink) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    current.clear(); current.add(down.position)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        change.historical.forEach { current.add(it.position) }
                        current.add(change.position)
                        change.consume()
                        if (!change.pressed) break
                    }
                    ink.strokes.add(current.toList())
                    current.clear()
                    onStrokeEnd()
                }
            },
    ) {
        if (ink.isEmpty && current.isEmpty()) {
            Text(
                "Viết công thức vào đây",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun draw(points: List<Offset>) {
                if (points.isEmpty()) return
                if (points.size == 1) { drawCircle(inkColor, radius = 1.5.dp.toPx(), center = points[0]); return }
                val path = Path().apply {
                    moveTo(points[0].x, points[0].y)
                    for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
                }
                drawPath(path, inkColor, style = stroke)
            }
            ink.strokes.forEach { draw(it) }
            draw(current)
            // đường kẻ mờ gợi ý viết trên một hàng
            drawLine(guideColor, Offset(16.dp.toPx(), size.height * 0.72f),
                Offset(size.width - 16.dp.toPx(), size.height * 0.72f), strokeWidth = 1.dp.toPx())
        }
    }
}

// ---------- Preview ----------
@Preview(name = "Bảng viết tay", showBackground = true, widthDp = 360)
@Composable
private fun HandwritingPadPreview() = PreviewSurface {
    val ink = remember {
        InkState().apply {
            strokes.add(List(20) { Offset(60f + it * 12f, 160f - (it % 5) * 14f) })
            strokes.add(listOf(Offset(330f, 120f), Offset(380f, 200f)))
        }
    }
    HandwritingPad(ink, onStrokeEnd = {}, modifier = Modifier.fillMaxWidth().height(220.dp))
}
