package com.pdfreader.app.widget

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import android.widget.Toast
import com.pdfreader.app.R
import com.pdfreader.app.azkar.SunnahActivity
import com.pdfreader.app.azkar.SunnahStore
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.ui.base.L
import java.time.LocalDate

/**
 * Wide widget (4x1) for the Rawatib rak'ahs (twelve, and eight on Friday): the groups are tick pills (a tap ticks or unticks the group right on the
 * home screen, no app opened), with today's rak'ahs and a bar, the day streak, and seven dots for the last seven days.
 * When all are done the pills give way to the reward, the streak and the week; "Edit" brings the pills back to undo a tick.
 * The header opens the Sunnah page. Ticks live in [SunnahStore], so the page and the widget always agree.
 */
class SunnahWidget : BookyWidget() {
    override val face: WidgetFace get() = SunnahWidget

    internal companion object : WidgetFace(SunnahWidget::class.java, 330, 92) {
        /** "Edit" was tapped on a finished day: the pills are shown again until a tick changes or a minute has passed. */
        private const val EDIT_FOR = 60_000L
        @Volatile private var editUntil = 0L
        /** See [EDIT_FOR]. */
        internal var editing: Boolean
            get() = android.os.SystemClock.elapsedRealtime() < editUntil
            set(v) { editUntil = if (v) android.os.SystemClock.elapsedRealtime() + EDIT_FOR else 0L }

        internal const val REWARD_EN = "“Allah builds for him a house in Paradise”"
        internal const val REWARD_AR = "«بنى الله له بيتًا في الجنة»"

        /** Friday has eight rak'ahs, so the hadith of the twelve is not shown then. */
        internal const val FRIDAY_EN = "All done, may Allah accept it"
        internal const val FRIDAY_AR = "أتممتها، تقبّل الله منك"

        internal fun streakText(n: Int): String {
            val a = PrayerUi.ar(n.toString())
            return when {
                n <= 1 -> L.t("All done today", "أتممت رواتب اليوم")
                n == 2 -> L.t("🔥 2 days in a row", "🔥 يومان متتاليان")
                n in 3..10 -> L.t("🔥 $n days in a row", "🔥 $a أيام متتالية")
                else -> L.t("🔥 $n days in a row", "🔥 $a يومًا متتاليًا")
            }
        }

        internal fun editIntent(ctx: Context): PendingIntent =
            PendingIntent.getBroadcast(ctx, 7510, Intent(ctx, SunnahTickReceiver::class.java).setAction(SunnahTickReceiver.EDIT),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        /** Redraws the wide widget and the slim one. */
        override fun refresh(context: Context) { super.refresh(context); SunnahMiniWidget.refresh(context) }

        /** Short names for the pills: "قبل الفجر ٢", "Before Fajr 2". */
        internal fun shortName(id: String, rakaat: Int, friday: Boolean = false): String {
            val n = PrayerUi.ar(rakaat.toString())
            return when (id) {
                "fajr2" -> L.t("Before Fajr $n", "قبل الفجر $n")
                "dhuhr4" -> L.t("Before Dhuhr $n", "قبل الظهر $n")
                "dhuhr2" -> if (friday) L.t("After Jumu'ah $n", "بعد الجمعة $n") else L.t("After Dhuhr $n", "بعد الظهر $n")
                "maghrib2" -> L.t("After Maghrib $n", "بعد المغرب $n")
                else -> L.t("After Isha $n", "بعد العشاء $n")
            }
        }

        internal fun tickIntent(ctx: Context, index: Int, id: String): PendingIntent =
            PendingIntent.getBroadcast(ctx, 7500 + index,
                Intent(ctx, SunnahTickReceiver::class.java).setAction(SunnahTickReceiver.ACTION).putExtra(SunnahTickReceiver.EXTRA_ID, id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        /** The groups of the day as pills: a tap ticks or unticks one. Friday has four, so the fifth pill leaves its room to the others. */
        internal fun pills(ctx: Context, v: RemoteViews, st: SunnahStore, look: WidgetLook, cells: IntArray, names: IntArray, marks: IntArray) {
            val today = LocalDate.now()
            val groups = st.units(today)
            for (i in cells.indices) {
                val u = groups.getOrNull(i)
                v.show(cells[i], u != null)
                if (u == null) continue
                val on = st.ticked(today, u.id)
                WidgetText.set(ctx, v, names[i], shortName(u.id, u.rakaat, groups.size < 5))
                WidgetText.set(ctx, v, marks[i], if (on) "✓" else if (st.open(today, u)) "○" else "🔒")
                val ink = WidgetTheme.pill(v, cells[i], on, look)
                WidgetText.ink(v, names[i], ink ?: look.secondary); WidgetText.ink(v, marks[i], ink ?: look.primary)
                v.setOnClickPendingIntent(cells[i], tickIntent(ctx, i, u.id))
            }
        }

        /** Seven days, the oldest on the right in Arabic (like the page): all = full, some = half, none = faint. */
        internal fun week(v: RemoteViews, st: SunnahStore, look: WidgetLook, dots: IntArray) {
            val today = LocalDate.now()
            for ((k, id) in dots.withIndex()) {
                val d = today.minusDays((6 - k).toLong()); val r = st.rakaat(d)
                v.setInt(id, "setColorFilter", when { r >= st.goal(d) -> look.accent; r > 0 -> ColorUtils.setAlphaComponent(look.accent, 0x80); else -> look.divider })
            }
        }

        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val st = SunnahStore(ctx)
            val today = LocalDate.now()
            val look = WidgetTheme.look(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_sunnah)
            val n = st.rakaat(today); val goal = st.goal(today)
            WidgetText.set(ctx, v, R.id.wsuTitle, L.t("Rawatib sunnah", "السنن الرواتب"))
            WidgetText.set(ctx, v, R.id.wsuCount, if (n >= goal) L.t("All done ✓", "أتممتها كلها ✓") else L.t("$n of $goal rak'ahs", "$n من $goal ${if (goal <= 10) "ركعات" else "ركعة"}"))
            v.setProgressBar(R.id.wsuBar, goal, n, false)
            val streak = st.streak()
            if (streak > 0) { v.setViewVisibility(R.id.wsuStreak, android.view.View.VISIBLE); WidgetText.set(ctx, v, R.id.wsuStreak, "🔥 " + PrayerUi.ar(streak.toString())) }
            else v.setViewVisibility(R.id.wsuStreak, android.view.View.GONE)

            week(v, st, look, intArrayOf(R.id.wsd0, R.id.wsd1, R.id.wsd2, R.id.wsd3, R.id.wsd4, R.id.wsd5, R.id.wsd6))
            // little height: only the pills
            v.show(R.id.wsuHead, box.h >= 66); v.show(R.id.wsuBar, box.h >= 66)
            v.show(R.id.wsuCount, box.w >= 250)

            val finished = n >= goal && !editing
            v.setViewVisibility(R.id.wsuPills, if (finished) android.view.View.GONE else android.view.View.VISIBLE)
            v.setViewVisibility(R.id.wsuDone, if (finished) android.view.View.VISIBLE else android.view.View.GONE)
            WidgetText.set(ctx, v, R.id.wsuReward, if (goal >= 12) L.t(REWARD_EN, REWARD_AR) else L.t(FRIDAY_EN, FRIDAY_AR))
            WidgetText.set(ctx, v, R.id.wsuSource, if (goal >= 12) L.t("Narrated by Muslim", "رواه مسلم") else L.t("Rawatib of Friday", "رواتب يوم الجمعة"))
            WidgetText.set(ctx, v, R.id.wsuEdit, L.t("Edit", "تعديل"))
            v.setOnClickPendingIntent(R.id.wsuEdit, editIntent(ctx))

            pills(ctx, v, st, look, intArrayOf(R.id.wsuc1, R.id.wsuc2, R.id.wsuc3, R.id.wsuc4, R.id.wsuc5),
                intArrayOf(R.id.wsu1, R.id.wsu2, R.id.wsu3, R.id.wsu4, R.id.wsu5), intArrayOf(R.id.wsu1m, R.id.wsu2m, R.id.wsu3m, R.id.wsu4m, R.id.wsu5m))
            v.setOnClickPendingIntent(R.id.wsuRoot, WidgetKit.open(ctx, 13, Intent(ctx, SunnahActivity::class.java)))
            return WidgetTheme.finish(ctx, box, v, look, primary = intArrayOf(R.id.wsuReward), secondary = intArrayOf(R.id.wsuCount, R.id.wsuSource), accent = intArrayOf(R.id.wsuTitle, R.id.wsuStreak, R.id.wsuEdit), progress = intArrayOf(R.id.wsuBar))
        }
    }
}

/** Slim widget (4x1): only the five tick pills of [SunnahWidget], for a home screen with little room. */
class SunnahMiniWidget : BookyWidget() {
    override val face: WidgetFace get() = SunnahMiniWidget

    internal companion object : WidgetFace(SunnahMiniWidget::class.java, 330, 66) {
        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val st = SunnahStore(ctx)
            val today = LocalDate.now()
            val look = WidgetTheme.look(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_sunnah_mini)
            val finished = st.full(today) && !SunnahWidget.editing
            v.setViewVisibility(R.id.wsmPills, if (finished) android.view.View.GONE else android.view.View.VISIBLE)
            v.setViewVisibility(R.id.wsmDone, if (finished) android.view.View.VISIBLE else android.view.View.GONE)
            WidgetText.set(ctx, v, R.id.wsmReward, if (st.goal(today) >= 12) L.t(SunnahWidget.REWARD_EN, SunnahWidget.REWARD_AR) else L.t(SunnahWidget.FRIDAY_EN, SunnahWidget.FRIDAY_AR))
            WidgetText.set(ctx, v, R.id.wsmStreak, SunnahWidget.streakText(st.streak()))
            WidgetText.set(ctx, v, R.id.wsmEdit, L.t("Edit", "تعديل"))
            v.setOnClickPendingIntent(R.id.wsmEdit, SunnahWidget.editIntent(ctx))
            SunnahWidget.week(v, st, look, intArrayOf(R.id.wsmd0, R.id.wsmd1, R.id.wsmd2, R.id.wsmd3, R.id.wsmd4, R.id.wsmd5, R.id.wsmd6))
            SunnahWidget.pills(ctx, v, st, look, intArrayOf(R.id.wsmc1, R.id.wsmc2, R.id.wsmc3, R.id.wsmc4, R.id.wsmc5),
                intArrayOf(R.id.wsm1, R.id.wsm2, R.id.wsm3, R.id.wsm4, R.id.wsm5), intArrayOf(R.id.wsm1m, R.id.wsm2m, R.id.wsm3m, R.id.wsm4m, R.id.wsm5m))
            v.setOnClickPendingIntent(R.id.wsmRoot, WidgetKit.open(ctx, 14, Intent(ctx, SunnahActivity::class.java)))
            return WidgetTheme.finish(ctx, box, v, look, primary = intArrayOf(R.id.wsmReward), secondary = intArrayOf(R.id.wsmStreak), accent = intArrayOf(R.id.wsmEdit))
        }
    }
}

/** A tap on one pill of [SunnahWidget]: ticks or unticks that group for today and redraws the widget. */
class SunnahTickReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        if (intent.action == EDIT) SunnahWidget.editing = true
        else {
            val id = intent.getStringExtra(EXTRA_ID) ?: return
            val st = SunnahStore(app)
            val today = LocalDate.now()
            val unit = st.units(today).firstOrNull { it.id == id }      // none: an old pill from another day
            if (unit != null) {
                SunnahWidget.editing = false
                if (!st.setTicked(today, id, !st.ticked(today, id))) {
                    val time = st.clock(today, unit)
                    Toast.makeText(app, L.t("It opens at $time", "تُفتح الساعة $time"), Toast.LENGTH_SHORT).show()
                }
            }
        }
        SunnahWidget.refresh(app)
        val pending = goAsync()
        WidgetKit.whenDrawn { pending.finish() }
    }

    companion object {
        const val ACTION = "com.pdfreader.app.widget.SUNNAH_TICK"
        const val EDIT = "com.pdfreader.app.widget.SUNNAH_EDIT"
        const val EXTRA_ID = "unit"
    }
}
