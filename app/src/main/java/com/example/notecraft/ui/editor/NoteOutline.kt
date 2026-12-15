package com.example.notecraft.ui.editor

import android.webkit.WebView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONArray

private data class Heading(val level: Int, val text: String)

// Use the rendered document so fenced code, repeated titles and Setext headings work as in preview.
private const val HEADINGS = "document.querySelectorAll('main :is(h1,h2,h3,h4,h5,h6):not(.print-title)')"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteOutline(reader: WebView, ready: Boolean, dismiss: () -> Unit) {
    var entries by remember(reader) { mutableStateOf<List<Heading>?>(null) }
    LaunchedEffect(reader, ready) {
        if (ready) reader.evaluateJavascript(
            "Array.from($HEADINGS,h=>[Number(h.tagName[1]),h.innerText.trim().slice(0,200)])"
        ) { data ->
            val array = JSONArray(data.takeUnless { it == "null" } ?: "[]")
            entries = List(array.length()) { i ->
                val row = array.getJSONArray(i)
                Heading(row.getInt(0), row.getString(1).ifBlank { "Không tiêu đề" })
            }
        }
    }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val headings = entries
        Text("Mục lục", Modifier.padding(horizontal = 24.dp),
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        when {
            headings == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(24.dp))
            headings.isEmpty() -> Text("Thêm tiêu đề bằng #, ## hoặc ### và một dấu cách ở đầu dòng.",
                Modifier.padding(24.dp))
            else -> {
                val base = headings.minOf { it.level }
                LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
                    itemsIndexed(headings) { index, heading ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                reader.evaluateJavascript(
                                    "$HEADINGS[$index]?.scrollIntoView({block:'start'})", null)
                                dismiss()
                            }.padding(start = (24 + 14 * (heading.level - base)).dp, end = 20.dp, top = 14.dp, bottom = 14.dp)
                        ) {
                            Text("H${heading.level}", color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(34.dp))
                            Text(heading.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (heading.level == base) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
    }
}
