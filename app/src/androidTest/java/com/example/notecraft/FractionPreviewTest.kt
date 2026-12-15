package com.example.notecraft

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.test.core.app.ActivityScenario
import com.example.notecraft.ui.editor.NoteReader
import org.junit.Test

class FractionPreviewTest {
    private fun find(view: View): WebView? {
        if (view is WebView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            find(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    @Test fun inlineFraction() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.setContent {
                    NoteReader("", "Hôm nay tôi buồn vì x² + 1 = $$\\frac{3}{2}$$", "test",
                        false, {}, Modifier.fillMaxSize())
                }
            }
            val result = java.util.concurrent.atomic.AtomicBoolean()
            repeat(40) {
                Thread.sleep(250)
                scenario.onActivity { activity ->
                    val view = find(activity.window.decorView) ?: return@onActivity
                    if (view.title == "ready") {
                        view.evaluateJavascript("!!document.querySelector('.katex .mfrac')") {
                            result.set(it == "true")
                        }
                    }
                }
                if (result.get()) {
                    scenario.onActivity { activity ->
                        val view = requireNotNull(find(activity.window.decorView))
                        val image = Bitmap.createBitmap(view.width, 360, Bitmap.Config.ARGB_8888)
                        view.draw(Canvas(image))
                        activity.cacheDir.resolve("fraction-test.png").outputStream().use {
                            image.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                    }
                    return
                }
            }
            error("Fraction did not render")
        }
    }
}
