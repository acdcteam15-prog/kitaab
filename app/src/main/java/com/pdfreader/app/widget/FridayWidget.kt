package com.pdfreader.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.pdfreader.app.R
import com.pdfreader.app.prayer.PrayerCalc
import com.pdfreader.app.prayer.PrayerScheduler
import com.pdfreader.app.prayer.PrayerStore
import com.pdfreader.app.quran.KahfProgress
import com.pdfreader.app.quran.QuranReaderActivity
import com.pdfreader.app.ui.base.L
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Friday widget: how much of Surat Al-Kahf is read, when Friday is, the khutbah time and the reminder of salawat. */
class FridayWidget : BookyWidget() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context.applicationContext, manager, ids)
        PrayerScheduler.schedule(context.applicationContext)
    }

    companion object {
        fun refresh(context: Context) {
            val app = context.applicationContext
            val ids = WidgetKit.ids(app, FridayWidget::class.java)
            if (ids.isNotEmpty()) render(app, AppWidgetManager.getInstance(app), ids)
        }

        private fun render(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
            val st = PrayerStore(ctx)
            val today = LocalDate.now()
            val friday = today.dayOfWeek == DayOfWeek.FRIDAY
            val days = ChronoUnit.DAYS.between(today, KahfProgress.friday(today)).toInt()
            val read = KahfProgress.ayatRead(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_friday)
            WidgetText.set(ctx, v, R.id.wfTitle, L.t("Surat Al-Kahf", "سورة الكهف"))
            WidgetText.set(ctx, v, R.id.wfWhen, when (days) {
                0 -> L.t("Today is Friday", "اليوم الجمعة")
                1 -> L.t("Friday tomorrow", "غدًا الجمعة")
                2 -> L.t("Friday in 2 days", "الجمعة بعد يومين")
                else -> L.t("Friday in $days days", "الجمعة بعد $days أيام")
            })
            v.setProgressBar(R.id.wfBar, KahfProgress.COUNT, read, false)
            WidgetText.set(ctx, v, R.id.wfPages, if (read >= KahfProgress.COUNT) L.t("Read ✓", "تمت القراءة ✓")
                else L.t("$read of ${KahfProgress.COUNT} ayat", "$read من ${KahfProgress.COUNT} آية"))
            val khutbah = st.khutbah()
            WidgetText.set(ctx, v, R.id.wfLine, if (friday && khutbah != null) L.t("Khutbah ${PrayerCalc.clock(khutbah)} · send salawat on the Prophet ﷺ", "الخطبة ${PrayerCalc.clock(khutbah)} · أكثر من الصلاة على النبي ﷺ")
                else L.t("Send salawat on the Prophet ﷺ", "أكثر من الصلاة على النبي ﷺ"), 300)
            WidgetText.set(ctx, v, R.id.wfDone, if (KahfProgress.done(ctx)) L.t("Undo", "تراجع") else L.t("Mark read", "قرأتها"))
            v.setOnClickPendingIntent(R.id.wfDone, PendingIntent.getBroadcast(ctx, 7520, Intent(ctx, KahfTickReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            v.setOnClickPendingIntent(R.id.wfRoot, WidgetKit.open(ctx, 15,
                Intent(ctx, QuranReaderActivity::class.java).putExtra(QuranReaderActivity.EXTRA_G, KahfProgress.resumeAt(ctx))))
            WidgetTheme.finish(ctx, manager, ids, v, WidgetTheme.look(ctx), primary = intArrayOf(R.id.wfPages),
                secondary = intArrayOf(R.id.wfWhen, R.id.wfLine), accent = intArrayOf(R.id.wfTitle, R.id.wfDone), progress = intArrayOf(R.id.wfBar))
        }
    }
}

/** The "Mark read" tick on [FridayWidget]. */
class KahfTickReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        KahfProgress.toggle(ctx)
        FridayWidget.refresh(ctx)
    }
}
