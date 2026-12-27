package com.pdfreader.app.widget

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.pdfreader.app.R
import com.pdfreader.app.data.local.AppDatabase
import com.pdfreader.app.data.model.prettyTitle
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.home.HomeActivity
import com.pdfreader.app.utils.PreferenceManager

/**
 * Home-screen widget: last book's cover, title, progress, today's pages vs goal and streak.
 * Tap → opens the book directly. Refreshed when you leave the reader and on Home resume.
 */
class ReadingWidget : BookyWidget() {
    override val face: WidgetFace get() = ReadingWidget

    internal companion object : WidgetFace(ReadingWidget::class.java, 330, 150) {

        /** Call after reading so the widget shows the new page. The streak and the shelf follow. */
        override fun refresh(context: Context) {
            super.refresh(context)
            WidgetKit.refreshReadingWidgets(context)
        }

        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val prefs = PreferenceManager(ctx)
            val owner = prefs.currentUser
            val bookId = prefs.lastOpenedBookId
            val book = (if (owner.isNotEmpty() && bookId.isNotEmpty())
                AppDatabase.getInstance(ctx).progressDao().getProgress(bookId, owner) else null)?.takeIf { !it.isFinished }

            val look = WidgetTheme.look(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_reading)
            // the cover is as high as the widget, and never more than two fifths of its width
            val ch = minOf(box.h - 24, (box.w * 0.4f / 0.71f).toInt()).coerceAtLeast(36)
            val cw = (ch * 0.71f).toInt()
            val withCover = book != null && box.w >= 170
            val room = box.w - 24 - if (withCover) cw + 12 else 0
            val name = if (book != null) prettyTitle(book.bookName.ifEmpty { L.t("Your book", "كتابك") }) else L.t("Pick your next book", "اختر كتابك التالي")
            // what is left of the height decides which lines are shown
            val free = box.h - 24 - WidgetText.height(ctx, R.id.wTitle) - if (book != null) 14 else 0      // 14: the bar
            val page = WidgetText.height(ctx, R.id.wPage) + 4
            val today = WidgetText.height(ctx, R.id.wToday) + 2
            val label = WidgetText.height(ctx, R.id.wLabel)
            val showPage = book != null && free >= page
            val showToday = free >= (if (showPage) page else 0) + today
            val showLabel = free >= (if (showPage) page else 0) + today + label
            val twoLines = free >= (if (showPage) page else 0) + today + label + WidgetText.height(ctx, R.id.wTitle)

            v.show(R.id.wCover, withCover)
            if (withCover && book != null) v.setImageViewBitmap(R.id.wCover, WidgetPictures.book(ctx, WidgetKit.thumb(ctx, book.bookId), name, cw, ch, look))
            WidgetText.set(ctx, v, R.id.wLabel, L.t("Continue reading", "متابعة القراءة"), room)
            WidgetText.set(ctx, v, R.id.wTitle, name, room, if (twoLines) 2 else 1)
            v.setProgressBar(R.id.wProgress, 100, book?.percent ?: 0, false)
            WidgetText.set(ctx, v, R.id.wPage, if (book == null) "" else L.t("Page ${book.currentPage + 1} / ${book.totalPages}  •  ${book.percent}%", "صفحة ${book.currentPage + 1} من ${book.totalPages}  •  ${book.percent}%"), room)
            val pages = prefs.pagesToday; val goal = prefs.dailyPageGoal; val streak = prefs.streakNow
            WidgetText.set(ctx, v, R.id.wToday, (if (pages >= goal) L.t("✓ Goal done ($pages pages)", "✓ تحقق الهدف (${L.pagesAr(pages)})") else L.t("Today: $pages / $goal pages", "اليوم: $pages من ${L.pagesAr(goal, true)}")) +
                (if (streak >= 2) "   🔥 $streak" else ""), room)
            v.show(R.id.wLabel, showLabel); v.show(R.id.wPage, showPage); v.show(R.id.wProgress, book != null); v.show(R.id.wToday, showToday)
            v.setInt(R.id.wColumn, "setLayoutDirection", if (L.isAr()) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)

            v.setOnClickPendingIntent(R.id.widgetRoot, WidgetKit.open(ctx, 7, Intent(ctx, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_OPEN_LAST, book != null)))
            return WidgetTheme.finish(ctx, box, v, look, primary = intArrayOf(R.id.wTitle),
                secondary = intArrayOf(R.id.wLabel, R.id.wPage), accent = intArrayOf(R.id.wToday), progress = intArrayOf(R.id.wProgress))
        }
    }
}
