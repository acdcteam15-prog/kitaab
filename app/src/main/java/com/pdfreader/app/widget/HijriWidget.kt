package com.pdfreader.app.widget

import android.content.Context
import android.widget.RemoteViews
import com.pdfreader.app.R
import com.pdfreader.app.prayer.PrayerHijri
import com.pdfreader.app.prayer.PrayerScheduler
import com.pdfreader.app.prayer.PrayerStore
import com.pdfreader.app.ui.base.L
import java.time.LocalDate

/** What comes next in the Hijri year: Ramadan, Eid al-Fitr or Eid al-Adha, and in how many days (0 = today). */
internal class HijriNext(val name: String, val days: Int, val eid: Boolean) {
    val line: String get() = when {
        days == 0 -> if (eid) L.t("Eid Mubarak", "عيد مبارك") else L.t("Ramadan Mubarak", "رمضان مبارك")
        days == 1 -> L.t("$name tomorrow", "غدًا $name")
        days == 2 -> L.t("$name in 2 days", "$name بعد يومين")
        days <= 10 -> L.t("$name in $days days", "$name بعد $days أيام")
        else -> L.t("$name in $days days", "$name بعد $days يومًا")
    }

    companion object {
        fun of(date: LocalDate, shift: Int): HijriNext? {
            for (k in 0..360) {
                val h = PrayerHijri.of(date.plusDays(k.toLong()), shift)
                if (h.month == 9 && h.day == 1) return HijriNext(L.t("Ramadan", "رمضان"), k, false)
                if (h.month == 10 && h.day == 1) return HijriNext(L.t("Eid al-Fitr", "عيد الفطر"), k, true)
                if (h.month == 12 && h.day == 10) return HijriNext(L.t("Eid al-Adha", "عيد الأضحى"), k, true)
            }
            return null
        }
    }
}

/** Small: the Hijri date with the Gregorian one, and the days to Ramadan or Eid. It follows the day shift chosen in Settings. */
class HijriWidget : BookyWidget() {
    override val face: WidgetFace get() = HijriWidget
    override val armsAlarm get() = true

    internal companion object : WidgetFace(HijriWidget::class.java, 150, 150) {
        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val st = PrayerStore(ctx)
            val date = LocalDate.now(st.setup().zone)
            val h = PrayerHijri.of(date, st.hijriShift)
            val v = RemoteViews(ctx.packageName, R.layout.widget_hijri)
            val room = box.w - 20
            WidgetText.set(ctx, v, R.id.whGreg, "${PrayerHijri.weekdays[date.dayOfWeek.value - 1]} ${date.dayOfMonth} ${PrayerHijri.gregorianMonths[date.monthValue - 1]}", room)
            WidgetText.number(ctx, v, R.id.whDay, "${h.day}")
            WidgetText.set(ctx, v, R.id.whMonth, PrayerHijri.months[h.month - 1] + if (box.w >= 130) " ${h.year}" else "", room)
            WidgetText.set(ctx, v, R.id.whNext, HijriNext.of(date, st.hijriShift)?.line ?: "", room)
            // a taller widget also names the sunnah fast of today or tomorrow
            val today = com.pdfreader.app.prayer.SunnahFast.of(date, st.hijriShift)
            val fast = today ?: com.pdfreader.app.prayer.SunnahFast.of(date.plusDays(1), st.hijriShift)
            if (fast != null) WidgetText.set(ctx, v, R.id.whFast, (if (today != null) L.t("Today: ", "اليوم ") else L.t("Tomorrow: ", "غدًا ")) + com.pdfreader.app.prayer.SunnahFast.title(fast), room)
            v.show(R.id.whFast, fast != null && box.h >= 165)
            v.show(R.id.whGreg, box.h >= 96); v.show(R.id.whNext, box.h >= 120)
            // the moon of this night of the month stands beside the day
            val look = WidgetTheme.look(ctx)
            v.setImageViewBitmap(R.id.whMoon, WidgetPictures.moon(ctx, (26 * box.zoom).toInt(), h.day, look))
            v.show(R.id.whMoon, box.w >= 96)
            v.setOnClickPendingIntent(R.id.whRoot, PrayerScheduler.open(ctx))
            return WidgetTheme.finish(ctx, box, v, look, primary = intArrayOf(R.id.whMonth),
                secondary = intArrayOf(R.id.whGreg, R.id.whFast), accent = intArrayOf(R.id.whDay, R.id.whNext))
        }
    }
}
