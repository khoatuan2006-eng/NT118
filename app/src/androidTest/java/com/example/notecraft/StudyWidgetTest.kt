package com.example.notecraft

import android.app.NotificationManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.TypedValue
import android.view.View
import com.example.notecraft.data.local.StudyItem
import java.io.File
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.widget.RemoteViews
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.notecraft.data.local.AppDatabase
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.widget.StudyWidget
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class StudyWidgetTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as NoteCraftApp

    @Test fun providerAndLayout() {
        val provider = ComponentName(app, StudyWidget::class.java)
        val info = AppWidgetManager.getInstance(app).installedProviders.first { it.provider == provider }
        instrumentation.runOnMainSync {
            for (layout in listOf(info.initialLayout, R.layout.study_widget_preview)) {
                val view = RemoteViews(app.packageName, layout).apply(app, null)
                assertNotNull(view.findViewById<View>(R.id.study_add))
            }
        }
    }

    /** Một trang mỗi lịch nhắc; chỉ banner nhiều trang mới hiện nút ‹ › và chấm trang. */
    @Test fun carouselPagesAndButtons() {
        val now = 1_766_000_000_000L
        val items = listOf(
            StudyItem("b", "Ma trận nghịch đảo", now - 60_000L, upcoming = 2),
            StudyItem("a", "Đạo hàm", now + 3_600_000L, upcoming = 2),
            StudyItem("c", "Lượng giác", null, upcoming = 2),
        )
        assertEquals("Nhắc nhở · 1 đến giờ", StudyWidget.headerLabel(items, now))
        assertEquals("Nhắc nhở · 2 lịch", StudyWidget.headerLabel(items.drop(1), now))
        assertEquals("Nhắc nhở", StudyWidget.headerLabel(emptyList(), now))
        assertEquals("○ ● ○", StudyWidget.dots(1, 3))
        assertEquals("3/8", StudyWidget.dots(2, 8))
        instrumentation.runOnMainSync {
            val many = StudyWidget.views(app, "", items, compact = false, now = now).apply(app, null)
            val flipper = many.findViewById<android.widget.ViewFlipper>(R.id.study_flipper)
            assertEquals(View.VISIBLE, flipper.visibility)
            assertEquals(3, flipper.childCount)
            assertEquals(View.VISIBLE, many.findViewById<View>(R.id.study_next).visibility)
            val one = StudyWidget.views(app, "", items.take(1), compact = false, now = now).apply(app, null)
            assertEquals(View.GONE, one.findViewById<View>(R.id.study_flipper).visibility)
            assertEquals(1, one.findViewById<android.view.ViewGroup>(R.id.study_single).childCount)
            assertEquals(View.GONE, one.findViewById<View>(R.id.study_next).visibility)
        }
    }

    /**
     * Vẽ từng trang của widget ra ảnh PNG (files/widget-preview) để xem tận mắt mà không đụng dữ liệu thật.
     * Lấy ảnh: adb exec-out run-as com.example.notecraft tar c files/widget-preview > preview.tar
     */
    @Test fun renderPreviews() {
        val now = 1_766_000_000_000L
        val hour = 3_600_000L
        val all = listOf(
            StudyItem("b", "Ma trận nghịch đảo", now - 60_000L, upcoming = 3),
            StudyItem("a", "Đạo hàm và tích phân cơ bản — công thức cần nhớ", now + 26 * hour, upcoming = 3),
            StudyItem("d", "Từ vựng IELTS Unit 5", now + 60 * hour, upcoming = 3),
            StudyItem("c", "Công thức lượng giác", null, upcoming = 3),
        )
        val sets = listOf("carousel" to all, "single" to all.subList(1, 2), "empty" to emptyList())
        val dir = File(app.filesDir, "widget-preview").apply { deleteRecursively(); mkdirs() }
        val dp = { v: Float -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, app.resources.displayMetrics).toInt() }
        for ((mode, night) in listOf("light" to Configuration.UI_MODE_NIGHT_NO, "dark" to Configuration.UI_MODE_NIGHT_YES)) {
            val config = Configuration(app.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
            }
            val context = app.createConfigurationContext(config)
            for ((name, items) in sets) for ((size, h, compact) in listOf(Triple("4x2", 200f, false), Triple("4x1", 112f, true))) {
                instrumentation.runOnMainSync {
                    val view = StudyWidget.views(context, "", items, compact, now).apply(context, null) as android.view.ViewGroup
                    val flipper = view.findViewById<android.widget.ViewFlipper>(R.id.study_flipper)
                    flipper.stopFlipping(); flipper.inAnimation = null; flipper.outAnimation = null
                    val pages = if (flipper.visibility == View.VISIBLE) flipper.childCount else 1
                    for (page in 0 until pages) {
                        if (pages > 1) flipper.displayedChild = page
                        val w = dp(347f); val height = dp(h)
                        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                        view.layout(0, 0, w, height)
                        val bitmap = Bitmap.createBitmap(w, height, Bitmap.Config.ARGB_8888)
                        view.draw(Canvas(bitmap))
                        File(dir, "$mode-$size-$name-$page.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        // Tiêu đề và dòng gợi ý của trang đang hiện phải nằm trọn trong widget (không bị cắt).
                        val shown = if (pages > 1) flipper.currentView else view.findViewById<android.view.ViewGroup>(R.id.study_single).getChildAt(0)
                        for (id in listOf(R.id.study_title, R.id.study_hint)) {
                            val text = shown.findViewById<android.widget.TextView>(id)
                            val box = android.graphics.Rect().also { text.getDrawingRect(it); view.offsetDescendantRectToMyCoords(text, it) }
                            assertTrue("$mode $size $name $page: ${text.text} bị cắt", text.height > 0 && box.top >= 0 && box.bottom <= height)
                        }
                    }
                }
            }
        }
    }

    @Test fun nextReviewThenPinnedAndNoCrossAccountData() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        try {
            val dao = db.noteDao()
            val pinned = NoteEntity(userId = "A", pinned = true)
            val later = NoteEntity(userId = "A", reminderAt = 90L)
            val soon = NoteEntity(userId = "A", reminderAt = 30L)
            listOf(pinned, later, soon, NoteEntity(userId = "B", reminderAt = 5L)).forEach { dao.upsert(it) }
            // Thứ tự trang: lịch gần nhất trước, ghi chú ghim (không lịch) sau; không lẫn tài khoản khác.
            assertEquals(listOf(soon.id, later.id, pinned.id), dao.studyItems("A").first().map { it.id })
            assertEquals(2, dao.studyItems("A").first().first().upcoming)
            assertEquals(listOf(soon.id), dao.studyItems("A", limit = 1).first().map { it.id })
            assertEquals(0, dao.advance("A", soon.id, 10, 40))
            assertEquals(1, dao.advance("A", soon.id, 30, null))
            assertEquals(listOf(later.id, pinned.id), dao.studyItems("A").first().map { it.id })
            dao.upsert(later.copy(isDeleted = true))
            assertEquals(listOf(pinned.id), dao.studyItems("A").first().map { it.id })
            assertTrue(dao.studyItems("").first().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test fun notificationSnoozeAndCancelOnTestDevice() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("studyProbe") == "yes")
        val c = app.container
        assumeTrue(c.auth.uid.isEmpty())
        val dao = c.db.noteDao()
        val note = NoteEntity(title = "NoteCraft study test")
        val manager = app.getSystemService(NotificationManager::class.java)
        runBlocking {
            dao.upsert(note)
            try {
                val now = System.currentTimeMillis()
                val later = now + 3_600_000L
                c.reminders.schedule(note.id, listOf(now + 2500, later))
                withTimeout(45000) {
                    while (manager.activeNotifications.none { it.id == note.id.hashCode() }) delay(300)
                }
                val notification = manager.activeNotifications.first { it.id == note.id.hashCode() }.notification
                assertEquals(later, dao.getById("", note.id)?.reminderAt)
                notification.actions.first { it.title.toString() == "Hoãn 15 phút" }.actionIntent.send()
                withTimeout(15000) {
                    while (dao.getById("", note.id)?.reminderAt == later) delay(100)
                }
                val delay = checkNotNull(dao.getById("", note.id)?.reminderAt) - System.currentTimeMillis()
                assertTrue(delay in 880000L..900000L)
                c.reminders.cancel(note.id)
                assertNull(dao.getById("", note.id)?.reminderAt)
            } finally {
                c.reminders.cancel(note.id)
                c.db.openHelper.writableDatabase.execSQL("DELETE FROM notes WHERE id = ? AND userId = ''", arrayOf(note.id))
            }
        }
    }
}
