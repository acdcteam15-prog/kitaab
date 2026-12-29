package com.pdfreader.app.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.L
import java.time.LocalDate

/** The counts of the tasbih widget: each dhikr has its own, and they start again every day. The total of all days is kept too. */
internal class TasbihStore(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("tasbih", Context.MODE_PRIVATE)
    private fun key(i: Int) = "c_${LocalDate.now()}_$i"

    var index: Int
        get() = sp.getInt("index", 0).coerceIn(0, ALL.lastIndex)
        private set(v) = sp.edit().putInt("index", v).apply()

    fun count(i: Int = index): Int = sp.getInt(key(i), 0)
    fun ever(i: Int = index): Int = sp.getInt("all_$i", 0)

    fun add() {
        val i = index
        val e = sp.edit()
        val today = LocalDate.now().toString()
        for (k in sp.all.keys) if (k.startsWith("c_") && !k.startsWith("c_$today")) e.remove(k)
        e.putInt(key(i), count(i) + 1).putInt("all_$i", ever(i) + 1).apply()
    }

    fun next() { index = (index + 1) % ALL.size }

    /** Today's count of this dhikr goes back to zero; the total of all days stays. */
    fun reset() { sp.edit().remove(key(index)).apply() }

    /** [round]: after how many the bar is full and starts again. */
    class Dhikr(val text: String, val round: Int)

    companion object {
        val ALL = listOf(
            Dhikr("سبحان الله", 33), Dhikr("الحمد لله", 33), Dhikr("الله أكبر", 33), Dhikr("لا إله إلا الله", 100),
            Dhikr("أستغفر الله", 100), Dhikr("سبحان الله وبحمده", 100), Dhikr("اللهم صلِّ على محمد", 100)
        )
    }
}

/** Small: a tasbih. A tap anywhere counts, a tap on the name goes to the next dhikr. */
class TasbihWidget : BookyWidget() {
    override val face: WidgetFace get() = TasbihWidget

    internal companion object : WidgetFace(TasbihWidget::class.java, 150, 150) {
        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val st = TasbihStore(ctx)
            val d = TasbihStore.ALL[st.index]
            val n = st.count(); val rounds = n / d.round
            val v = RemoteViews(ctx.packageName, R.layout.widget_tasbih)
            WidgetText.set(ctx, v, R.id.wtName, d.text, box.w - 20)
            WidgetText.number(ctx, v, R.id.wtCount, "$n")
            // the ring fills with every round of the dhikr
            val look = WidgetTheme.look(ctx)
            val words = WidgetText.height(ctx, R.id.wtName) + 4 + if (box.h >= 100) WidgetText.height(ctx, R.id.wtTotal) + 4 else 0
            v.setImageViewBitmap(R.id.wtRing, WidgetPictures.rings(ctx, minOf(box.w, box.h - words) - 20, 6f, look,
                floatArrayOf(if (n > 0 && n % d.round == 0) 1f else (n % d.round) / d.round.toFloat())))
            WidgetText.set(ctx, v, R.id.wtTotal, if (rounds > 0) "✓ $rounds × ${d.round}" else L.t("of ${d.round}", "من ${d.round}"))
            WidgetText.set(ctx, v, R.id.wtReset, L.t("Reset", "تصفير"))
            v.show(R.id.wtReset, n > 0 && box.h >= 100); v.show(R.id.wtTotal, box.h >= 100)
            v.setOnClickPendingIntent(R.id.wtRoot, WidgetKit.tap(ctx, 7530, TasbihReceiver::class.java, TasbihReceiver.COUNT))
            v.setOnClickPendingIntent(R.id.wtName, WidgetKit.tap(ctx, 7531, TasbihReceiver::class.java, TasbihReceiver.NEXT))
            v.setOnClickPendingIntent(R.id.wtReset, WidgetKit.tap(ctx, 7532, TasbihReceiver::class.java, TasbihReceiver.RESET))
            return WidgetTheme.finish(ctx, box, v, look, primary = intArrayOf(R.id.wtCount),
                secondary = intArrayOf(R.id.wtTotal, R.id.wtReset), accent = intArrayOf(R.id.wtName))
        }
    }
}

/** The taps on [TasbihWidget]. The count is saved at once; quick taps are drawn together. */
class TasbihReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val st = TasbihStore(ctx)
        when (intent.action) { COUNT -> st.add(); NEXT -> st.next(); RESET -> st.reset(); else -> return }
        TasbihWidget.refresh(ctx)
        val pending = goAsync()
        WidgetKit.whenDrawn { pending.finish() }
    }

    companion object {
        const val COUNT = "com.pdfreader.app.widget.TASBIH_COUNT"
        const val NEXT = "com.pdfreader.app.widget.TASBIH_NEXT"
        const val RESET = "com.pdfreader.app.widget.TASBIH_RESET"
    }
}
