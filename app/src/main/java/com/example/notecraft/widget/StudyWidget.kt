package com.example.notecraft.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.VisibleForTesting
import com.example.notecraft.MainActivity
import com.example.notecraft.NoteCraftApp
import com.example.notecraft.R
import com.example.notecraft.data.local.StudyItem
import com.example.notecraft.util.NoteText
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/**
 * Widget "Nhắc nhở" dạng banner: mỗi lịch nhắc (rồi tới ghi chú đã ghim) là một trang,
 * tự trượt ngang sau 6 giây, nút ‹ › để chuyển trang, chấm báo đang ở trang nào, nút + tạo ghi chú.
 *
 * Màn hình chính giữ thao tác vuốt ngang để chuyển trang launcher, nên widget không nhận vuốt:
 * chuyển trang bằng tự trượt và nút ‹ ›.
 */
class StudyWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    // Đổi kích thước widget: cỡ thấp dùng trang gọn.
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        refresh(context)

    override fun onDisabled(context: Context) { enabled.value = false }

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val step = when (intent.action) {
            ACTION_NEXT -> RemoteViews::showNext
            ACTION_PREV -> RemoteViews::showPrevious
            else -> return super.onReceive(context, intent)
        }
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        // Cập nhật một phần: chỉ lật trang, giữ nguyên nội dung và hiệu ứng trượt.
        val views = RemoteViews(context.packageName, R.layout.study_widget).apply { step(this, R.id.study_flipper) }
        AppWidgetManager.getInstance(context).partiallyUpdateAppWidget(id, views)
    }

    private fun refresh(context: Context) {
        val pending = goAsync()
        val app = context.applicationContext as NoteCraftApp
        scope.launch {
            try {
                enabled.value = true
                val uid = app.container.auth.uid
                render(app, uid, app.container.db.noteDao().studyItems(uid, MAX_PAGES).first())
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val ACTION_NEXT = "com.example.notecraft.widget.NEXT"
        private const val ACTION_PREV = "com.example.notecraft.widget.PREV"
        private const val MAX_PAGES = 8

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val enabled = MutableStateFlow(false)

        @OptIn(ExperimentalCoroutinesApi::class)
        fun observe(app: NoteCraftApp) {
            val manager = AppWidgetManager.getInstance(app)
            enabled.value = manager.getAppWidgetIds(ComponentName(app, StudyWidget::class.java)).isNotEmpty()
            scope.launch {
                enabled.flatMapLatest { active ->
                    if (!active) emptyFlow() else app.container.notes.userId.flatMapLatest { uid ->
                        app.container.db.noteDao().studyItems(uid, MAX_PAGES).distinctUntilChanged()
                            .onStart { emit(emptyList()) }.map { uid to it }
                    }
                }.collect { (uid, items) -> render(app, uid, items) }
            }
        }

        private fun render(app: NoteCraftApp, uid: String, items: List<StudyItem>) {
            if (app.container.auth.uid != uid) return
            val manager = AppWidgetManager.getInstance(app)
            for (id in manager.getAppWidgetIds(ComponentName(app, StudyWidget::class.java))) {
                val minHeight = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                manager.updateAppWidget(id, views(app, uid, items, compact = minHeight in 1..149, widgetId = id))
            }
        }

        /** Dòng đầu: "Nhắc nhở · 2 đến giờ", "Nhắc nhở · 5 lịch nhắc" hoặc "Nhắc nhở". */
        internal fun headerLabel(items: List<StudyItem>, now: Long): String {
            val due = items.count { it.reminderAt != null && it.reminderAt <= now }
            val scheduled = items.firstOrNull()?.upcoming ?: 0
            return when {
                due > 0 -> "Nhắc nhở · $due đến giờ"
                scheduled > 0 -> "Nhắc nhở · $scheduled lịch"
                else -> "Nhắc nhở"
            }
        }

        /** Chấm báo trang "● ○ ○"; nhiều hơn 6 trang thì ghi "3/8". */
        internal fun dots(position: Int, total: Int): String =
            if (total > 6) "${position + 1}/$total"
            else List(total) { if (it == position) "●" else "○" }.joinToString(" ")

        @VisibleForTesting
        internal fun views(
            app: Context, uid: String, items: List<StudyItem>, compact: Boolean,
            now: Long = System.currentTimeMillis(), widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
        ): RemoteViews {
            val views = RemoteViews(app.packageName, R.layout.study_widget)
            views.setTextViewText(R.id.study_label, headerLabel(items, now))

            val pages = if (items.isEmpty()) listOf(null) else items
            val carousel = pages.size > 1
            val container = if (carousel) R.id.study_flipper else R.id.study_single
            views.setViewVisibility(R.id.study_flipper, if (carousel) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.study_single, if (carousel) View.GONE else View.VISIBLE)
            views.removeAllViews(R.id.study_flipper)
            views.removeAllViews(R.id.study_single)
            pages.forEachIndexed { index, item ->
                views.addView(container, page(app, uid, item, index, pages.size, compact, now))
            }

            for (button in listOf(R.id.study_prev, R.id.study_next)) {
                views.setViewVisibility(button, if (carousel) View.VISIBLE else View.GONE)
            }
            if (carousel && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                views.setOnClickPendingIntent(R.id.study_prev, turn(app, widgetId, ACTION_PREV))
                views.setOnClickPendingIntent(R.id.study_next, turn(app, widgetId, ACTION_NEXT))
            }
            views.setOnClickPendingIntent(R.id.study_add, open(app, uid, MainActivity.NEW_NOTE))
            return views
        }

        private fun page(
            app: Context, uid: String, item: StudyItem?, position: Int, total: Int, compact: Boolean, now: Long,
        ): RemoteViews {
            val views = RemoteViews(app.packageName,
                if (compact) R.layout.study_widget_page_compact else R.layout.study_widget_page)
            val at = item?.reminderAt
            val due = at != null && at <= now
            val label = at?.let { NoteText.reviewLabel(it, now) }

            if (!compact) {
                val chip = when {
                    item == null -> null
                    at == null -> R.id.study_chip_pinned
                    due -> R.id.study_chip_due
                    else -> R.id.study_chip_upcoming
                }
                for (id in listOf(R.id.study_chip_upcoming, R.id.study_chip_due, R.id.study_chip_pinned)) {
                    views.setViewVisibility(id, if (id == chip) View.VISIBLE else View.GONE)
                }
                if (label != null) views.setTextViewText(if (due) R.id.study_when_due else R.id.study_when_upcoming, label)
            }

            views.setTextViewText(R.id.study_title, item?.let { NoteText.displayTitle(it.title).take(120) }
                ?: "Chưa có lịch nhắc")
            views.setTextViewText(R.id.study_hint, when {
                item == null -> if (compact) "Chạm chuông trong ghi chú để hẹn giờ" else "Chạm biểu tượng chuông trong ghi chú để đặt lịch"
                compact -> label ?: "Đã ghim"
                at == null -> "Chưa hẹn giờ · chạm để mở"
                due -> "Chạm để mở ghi chú"
                else -> "Chạm để mở ghi chú"
            })
            views.setTextColor(R.id.study_hint, app.getColor(if (compact && due) R.color.widget_due else R.color.widget_text))

            views.setViewVisibility(R.id.study_dots, if (total > 1) View.VISIBLE else View.GONE)
            views.setTextViewText(R.id.study_dots, dots(position, total))

            views.setOnClickPendingIntent(R.id.study_page, open(app, uid, item?.id))
            return views
        }

        private fun open(app: Context, uid: String, id: String?): PendingIntent {
            val intent = Intent(app, MainActivity::class.java)
                .setData(Uri.Builder().scheme("notecraft").authority("widget").appendPath(uid).appendPath(id ?: "home").build())
                .putExtra(MainActivity.EXTRA_NOTE_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return PendingIntent.getActivity(app, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        private fun turn(app: Context, widgetId: Int, action: String): PendingIntent {
            val intent = Intent(app, StudyWidget::class.java).setAction(action)
                .setData(Uri.parse("notecraft://widget/turn/$widgetId/$action"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            return PendingIntent.getBroadcast(app, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
}
