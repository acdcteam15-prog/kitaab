package com.pdfreader.app.ui.base

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.pdfreader.app.R
import com.pdfreader.app.prayer.Prayer
import com.pdfreader.app.prayer.PrayerCalc
import com.pdfreader.app.prayer.PrayerHijri
import com.pdfreader.app.prayer.PrayerStore
import com.pdfreader.app.ui.settings.SettingsActivity
import java.time.LocalDate

/**
 * A new theme every day (Appearance > Theme, on by default). The day starts at Fajr. Everything that asks [Themes] for the
 * theme, accent or pattern gets the day's one: the screens, the widgets, the launcher icon and the notifications.
 */
object DailyTheme {
    private const val NOTE_CHANNEL = "daily_theme"
    private const val NOTE_ID = 7240

    class Today(val key: String, val occasion: ThemeRotation.Occasion?)

    // asked for every card that is drawn, so an answer is kept for a second
    private class Kept(val at: Long, val today: Today?)
    @Volatile private var kept: Kept? = null
    private fun edit(ctx: Context, change: android.content.SharedPreferences.Editor.() -> Unit) {
        sp(ctx).edit().apply(change).apply()
        kept = null
    }

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("daily_theme", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = sp(ctx).getBoolean("enabled", true)
    fun setEnabled(ctx: Context, on: Boolean) = edit(ctx) { putBoolean("enabled", on) }

    /** Friday, Ramadan, the two Eids and the National Day have a look of their own. */
    fun specialDays(ctx: Context) = sp(ctx).getBoolean("special", true)
    fun setSpecialDays(ctx: Context, on: Boolean) = edit(ctx) { putBoolean("special", on) }

    /** A quiet notification at sunrise that names the day's theme. */
    fun morningNote(ctx: Context) = sp(ctx).getBoolean("note", true)
    fun setMorningNote(ctx: Context, on: Boolean) = edit(ctx) { putBoolean("note", on) }

    fun excluded(ctx: Context): Set<String> = sp(ctx).getStringSet("excluded", null)?.toSet() ?: emptySet()

    /** Takes a theme out of the turns or puts it back. At least two stay in. */
    fun toggle(ctx: Context, key: String) {
        val out = excluded(ctx).toMutableSet()
        if (!out.remove(key)) { if (pool(ctx).size <= 2) return; out.add(key) }
        edit(ctx) { putStringSet("excluded", out) }
    }

    /** The themes that take turns. */
    fun pool(ctx: Context): List<String> {
        val out = excluded(ctx)
        val all = Themes.all.map { it.key }
        return all.filter { it !in out }.ifEmpty { all }
    }

    /** The date of the theme on screen: until Fajr it is still yesterday's. A minute early counts, for an alarm that is. */
    private fun day(st: PrayerStore, now: Long): LocalDate {
        val s = st.setup()
        val date = java.time.Instant.ofEpochMilli(now).atZone(s.zone).toLocalDate()
        return if (now + 60_000L < PrayerCalc.day(date, s).millis(Prayer.FAJR)) date.minusDays(1) else date
    }

    /** Today's look, or null when the daily change is off. */
    fun today(ctx: Context): Today? {
        val now = System.currentTimeMillis()
        kept?.let { if (now - it.at in 0..999) return it.today }
        return look(ctx, now).also { kept = Kept(now, it) }
    }

    private fun look(ctx: Context, now: Long): Today? {
        if (!enabled(ctx)) return null
        val st = PrayerStore(ctx)
        val date = day(st, now)
        val file = sp(ctx)
        // "Surprise me" holds for the rest of that day, also on a special day
        if (file.getLong("swap_day", Long.MIN_VALUE) == date.toEpochDay()) file.getString("swap_key", null)?.let { return Today(it, null) }
        val special = if (!specialDays(ctx)) null else {
            val h = PrayerHijri.of(date, st.hijriShift)
            ThemeRotation.occasion(date, h.month, h.day, st.ramadanActive(date), st.tzId == "Asia/Dubai")
        }
        return Today(special?.theme ?: ThemeRotation.pick(date.toEpochDay(), pool(ctx)), special)
    }

    /** Another theme for the rest of today. */
    fun swap(ctx: Context) {
        val now = Themes.currentKey(ctx)
        val key = pool(ctx).filter { it != now }.ifEmpty { Themes.all.map { it.key }.filter { it != now } }.random()
        val date = day(PrayerStore(ctx), System.currentTimeMillis())
        edit(ctx) { putLong("swap_day", date.toEpochDay()); putString("swap_key", key) }
    }

    /** "Rose", or "Friday · Emerald" on a special day. */
    fun title(ctx: Context): String {
        val e = Themes.label(Themes.active(ctx))
        val o = today(ctx)?.occasion ?: return e
        return L.t(o.en, o.ar) + " · " + e
    }

    /** Called with every alarm event: when the look has changed (at Fajr), the widgets are drawn again. */
    fun onTick(ctx: Context) {
        val now = Themes.signature(ctx)
        val file = sp(ctx)
        if (file.getString("shown", "") == now) return
        file.edit().putString("shown", now).apply()
        com.pdfreader.app.widget.WidgetTheme.refreshAll(ctx)
    }

    /** The morning note. It goes away by itself at the end of the day. */
    fun notifyToday(ctx: Context) {
        if (!enabled(ctx) || !morningNote(ctx)) return
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
                NotificationChannel(NOTE_CHANNEL, L.t("Theme of the day", "سمة اليوم"), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(ctx, NOTE_ID, SettingsActivity.linkTo(ctx, SettingsActivity.LOOK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, NOTE_CHANNEL)
            .setSmallIcon(R.drawable.ic_palette)
            .setColor(Themes.notifyColor(ctx)).setLargeIcon(Themes.badge(ctx))
            .setContentTitle(L.t("Today's look", "مظهر اليوم"))
            .setContentText(title(ctx))
            .setContentIntent(open).setAutoCancel(true).setSilent(true).setLocalOnly(true)
            .setTimeoutAfter(16 * 60 * 60 * 1000L)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try { nm.notify(NOTE_ID, n) } catch (_: SecurityException) {}
    }
}
