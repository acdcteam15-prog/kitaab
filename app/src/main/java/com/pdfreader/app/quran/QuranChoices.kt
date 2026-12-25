package com.pdfreader.app.quran

import android.app.Activity
import android.content.Context
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.SheetDialog

/** Where a surah was revealed: its name and its icon. */
internal object QuranOrigin {
    fun name(meccan: Boolean): String = if (meccan) L.t("Meccan", "مكية") else L.t("Medinan", "مدنية")
    fun icon(meccan: Boolean): Int = if (meccan) R.drawable.ic_s_kaaba else R.drawable.ic_s_minaret
}

/** The reading (qira'a) and the reciter, chosen on the Quran page and in Settings. The mushaf applies them when it opens. */
internal object QuranChoices {
    private fun ui(ctx: Context) = ctx.getSharedPreferences("quran_ui", Context.MODE_PRIVATE)
    private fun readingId(ctx: Context) = ui(ctx).getString("reading", Readings.HAFS) ?: Readings.HAFS

    fun readingName(ctx: Context): String = Readings.byId(readingId(ctx)).name

    /** The reciters that exist for the chosen reading, other than Hafs. */
    private fun forReading(ctx: Context) = ReadingReciters.forReading(readingId(ctx))

    private fun chosen(ctx: Context): ReadingReciter? {
        val list = forReading(ctx)
        return list.firstOrNull { it.id == ui(ctx).getString("rr_${readingId(ctx)}", null) } ?: list.firstOrNull()
    }

    /** What the player needs to play the chosen reading, or null when it cannot start by itself (no recording, or its timings are not on the phone). */
    fun audioReciter(ctx: Context): String? {
        if (Readings.isHafs(readingId(ctx))) return QuranStore.get(ctx).state.reciter
        return chosen(ctx)?.takeIf { ReadingAudio.hasTimings(ctx, it) }?.planId
    }

    fun reciterName(ctx: Context): String {
        if (Readings.isHafs(readingId(ctx))) return Reciters.byId(QuranStore.get(ctx).state.reciter).name
        return chosen(ctx)?.name ?: L.t("No audio for this reading", "لا صوت لهذه القراءة")
    }

    fun pickReading(a: Activity, done: () -> Unit) {
        val names = Readings.all.map { r ->
            r.name + if (r.id != Readings.HAFS && ReadingReciters.forReading(r.id).isEmpty()) L.t("  (text only, no audio)", "  (نص بلا صوت)") else ""
        }.toTypedArray()
        SheetDialog.Builder(a).setTitle(L.t("Choose the reading", "اختر القراءة"))
            .setSingleChoiceItems(names, Readings.all.indexOfFirst { it.id == readingId(a) }.coerceAtLeast(0)) { d, i ->
                ui(a).edit().putString("reading", Readings.all[i].id).apply()
                d.dismiss(); done()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    fun pickReciter(a: Activity, done: () -> Unit) {
        val b = SheetDialog.Builder(a).setTitle(L.t("Choose the reciter", "اختر القارئ"))
        if (Readings.isHafs(readingId(a))) {
            val store = QuranStore.get(a)
            b.setSingleChoiceItems(Reciters.all.map { it.name }.toTypedArray(), Reciters.all.indexOf(Reciters.byId(store.state.reciter))) { d, i ->
                store.edit { it.reciter = Reciters.all[i].id; it.reciterAt = System.currentTimeMillis() }
                d.dismiss(); done()
            }
        } else {
            val list = forReading(a)
            if (list.isEmpty()) {
                b.setMessage(L.t("There is no recording of this reading yet; its text can be read.", "لا يوجد تسجيل لهذه القراءة بعد، ونصها متاح للقراءة."))
            } else b.setSingleChoiceItems(list.map { it.name }.toTypedArray(), list.indexOfFirst { it.name == reciterName(a) }) { d, i ->
                ui(a).edit().putString("rr_${readingId(a)}", list[i].id).apply()
                d.dismiss(); done()
            }
        }
        b.setNegativeButton(L.t("Close", "إغلاق"), null).show()
    }
}
