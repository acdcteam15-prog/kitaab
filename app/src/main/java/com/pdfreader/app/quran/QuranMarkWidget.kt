package com.pdfreader.app.quran

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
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
 * Home-screen widget: "continue from my mark". Shows the mark you touched last (its colour, place and the ayah) and opens
 * the mushaf right there with one tap. With no marks it continues from where you stopped.
 */
class QuranMarkWidget : AppWidgetProvider() {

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

        /** What the widget shows, as a key, so a page turn (which only moves the position) does not redraw it. */
        private fun keyOf(st: QuranState): String {
            val m = st.latestBookmark()
            return if (m != null) "m${m.g}/${m.color}/${m.at}" else "l${st.lastG}"
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray, onlyIfChanged: Boolean = false) {
            val st = QuranStore.get(context).state
            val key = keyOf(st)
            if (onlyIfChanged && key == lastKey) return
            lastKey = key
            val idx = QuranData.index(context)
            val ayat = QuranData.ayat(context)
            val ar = QuranIndex::toArabicDigits
            val mark = st.latestBookmark()
            val g = (mark?.g ?: st.lastG).coerceIn(0, QuranIndex.TOTAL - 1)

            val views = RemoteViews(context.packageName, R.layout.widget_quran_mark)
            views.setTextViewText(R.id.wqLabel, if (mark != null) "المتابعة من العلامة" else "المتابعة من آخر موضع")
            views.setTextViewText(R.id.wqTitle, "${idx.label(g)} · ص ${ar(idx.pageOf(g))}")
            views.setTextViewText(R.id.wqText, ayat[g].let { if (it.length > 90) it.take(90).trimEnd() + "…" else it })
            views.setInt(R.id.wqStrip, "setBackgroundColor", if (mark != null) QuranMarks.argb(mark.color) else 0xFFD8B24A.toInt())

            val intent = Intent(context, QuranReaderActivity::class.java)
                .putExtra(QuranReaderActivity.EXTRA_G, g)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            views.setOnClickPendingIntent(R.id.wqRoot, PendingIntent.getActivity(
                context, 8, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            manager.updateAppWidget(ids, views)
        }
    }
}
