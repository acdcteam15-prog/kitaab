package com.pdfreader.app.quran

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.pdfreader.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Home-screen widget: "continue my khitma". Shows the khitma-progress mark (percent, place and the ayah) and opens
 * the mushaf right there with one tap. With no khitma mark it continues from where you stopped.
 */
class QuranMarkWidget : com.pdfreader.app.widget.BookyWidget() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        scope.launch {
            try { render(context.applicationContext, manager, ids) } finally { pending.finish() }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        @Volatile private var lastKey = ""

        /** Call after marks change. Safe if no widget is on the home screen; does nothing if what it shows is unchanged. */
        fun refresh(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, QuranMarkWidget::class.java))
            if (ids.isEmpty()) return
            scope.launch { render(app, manager, ids, onlyIfChanged = true) }
        }

        /** Redraws now, even when what it shows is unchanged (the theme or light / dark changed). */
        fun refreshNow(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, QuranMarkWidget::class.java))
            if (ids.isNotEmpty()) scope.launch { render(app, manager, ids) }
        }

        /** What the widget shows, as a key, so a page turn (which only moves the position) does not redraw it. */
        private fun keyOf(st: QuranState): String {
            val g = st.progressG()
            return if (g >= 0) "m$g/${st.khatma?.percent()}" else "l${st.lastG}"
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray, onlyIfChanged: Boolean = false) {
            try {
                val st = QuranStore.get(context).state
                val key = keyOf(st) + com.pdfreader.app.ui.base.L.isAr()
                if (onlyIfChanged && key == lastKey) return
                val idx = QuranData.index(context)
                val ayat = QuranData.ayat(context)
                val ar = QuranIndex::toArabicDigits
                val mark = st.progressG().takeIf { it >= 0 }
                val g = (mark ?: st.lastG).coerceIn(0, QuranIndex.TOTAL - 1)
                val pct = st.khatma?.percent() ?: 0

                val views = RemoteViews(context.packageName, R.layout.widget_quran_mark)
                com.pdfreader.app.widget.WidgetText.set(context, views, R.id.wqLabel, if (mark != null)
                    com.pdfreader.app.ui.base.L.t("$pct% · ${st.khatma?.pagesLeft() ?: 0} pages left", "${ar(pct)}٪ · بقي ${ar(st.khatma?.pagesLeft() ?: 0)} صفحة")
                else com.pdfreader.app.ui.base.L.t("Continue reading", "متابعة القراءة"))
                com.pdfreader.app.widget.WidgetText.set(context, views, R.id.wqTitle, "${idx.surahOf(g).name} · ${com.pdfreader.app.ui.base.L.t("p.", "ص")} ${ar(idx.pageOf(g))}")
                val ayah = ayat.getOrNull(g) ?: ""
                views.setContentDescription(R.id.wqPic, "$ayah ${idx.label(g)}")
                views.setViewVisibility(R.id.wqBar, if (mark != null) android.view.View.VISIBLE else android.view.View.GONE)
                views.setProgressBar(R.id.wqBar, 100, pct, false)
                val look = com.pdfreader.app.widget.WidgetTheme.look(context)
                views.setOnClickPendingIntent(R.id.wqRoot, open(context, 8, Intent(context, QuranReaderActivity::class.java)
                    .putExtra(QuranReaderActivity.EXTRA_G, g)))
                com.pdfreader.app.widget.WidgetTheme.finish(context, manager, ids, views, look, primary = intArrayOf(R.id.wqTitle),
                    accent = intArrayOf(R.id.wqLabel), progress = intArrayOf(R.id.wqBar)) { one, id ->
                    val (w, h) = com.pdfreader.app.widget.WidgetPictures.size(context, manager, id)
                    one.setImageViewBitmap(R.id.wqPic, com.pdfreader.app.widget.WidgetPictures.ayah(context, ayah, idx.ayahOf(g), w - 32,
                        (h - (if (mark != null) 50 else 40)).coerceAtLeast(24), look.primary, look.accent, 25f))
                }
                lastKey = key
            } catch (t: Throwable) {
                // Never leave the widget blank or broken: show a plain button that opens the Quran
                val views = RemoteViews(context.packageName, R.layout.widget_quran_mark)
                com.pdfreader.app.widget.WidgetText.set(context, views, R.id.wqTitle, com.pdfreader.app.ui.base.L.t("Open the Quran", "افتح المصحف"))
                views.setViewVisibility(R.id.wqBar, android.view.View.GONE)
                views.setOnClickPendingIntent(R.id.wqRoot, open(context, 8, Intent(context, QuranHomeActivity::class.java)))
                runCatching {
                    com.pdfreader.app.widget.WidgetTheme.finish(context, manager, ids, views, com.pdfreader.app.widget.WidgetTheme.look(context),
                        primary = intArrayOf(R.id.wqTitle), accent = intArrayOf(R.id.wqLabel))
                }
            }
        }

        private fun open(context: Context, code: Int, intent: Intent): PendingIntent =
            PendingIntent.getActivity(context, code, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
