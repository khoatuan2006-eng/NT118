package com.example.notecraft.ui.editor

import android.annotation.SuppressLint
import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.*
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import java.io.File
import com.example.notecraft.data.sync.photoDirectory
import com.example.notecraft.data.sync.audioDirectory
import com.example.notecraft.data.sync.audioPath

private const val ORIGIN = "https://reader.invalid/"
private val photoPath = Regex("photos/[a-f0-9-]{36}\\.jpg")

private class LocalReader(val photos: File, val audio: File, val script: String) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
        val path = request.url.toString().removePrefix(ORIGIN)
        val mime = when (path.substringAfterLast('.')) {
            "html" -> "text/html"
            "css" -> "text/css"
            "js" -> "application/javascript"
            "woff2" -> "font/woff2"
            "m4a" -> "audio/mp4"
            else -> "image/jpeg"
        }
        val stream = runCatching {
            when {
                !request.url.toString().startsWith(ORIGIN) -> null
                photoPath.matches(path) -> File(photos, path.substringAfter('/')).inputStream()
                audioPath.matches(path) -> File(audio, path.substringAfter('/')).inputStream()
                path in listOf("index.html", "reader.js", "markdown-it.min.js", "mermaid.min.js",
                    "katex.min.js", "katex.min.css") || path.matches(Regex("fonts/KaTeX_[A-Za-z0-9-]+\\.woff2")) ->
                    view.context.assets.open("reader/$path")
                else -> null
            }
        }.getOrNull()
        return WebResourceResponse(mime, null, stream)
    }

    override fun onPageFinished(view: WebView, url: String) {
        if (url == ORIGIN + "index.html") view.evaluateJavascript(script, null)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun NoteReader(
    title: String, body: String, owner: String, printRequest: Boolean,
    onPrinted: () -> Unit, modifier: Modifier,
    showOutline: Boolean = false, onDismissOutline: () -> Unit = {},
) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf(false) }
    val reader = remember {
        WebView(context).apply {
            settings.apply {
                javaScriptEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = true
                builtInZoomControls = true
                displayZoomControls = false
            }
            webViewClient = LocalReader(photoDirectory(context, owner), audioDirectory(context, owner),
                "renderNote(${JSONObject.quote(title)},${JSONObject.quote(body)}).catch(()=>document.title='failed')")
            webChromeClient = object : WebChromeClient() {
                override fun onReceivedTitle(view: WebView, title: String?) {
                    if (title == "ready") ready = true
                    if (title == "failed") Toast.makeText(context, "Không thể dựng ghi chú", Toast.LENGTH_LONG).show()
                }
            }
            loadUrl(ORIGIN + "index.html")
        }
    }
    AndroidView(factory = { reader }, modifier = modifier)
    if (showOutline) NoteOutline(reader, ready, onDismissOutline)
    DisposableEffect(reader) { onDispose { reader.destroy() } }
    LaunchedEffect(ready, printRequest) {
        if (ready && printRequest) {
            onPrinted()
            val name = title.ifBlank { "NoteCraft" }.replace(Regex("[/\\\\]"), "-").take(100)
            runCatching {
                context.getSystemService(PrintManager::class.java).print(name,
                    reader.createPrintDocumentAdapter(name),
                    PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
            }.onFailure {
                Toast.makeText(context, "Không thể mở dịch vụ in PDF", Toast.LENGTH_LONG).show()
            }
        }
    }
}
