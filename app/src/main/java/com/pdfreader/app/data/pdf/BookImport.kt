package com.pdfreader.app.data.pdf

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.pdfreader.app.ui.base.L
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.UUID

/** Brings a PDF into private storage, from the phone's file picker or from a public Google Drive link. */
object BookImport {

    class Staged(val file: File, val name: String)

    private fun newFile(ctx: Context) =
        File(File(ctx.filesDir, "pending_uploads").apply { mkdirs() }, UUID.randomUUID().toString() + ".pdf")

    /** Copies a picked or shared PDF (picker addresses can't be read again later). */
    fun fromUri(ctx: Context, uri: Uri): Staged {
        val file = newFile(ctx)
        try {
            val input = ctx.contentResolver.openInputStream(uri) ?: throw IOException(L.t("Couldn't open that file", "تعذّر فتح هذا الملف"))
            input.use { src -> FileOutputStream(file).use { out -> src.copyTo(out) } }
            if (!isPdf(file)) throw IOException(L.t("That isn't a PDF file", "هذا ليس ملف PDF"))
        } catch (e: Exception) { file.delete(); throw e }
        val raw = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "Untitled"
        return Staged(file, cleanBookName(raw))
    }

    /** Must really be a PDF: the header sits within the first KB. */
    private fun isPdf(file: File): Boolean {
        val head = ByteArray(1024)
        val n = file.inputStream().use { it.read(head) }
        return n > 0 && String(head, 0, n, Charsets.ISO_8859_1).contains("%PDF-")
    }

    // ── Google Drive links ───────────────────────────────────────────────────

    private val LINK = Regex("https?://(?:drive|docs)\\.google\\.com/[^\\s]*?(?:/d/|[?&]id=)([A-Za-z0-9_-]{20,})")

    /** The file id of the first Drive file link in [text] (a whole chat message is fine), or null. */
    fun driveId(text: String): String? = LINK.find(text)?.groupValues?.get(1)

    /**
     * Downloads a file that anyone with the link may open. No Google account is needed, so a guest can use it.
     * Throws with a readable message when the file is private or is not a PDF.
     */
    fun fromDriveLink(ctx: Context, fileId: String, onProgress: (Int) -> Unit = {}): Staged {
        val file = newFile(ctx)
        val conn = URL("https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 30_000; conn.readTimeout = 60_000
            val code = conn.responseCode
            if (code != 200) throw IOException(notAvailable())
            val total = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
            var done = 0L; var last = -1
            conn.inputStream.use { src ->
                FileOutputStream(file).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (Thread.interrupted()) throw InterruptedException()
                        val n = src.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else -1
                        if (pct != last) { last = pct; onProgress(pct) }
                    }
                }
            }
            if (total > 0 && done != total) throw IOException(L.t("The download stopped early. Try again.", "توقف التنزيل قبل اكتماله. حاول مرة أخرى."))
            if (!isPdf(file)) throw IOException(notAvailable())
            return Staged(file, cleanBookName(fileName(conn.getHeaderField("Content-Disposition")) ?: "Book"))
        } catch (e: Exception) { file.delete(); throw e } finally { conn.disconnect() }
    }

    private fun notAvailable() = L.t("Couldn't get this book. The link must be to a PDF that anyone with the link can open.",
        "تعذّر جلب هذا الكتاب. يجب أن يكون الرابط لملف PDF متاحًا لكل من لديه الرابط.")

    /** The name in a Content-Disposition header; the UTF-8 form first, so Arabic titles arrive whole. */
    fun fileName(header: String?): String? {
        if (header == null) return null
        Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(header)?.let { m ->
            runCatching { URLDecoder.decode(m.groupValues[1].trim().replace("+", "%2B"), "UTF-8") }.getOrNull()?.let { return it }
        }
        return Regex("filename=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(header)?.groupValues?.get(1)
    }
}
