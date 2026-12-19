package com.example.notecraft.ui.components

import android.content.Context
import android.widget.TextView
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.noties.markwon.Markwon
import io.noties.markwon.ext.latex.JLatexMathPlugin
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tasklist.TaskListPlugin
import io.noties.markwon.inlineparser.MarkwonInlineParserPlugin

/**
 * Hiển thị Markdown bằng thư viện Markwon (TextView nhúng vào Compose).
 * Công thức: $$x^2$$ trong dòng, hoặc $$ ... $$ đứng riêng một khối.
 */
@Composable
/**
 * [selectable] = false: không chọn chữ được và không giữ thao tác chạm, để chạm xuyên xuống
 * phần tử cha (ví dụ thẻ bấm được để lật đáp án).
 */
fun MarkdownText(markdown: String, modifier: Modifier = Modifier, selectable: Boolean = true) {
    val context = LocalContext.current
    val textSizePx = with(LocalDensity.current) { 16.sp.toPx() }
    val markwon = remember(context, textSizePx) { createMarkwon(context, textSizePx) }
    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextView(ctx).apply {
                textSize = 16f
                setTextColor(textColor)
                setLineSpacing(0f, 1.15f)
                setTextIsSelectable(true)
            }
        },
        update = { view ->
            markwon.setMarkdown(view, markdown)
            if (!selectable) {
                // Markwon gắn LinkMovementMethod sau setMarkdown: gỡ ra để TextView không nhận chạm.
                view.setTextIsSelectable(false)
                view.movementMethod = null
                view.isClickable = false
                view.isLongClickable = false
                view.isFocusable = false
            }
        },
    )
}

private fun createMarkwon(context: Context, textSizePx: Float): Markwon =
    Markwon.builder(context)
        .usePlugin(MarkwonInlineParserPlugin.create())
        .usePlugin(JLatexMathPlugin.create(textSizePx) { builder -> builder.inlinesEnabled(true) })
        .usePlugin(StrikethroughPlugin.create())
        .usePlugin(TablePlugin.create(context))
        .usePlugin(TaskListPlugin.create(context))
        .build()
