package com.pdfreader.app.quran

import android.content.Context
import com.google.gson.Gson
import java.io.File

/**
 * Keeps [QuranState] in the app's private storage (filesDir/quran/state.json, written atomically) and tells
 * [QuranSync] to push after each change. One shared instance per process.
 */
class QuranStore private constructor(private val ctx: Context) {

    private val gson = Gson()
    private val file = File(ctx.filesDir, "quran/state.json")
    @Volatile var state: QuranState = load(); private set

    private fun load(): QuranState = runCatching {
        if (file.exists()) gson.fromJson(file.readText(Charsets.UTF_8), QuranState::class.java) else null
    }.getOrNull()?.sanitized() ?: QuranState()

    /** Gson can leave maps null when a field is missing in an old file. */
    @Suppress("SENSELESS_COMPARISON")
    private fun QuranState.sanitized(): QuranState = apply {
        if (bookmarks == null) bookmarks = HashMap()
        if (notes == null) notes = HashMap()
        if (wird == null) wird = HashMap()
        if (khitmas == null) khitmas = ArrayList()
        if (readSecs == null) readSecs = HashMap()
        if (reciter == null) reciter = ""
        lastG = lastG.coerceIn(0, QuranIndex.TOTAL - 1)
    }

    fun toJson(): String = synchronized(this) { gson.toJson(state) }

    fun parse(json: String?): QuranState? =
        runCatching { json?.let { gson.fromJson(it, QuranState::class.java)?.sanitized() } }.getOrNull()

    /** Changes the state, saves it and schedules a cloud push. */
    fun edit(push: Boolean = true, block: (QuranState) -> Unit) {
        synchronized(this) { block(state); write() }
        tellWidgets()
        if (push) QuranSync.schedulePush(ctx)
    }

    /** Puts in what came from the cloud (merged, never overwritten). Returns true when something changed. */
    fun mergeRemote(remote: QuranState): Boolean = synchronized(this) {
        val merged = QuranState.merge(state, remote).sanitized()
        val changed = merged != state
        state = merged
        if (changed) write()
        if (changed) tellWidgets()
        changed
    }

    /** One file per person, so that two people who take turns on a phone never mix their Quran position and notes. */
    private fun parked(person: String) = File(file.parentFile,
        "state_" + java.security.MessageDigest.getInstance("SHA-256").digest(person.lowercase().toByteArray()).take(8).joinToString("") { "%02x".format(java.util.Locale.ROOT, it.toInt() and 0xFF) } + ".json")

    /** [person] signs out: their Quran data is put aside and the next person starts empty. */
    fun park(person: String) {
        QuranSync.cancelPending()
        synchronized(this) {
            file.parentFile?.mkdirs()
            parked(person).writeText(gson.toJson(state), Charsets.UTF_8)
            state = QuranState(); write()
        }
        tellWidgets()
    }

    /** Both redraw only when what they show has changed. */
    private fun tellWidgets() { QuranMarkWidget.refresh(ctx); com.pdfreader.app.widget.SavedAyatWidget.changed(ctx) }

    /** [person] is back on this phone: take what was put aside. */
    fun unpark(person: String) {
        val f = parked(person)
        if (!f.exists()) return
        parse(f.readText(Charsets.UTF_8))?.let { mergeRemote(it) }
        f.delete()
    }

    private fun write() {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "state.json.tmp")
        tmp.writeText(gson.toJson(state), Charsets.UTF_8)
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    companion object {
        @Volatile private var inst: QuranStore? = null
        fun get(ctx: Context): QuranStore = inst ?: synchronized(this) {
            inst ?: QuranStore(ctx.applicationContext).also { inst = it }
        }
        fun today(): Long = java.time.LocalDate.now().toEpochDay()
    }
}
