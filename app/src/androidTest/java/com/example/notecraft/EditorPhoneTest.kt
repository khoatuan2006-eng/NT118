package com.example.notecraft

import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import androidx.activity.compose.setContent
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.example.notecraft.ui.editor.NoteEditorScreen
import com.example.notecraft.ui.editor.NoteEditorViewModel
import kotlinx.coroutines.cancel
import org.junit.Test

class EditorPhoneTest {
    private val ui = InstrumentationRegistry.getInstrumentation().uiAutomation.apply {
        // Menu ⋮ và bảng Mục lục là các cửa sổ bật lên riêng: tìm trong mọi cửa sổ, không chỉ cửa sổ đang focus.
        serviceInfo = serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
    }
    private fun roots(): List<AccessibilityNodeInfo> =
        ui.windows.sortedByDescending { it.layer }.mapNotNull { it.root }.ifEmpty { listOfNotNull(ui.rootInActiveWindow) }
    private fun node(n: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
        if (n == null || n.packageName?.toString() != "com.example.notecraft") return null
        if (n.text?.toString()?.lines()?.any { it == label } == true || n.contentDescription?.toString() == label) return n
        for (i in 0 until n.childCount) node(n.getChild(i), label)?.let { return it }
        return null
    }
    private fun click(label: String) {
        repeat(35) {
            Thread.sleep(300)
            var n = roots().firstNotNullOfOrNull { node(it, label) }
            while (n != null) {
                if (n.isClickable && n.isEnabled && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
                n = n.parent
            }
        }
        val labels = mutableListOf<String>()
        fun inspect(n: AccessibilityNodeInfo?) {
            if (n == null || n.packageName?.toString() != "com.example.notecraft") return
            if (n.text != null) labels.add(n.text.take(40).toString())
            for (i in 0 until n.childCount) inspect(n.getChild(i))
        }
        roots().forEach(::inspect)
        error("Cannot tap $label in ${labels.take(8)}")
    }
    private fun reader(v: View): WebView? {
        if (v is WebView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) reader(v.getChildAt(i))?.let { return it }
        return null
    }
    @Test fun editAndNavigate() {
        val body = "# Bài học\n\n" + "Dòng mẫu\n\n".repeat(45) + "## Bài tập\n\n" + "Kết quả\n\n".repeat(35)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var vm: NoteEditorViewModel
            scenario.onActivity { a ->
                val container = (a.application as NoteCraftApp).container
                vm = ViewModelProvider(a, viewModelFactory {
                    initializer { NoteEditorViewModel(container, SavedStateHandle()) }
                })[NoteEditorViewModel::class.java]
                // Never persist the test draft or schedule sync.
                vm.viewModelScope.cancel()
                vm.onContentChange(TextFieldValue(body))
                vm.bold()
                a.setContent { NoteEditorScreen(null, {}, {}, null, {}, {}, onBack = {}) }
            }
            click("Hoàn tác")
            scenario.onActivity { check(vm.content.text == body && vm.canRedo) }
            click("Làm lại")
            scenario.onActivity { check(vm.content.text.contains("**") && !vm.canRedo) }
            click("Hoàn tác")
            click("Thêm") // Mục lục nằm trong menu ⋮ (thanh dưới dành cho định dạng)
            click("Mục lục")
            click("Bài tập")
            repeat(30) {
                Thread.sleep(250)
                var scrolled = false
                scenario.onActivity { scrolled = (reader(it.window.decorView)?.scrollY ?: 0) > 500 }
                if (scrolled) return
            }
            error("Heading was not reached")
        }
    }
}
