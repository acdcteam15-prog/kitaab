package com.pdfreader.app.data.backup

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * The azkar counts and favourites, the Rawatib ticks, Al-Kahf, and the prayer, azkar and sunnah settings, for the backup file.
 * Restoring only adds: a tick or a favourite is joined to what is on the phone, the higher count stays, and a setting that was
 * already chosen on this phone is never changed.
 */
internal object WorshipBackup {
    private val FILES = listOf("azkar2", "azkar_alerts", "sunnah", "kahf", "prayer", "tasbih", "daily_theme", "quran_ui")

    /** Bookkeeping of one phone, and sound files that exist only on it. */
    private val SKIP = setOf("pruned", "last_handled", "saved_filter", "saved_ringer", "silent_cleaned", "iqama_hidden", "iqama_alert_ch", "shown", "swap_day", "swap_key")

    /** Of the mushaf's settings only the plain ones: a reading, a font or a picture may not be on the other phone. */
    private val READER = setOf("auto_level", "auto_stop", "auto_volume", "ayahRep", "rangeRep", "sleepMin", "keep_on", "auto_hide", "turn_style", "page_size", "page_space", "page_mode")

    private fun skip(file: String, key: String, value: Any?) =
        key in SKIP || (file == "quran_ui" && key !in READER) || ((key == "adhan" || key == "adhan_fajr") && !(value as? String).orEmpty().startsWith("raw:"))

    private fun prefs(ctx: Context, file: String): SharedPreferences = ctx.applicationContext.getSharedPreferences(file, Context.MODE_PRIVATE)

    fun export(ctx: Context): JSONObject {
        com.pdfreader.app.quran.KahfProgress.tidy(ctx)
        com.pdfreader.app.azkar.AzkarStore(ctx)          // brings an old azkar file to today's numbering first
        val out = JSONObject()
        for (f in FILES) {
            val o = JSONObject()
            for ((k, v) in prefs(ctx, f).all) {
                if (skip(f, k, v)) continue
                when (v) {
                    is Boolean -> o.put(k, JSONObject().put("b", v))
                    is Int -> o.put(k, JSONObject().put("i", v))
                    is Long -> o.put(k, JSONObject().put("l", v))
                    is Float -> o.put(k, JSONObject().put("f", v.toDouble()))
                    is String -> o.put(k, JSONObject().put("s", v))
                    is Set<*> -> o.put(k, JSONObject().put("set", JSONArray(v.map { it.toString() })))
                }
            }
            out.put(f, o)
        }
        return out
    }

    /** Returns how many values were added. */
    fun restore(ctx: Context, root: JSONObject): Int {
        com.pdfreader.app.quran.KahfProgress.tidy(ctx)     // Al-Kahf in a backup of 1.57 or older is read the same way, below
        com.pdfreader.app.azkar.AzkarStore(ctx)
        var n = 0
        for (f in FILES) {
            val o = root.optJSONObject(f) ?: continue
            val sp = prefs(ctx, f)
            val here = sp.all
            val e = sp.edit()
            for (k in o.keys()) {
                val v = o.optJSONObject(k) ?: continue
                val old = here[k]
                when {
                    v.has("set") -> {
                        val a = v.getJSONArray("set")
                        val now = (old as? Set<*>)?.map { it.toString() }?.toSet() ?: emptySet()
                        val joined = now + (0 until a.length()).map { a.getString(it) }
                        if (joined.size > now.size) { e.putStringSet(k, joined); n++ }
                    }
                    f == "sunnah" && k.startsWith("r_") -> if (v.optBoolean("b") && old != true) { e.putBoolean(k, true); n++ }
                    (f == "azkar2" && k.startsWith("c_")) || (f == "tasbih" && k != "index") -> if (v.optInt("i") > ((old as? Int) ?: 0)) { e.putInt(k, v.getInt("i")); n++ }
                    old != null || skip(f, k, v.optString("s")) -> {}
                    v.has("b") -> { e.putBoolean(k, v.getBoolean("b")); n++ }
                    v.has("i") -> { e.putInt(k, v.getInt("i")); n++ }
                    v.has("l") -> { e.putLong(k, v.getLong("l")); n++ }
                    v.has("f") -> { e.putFloat(k, v.getDouble("f").toFloat()); n++ }
                    v.has("s") -> { e.putString(k, v.getString("s")); n++ }
                }
            }
            e.apply()
        }
        com.pdfreader.app.quran.KahfProgress.tidy(ctx)
        return n
    }
}
