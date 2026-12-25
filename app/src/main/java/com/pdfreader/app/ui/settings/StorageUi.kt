package com.pdfreader.app.ui.settings

import android.content.Context
import android.text.format.Formatter
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.pdfreader.app.quran.QuranAudio
import com.pdfreader.app.ui.base.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Settings → Storage: how much space the app uses (books, covers, guides, recitations, tafsir) and a way to clear each part. */
object StorageUi {

    private class Part(val title: String, val dir: File, val clear: (() -> Unit)?, val warn: String?)

    private fun size(f: File): Long =
        if (!f.exists()) 0L else if (f.isFile) f.length() else f.listFiles()?.sumOf { size(it) } ?: 0L

    private fun parts(ctx: Context): List<Part> {
        val ext = ctx.getExternalFilesDir(null)
        return listOf(
            Part(L.t("Books", "الكتب"), File(ext, "books"), { clearBooks(File(ext, "books")) },
                L.t("Downloaded PDFs will be removed from this phone (they stay on Drive and your progress is kept).", "ستُحذف ملفات PDF المنزّلة من هذا الهاتف (تبقى في Drive ويبقى تقدمك).") +
                    L.t(" Books that are only on this phone are kept.", " الكتب الموجودة على هذا الهاتف فقط لا تُحذف.")),
            Part(L.t("Covers", "الأغلفة"), File(ext, "thumbs"), { File(ext, "thumbs").deleteRecursively() }, null),
            Part(L.t("Guides", "الأدلة"), File(ctx.filesDir, "guides"), { File(ctx.filesDir, "guides").deleteRecursively() }, null),
            Part(L.t("Quran recitations", "التلاوات"), File(ctx.filesDir, "quran_audio"), { QuranAudio.clear(ctx) }, null),
            Part(L.t("Tafsir", "التفسير"), File(ctx.filesDir, "tafsir"), { File(ctx.filesDir, "tafsir").deleteRecursively() },
                L.t("Tafsir will have to be downloaded again.", "سيلزم تنزيل التفسير من جديد."))
        )
    }

    /** Downloaded books only: a book added without an account has no other copy. */
    private fun clearBooks(dir: File) {
        dir.listFiles()?.forEach { if (!com.pdfreader.app.data.repository.LocalBooks.isLocal(it.name)) it.deleteRecursively() }
    }

    /** One-line summary for the Settings row. */
    suspend fun total(ctx: Context): String = withContext(Dispatchers.IO) {
        Formatter.formatShortFileSize(ctx, parts(ctx).sumOf { size(it.dir) })
    }

    fun show(activity: AppCompatActivity, onChanged: () -> Unit = {}) {
        activity.lifecycleScope.launch {
            val list = parts(activity)
            val sizes = withContext(Dispatchers.IO) { list.map { size(it.dir) } }
            val labels = list.mapIndexed { i, p -> "${p.title}   ·   ${Formatter.formatShortFileSize(activity, sizes[i])}" }.toTypedArray()
            com.pdfreader.app.ui.base.SheetDialog.Builder(activity)
                .setTitle(L.t("Storage", "التخزين") + "  ·  " + Formatter.formatShortFileSize(activity, sizes.sum()))
                .setItems(labels) { _, i -> confirm(activity, list[i], onChanged) }
                .setNegativeButton(L.t("Close", "إغلاق"), null).show()
        }
    }

    private fun confirm(activity: AppCompatActivity, p: Part, onChanged: () -> Unit) {
        com.pdfreader.app.ui.base.SheetDialog.Builder(activity)
            .setTitle(L.t("Clear ${p.title}?", "مسح ${p.title}؟"))
            .setMessage(p.warn ?: L.t("This frees the space; it can be downloaded or created again when needed.", "يحرّر هذه المساحة، ويمكن تنزيله أو إنشاؤه من جديد عند الحاجة."))
            .setPositiveButton(L.t("Clear", "مسح")) { _, _ ->
                activity.lifecycleScope.launch {
                    withContext(Dispatchers.IO) { runCatching { p.clear?.invoke() } }
                    onChanged()
                    show(activity, onChanged)
                }
            }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }
}
