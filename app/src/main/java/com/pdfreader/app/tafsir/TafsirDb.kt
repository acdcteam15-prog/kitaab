package com.pdfreader.app.tafsir

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.pdfreader.app.quran.QuranData
import java.io.File

/**
 * The downloaded tafsir database, kept in the app's own private storage (never the phone's shared storage).
 * It is opened read-only and only after it was downloaded completely and its checksum matched, so a half file is never read.
 */
object TafsirDb {
    fun dir(ctx: Context) = File(ctx.filesDir, "tafsir").apply { mkdirs() }
    fun file(ctx: Context) = File(dir(ctx), "quran.db")
    fun part(ctx: Context) = File(dir(ctx), "quran.db.part")
    private fun okMark(ctx: Context) = File(dir(ctx), "quran.db.ok")

    /** True when the database is complete and was verified. */
    fun ready(ctx: Context): Boolean = file(ctx).exists() && okMark(ctx).exists()

    fun markVerified(ctx: Context) { okMark(ctx).writeText(TafsirSources.DB_SHA256) }

    fun delete(ctx: Context) {
        close()
        file(ctx).delete(); okMark(ctx).delete(); part(ctx).delete()
    }

    @Volatile private var db: SQLiteDatabase? = null

    private fun open(ctx: Context): SQLiteDatabase? {
        db?.let { if (it.isOpen) return it }
        synchronized(this) {
            db?.let { if (it.isOpen) return it }
            if (!ready(ctx)) return null
            return runCatching { SQLiteDatabase.openDatabase(file(ctx).path, null, SQLiteDatabase.OPEN_READONLY) }.getOrNull().also { db = it }
        }
    }

    fun close() { synchronized(this) { runCatching { db?.close() }; db = null } }

    /** Drops the stray footnote marks (¥) that the source text carries. */
    private fun clean(t: String) = t.replace("¥", "").replace(" .", ".").trim()

    /** The text of one source for ayah [g] (0-based global index); empty when there is none. Call off the main thread. */
    fun text(ctx: Context, src: TafsirSource, g: Int): String {
        if (src.builtIn) return QuranData.tafsir(ctx, g)
        val idx = QuranData.index(ctx)
        val sn = idx.surahOf(g).number; val an = idx.ayahOf(g)
        val d = open(ctx) ?: return ""
        // the names come from our own constant list, never from the user
        val sql = "SELECT ${src.column} FROM ${src.table} WHERE ${src.surahCol} = ? AND ${src.ayahCol} = ?"
        return runCatching {
            d.rawQuery(sql, arrayOf(sn.toString(), an.toString())).use { c ->
                val sb = StringBuilder()
                while (c.moveToNext()) { val t = c.getString(0); if (!t.isNullOrBlank()) { if (sb.isNotEmpty()) sb.append("\n\n"); sb.append(clean(t)) } }
                sb.toString()
            }
        }.getOrDefault("")
    }
}
