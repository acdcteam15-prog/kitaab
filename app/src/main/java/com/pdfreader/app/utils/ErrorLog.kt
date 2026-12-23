package com.pdfreader.app.utils

import android.content.Context
import android.os.Build
import java.io.File

/** Keeps the last crashes on the phone, so they can be shared from Settings. Nothing is sent anywhere by itself. */
object ErrorLog {
    private const val MAX = 60_000
    private fun file(ctx: Context) = File(ctx.filesDir, "error-log.txt")

    /** Call once, first thing in the Application. The phone's own crash handling still runs afterwards. */
    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName
                val entry = "${java.time.LocalDateTime.now().withNano(0)} · Booky $version · Android ${Build.VERSION.RELEASE} · ${Build.MODEL}\n" +
                    "thread ${thread.name}\n${error.stackTraceToString().take(8_000)}\n\n"
                file(app).writeText((entry + read(app)).take(MAX))      // newest first
            }
            before?.uncaughtException(thread, error)
        }
    }

    fun read(ctx: Context): String = runCatching { file(ctx).readText() }.getOrDefault("")

    fun clear(ctx: Context) { file(ctx).delete() }
}
