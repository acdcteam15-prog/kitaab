package com.pdfreader.app.quran

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.widget.BookyWidget
import com.pdfreader.app.widget.WidgetBox
import com.pdfreader.app.widget.WidgetFace
import com.pdfreader.app.widget.WidgetKit
import com.pdfreader.app.widget.WidgetPictures
import com.pdfreader.app.widget.WidgetText
import com.pdfreader.app.widget.WidgetTheme
import com.pdfreader.app.widget.show

/**
 * Home-screen widget: "continue my khitma". Shows the khitma-progress mark (percent, place and the ayah) and opens
 * the mushaf right there with one tap. With no khitma mark it continues from where you stopped.
 */
class QuranMarkWidget : BookyWidget() {
    override val face: WidgetFace get() = QuranMarkWidget

    internal companion object : WidgetFace(QuranMarkWidget::class.java, 330, 96) {
        @Volatile private var lastKey = ""

        /** Call after marks change. Does nothing if what the widget shows is unchanged. */
        override fun refresh(context: Context) {
            val app = context.applicationContext
            WidgetKit.run { if (WidgetKit.ids(app, cls).isNotEmpty() && keyOf(QuranStore.get(app).state) != lastKey) drawAll(app) }
        }

        /** Redraws now, even when what it shows is unchanged (the theme or light / dark changed). */
        fun refreshNow(context: Context) = super.refresh(context)

        /** What the widget shows, as a key, so a page turn (which only moves the position) does not redraw it. */
        private fun keyOf(st: QuranState): String {
            val g = st.progressG()
            return (if (g >= 0) "m$g/${st.khatma?.percent()}" else "l${st.lastG}") + L.isAr()
        }

        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val look = WidgetTheme.look(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_quran_mark)
            val st = QuranStore.get(ctx).state
            val key = keyOf(st)
            val idx = QuranData.index(ctx)
            val mark = st.progressG().takeIf { it >= 0 }
            val g = (mark ?: st.lastG).coerceIn(0, QuranIndex.TOTAL - 1)
            val pct = st.khatma?.percent() ?: 0
            val left = st.khatma?.pagesLeft() ?: 0
            WidgetText.set(ctx, v, R.id.wqLabel, if (mark == null) L.t("Continue reading", "متابعة القراءة")
                else if (box.w < 260) "$pct%" else L.t("$pct% · $left pages left", "$pct% · بقي ${L.pagesAr(left)}"), box.w / 2 - 16)
            WidgetText.set(ctx, v, R.id.wqTitle, "${idx.surahOf(g).name} · ${L.t("p.", "ص")} ${idx.pageOf(g)}", box.w / 2)
            val ayah = QuranData.ayat(ctx).getOrNull(g) ?: ""
            v.setContentDescription(R.id.wqPic, "$ayah ${idx.label(g)}")
            v.show(R.id.wqBar, mark != null)
            v.setProgressBar(R.id.wqBar, 100, pct, false)
            val room = box.h - 16 - WidgetText.height(ctx, R.id.wqTitle) - if (mark != null) 9 else 0
            v.show(R.id.wqPic, room >= 20)
            v.setImageViewBitmap(R.id.wqPic, WidgetPictures.ayah(ctx, ayah, idx.ayahOf(g), box.w - 32, room.coerceAtLeast(20), look.primary, look.accent, 25f * box.zoom.coerceIn(1f, 1.7f)))
            v.setOnClickPendingIntent(R.id.wqRoot, WidgetKit.open(ctx, 8, Intent(ctx, QuranReaderActivity::class.java).putExtra(QuranReaderActivity.EXTRA_G, g)))
            if (box.id != 0) lastKey = key
            return WidgetTheme.finish(ctx, box, v, look, primary = intArrayOf(R.id.wqTitle), accent = intArrayOf(R.id.wqLabel), progress = intArrayOf(R.id.wqBar))
        }
    }
}
