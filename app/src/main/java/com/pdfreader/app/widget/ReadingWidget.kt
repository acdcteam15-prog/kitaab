package com.pdfreader.app.widget

import com.pdfreader.app.ui.base.L

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.view.View
import android.widget.RemoteViews
import com.pdfreader.app.R
import com.pdfreader.app.data.local.AppDatabase
import com.pdfreader.app.data.model.prettyTitle
import com.pdfreader.app.ui.home.HomeActivity
import com.pdfreader.app.utils.PreferenceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Home-screen widget: last book's cover, title, progress, today's pages vs goal and streak.
 * Tap → opens the book directly. Refreshed when you leave the reader and on Home resume.
 */
class ReadingWidget : com.pdfreader.app.widget.BookyWidget() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        scope.launch {
            try { render(context, manager, ids) } finally { pending.finish() }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Call after reading so the widget shows the new page. Safe if no widget exists. */
        fun refresh(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            WidgetKit.refreshReadingWidgets(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, ReadingWidget::class.java))
            if (ids.isEmpty()) return
            scope.launch { render(app, manager, ids) }
        }

        private suspend fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val prefs = PreferenceManager(context)
            val owner = prefs.currentUser
            val bookId = prefs.lastOpenedBookId
            val progress = if (owner.isNotEmpty() && bookId.isNotEmpty())
                AppDatabase.getInstance(context).progressDao().getProgress(bookId, owner) else null

            val look = WidgetTheme.look(context)
            val views = RemoteViews(context.packageName, R.layout.widget_reading)
            if (progress != null && !progress.isFinished) {
                com.pdfreader.app.widget.WidgetText.set(context, views, R.id.wTitle, L.n(prettyTitle(progress.bookName.ifEmpty { L.t("Your book", "كتابك") })), 200, 2)
                views.setProgressBar(R.id.wProgress, 100, progress.percent, false)
                com.pdfreader.app.widget.WidgetText.set(context, views, R.id.wPage, L.t("Page ${progress.currentPage + 1} / ${progress.totalPages}  •  ${progress.percent}%", com.pdfreader.app.prayer.PrayerUi.ar("صفحة ${progress.currentPage + 1} من ${progress.totalPages}  •  ${progress.percent}٪")))
                views.setViewVisibility(R.id.wProgress, View.VISIBLE)
                val thumb = File(File(context.getExternalFilesDir(null), "thumbs"), "$bookId.png")
                if (thumb.exists()) {
                    WidgetKit.cover(thumb, 300)?.let { c -> val d = context.resources.displayMetrics.density; views.setImageViewBitmap(R.id.wCover, WidgetPictures.cover(c, (64 * d).toInt(), (90 * d).toInt(), 10 * d)) }
                }
            } else {
                com.pdfreader.app.widget.WidgetText.set(context, views, R.id.wTitle, L.t("Pick your next book", "اختر كتابك التالي"), 200, 2)
                com.pdfreader.app.widget.WidgetText.set(context, views, R.id.wPage, "")
                views.setViewVisibility(R.id.wProgress, View.GONE)
            }
            com.pdfreader.app.widget.WidgetText.set(context, views, R.id.wLabel, L.t("Continue reading", "متابعة القراءة"))
            views.setInt(R.id.wColumn, "setLayoutDirection", if (L.isAr()) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)
            val today = prefs.pagesToday; val goal = prefs.dailyPageGoal
            val streak = prefs.readingStreakDays
            com.pdfreader.app.widget.WidgetText.set(context, views, R.id.wToday, buildString {
                append(if (today >= goal) L.t("✓ Goal done ($today pages)", com.pdfreader.app.prayer.PrayerUi.ar("✓ تحقق الهدف ($today صفحة)")) else L.t("Today: $today / $goal pages", com.pdfreader.app.prayer.PrayerUi.ar("اليوم: $today من $goal صفحة")))
                if (streak >= 2) append(com.pdfreader.app.prayer.PrayerUi.ar("   🔥 $streak"))
            })

            val intent = Intent(context, HomeActivity::class.java)
                .putExtra(HomeActivity.EXTRA_OPEN_LAST, progress != null)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            views.setOnClickPendingIntent(R.id.widgetRoot, PendingIntent.getActivity(
                context, 7, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))

            WidgetTheme.finish(context, manager, ids, views, look, primary = intArrayOf(R.id.wTitle),
                secondary = intArrayOf(R.id.wLabel, R.id.wPage), accent = intArrayOf(R.id.wToday), progress = intArrayOf(R.id.wProgress))
        }
    }
}
