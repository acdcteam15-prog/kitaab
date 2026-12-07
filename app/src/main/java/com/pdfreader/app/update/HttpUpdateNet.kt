package com.pdfreader.app.update

import com.pdfreader.app.ui.base.L

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads with plain HttpURLConnection and continues where it stopped (HTTP Range) after a lost connection, a pause or
 * an app restart: the bytes already received stay in "<name>.part". Redirects are followed by hand so the GitHub token is
 * never sent to another host (GitHub redirects downloads to a signed storage address that rejects it).
 */
class HttpUpdateNet(
    private val token: () -> String,
    /** Only tests talk to a local http server; the app itself never accepts a non-https address. */
    private val allowHttp: Boolean = false
) : UpdateNet {

    override fun download(url: String, target: File, cancel: CancelToken, onProgress: (done: Long) -> Unit) {
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        var retriedFromZero = false
        while (true) {
            cancel.check()
            val have = if (part.exists()) part.length() else 0L
            when (attempt(url, part, have, cancel, onProgress)) {
                Attempt.DONE -> {
                    if (target.exists()) target.delete()
                    if (!part.renameTo(target)) throw UpdateException(L.t("Could not save the downloaded update.", "تعذّر حفظ التحديث الذي تم تنزيله."))
                    return
                }
                Attempt.RESTART -> {
                    if (retriedFromZero) throw UpdateException(L.t("The server did not send the file correctly.", "لم يرسل الخادم الملف بشكل صحيح."))
                    retriedFromZero = true
                    part.delete()
                }
            }
        }
    }

    private enum class Attempt { DONE, RESTART }

    private fun attempt(url: String, part: File, have: Long, cancel: CancelToken, onProgress: (Long) -> Unit): Attempt {
        var current = url
        val startHost = URL(url).host
        var hops = 0
        while (true) {
            if (!(current.startsWith("https://") || (allowHttp && current.startsWith("http://")))) {
                throw UpdateException(L.t("The update address is not https.", "عنوان التحديث ليس https."))
            }
            val conn = URL(current).openConnection() as HttpURLConnection
            cancel.setHook { conn.disconnect() }
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.setRequestProperty("User-Agent", "Booky-Updater")
                conn.setRequestProperty("Accept", "application/octet-stream")
                // The file is sent as it is: a compressed answer would make the Range numbers meaningless.
                conn.setRequestProperty("Accept-Encoding", "identity")
                if (have > 0) conn.setRequestProperty("Range", "bytes=$have-")
                if (token().isNotEmpty() && URL(current).host == startHost) {
                    conn.setRequestProperty("Authorization", "Bearer ${token()}")
                }
                val code = try {
                    conn.responseCode
                } catch (e: IOException) {
                    cancel.check()
                    throw e
                }
                when {
                    code in listOf(301, 302, 303, 307, 308) -> {
                        val loc = conn.getHeaderField("Location") ?: throw UpdateException(L.t("Bad redirect from GitHub.", "إعادة توجيه غير صالحة من GitHub."))
                        if (++hops > 6) throw UpdateException(L.t("Too many redirects.", "إعادة توجيه كثيرة جدًا."))
                        current = URL(URL(current), loc).toString()
                    }
                    code == 416 -> {
                        // "Range not satisfiable": the part is already the whole file, or it is not from this file.
                        val total = conn.getHeaderField("Content-Range")?.substringAfter('/')?.trim()?.toLongOrNull()
                        if (have > 0 && total != null && total == have) {
                            onProgress(have)
                            return Attempt.DONE
                        }
                        return Attempt.RESTART
                    }
                    code == 200 || code == 206 -> {
                        val resumed = code == 206 && have > 0
                        if (resumed) {
                            val start = conn.getHeaderField("Content-Range")?.substringAfter("bytes ")?.substringBefore('-')?.trim()?.toLongOrNull()
                            if (start != have) return Attempt.RESTART
                        }
                        val total = when {
                            resumed -> conn.getHeaderField("Content-Range")?.substringAfter('/')?.trim()?.toLongOrNull() ?: -1L
                            else -> conn.contentLengthLong
                        }
                        var done = if (resumed) have else 0L
                        RandomAccessFile(part, "rw").use { raf ->
                            // 200 means the server ignored the Range: start over, never append to an old part.
                            if (!resumed) raf.setLength(0)
                            raf.seek(done)
                            conn.inputStream.use { input ->
                                val buf = ByteArray(64 * 1024)
                                var lastReport = 0L
                                while (true) {
                                    cancel.check()
                                    val n = try {
                                        input.read(buf)
                                    } catch (e: IOException) {
                                        cancel.check()
                                        throw e
                                    }
                                    if (n < 0) break
                                    raf.write(buf, 0, n)
                                    done += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastReport > 150) {
                                        lastReport = now
                                        onProgress(done)
                                    }
                                }
                            }
                        }
                        onProgress(done)
                        // Cut short: keep the part, the next try continues from it.
                        if (total >= 0 && done != total) throw IOException("The download stopped early ($done of $total bytes).")
                        return Attempt.DONE
                    }
                    code == 404 -> throw HttpStatusException(
                        code,
                        if (token().isEmpty()) L.t("No release found. If the repository is private, add a GitHub token below.", "لم يتم العثور على إصدار. إذا كان المستودع خاصًا فأضف رمز GitHub بالأسفل.")
                        else L.t("No release found (or the token cannot read this repository).", "لم يتم العثور على إصدار (أو أن الرمز لا يستطيع قراءة المستودع).")
                    )
                    code == 401 -> throw HttpStatusException(code, L.t("GitHub refused the token. Check it and try again.", "رفض GitHub الرمز. تحقق منه وأعد المحاولة."))
                    code == 403 || code == 429 -> throw HttpStatusException(code, L.t("GitHub is limiting requests right now. Try again in a while.", "يحدّ GitHub الطلبات حاليًا. أعد المحاولة بعد قليل."))
                    else -> throw HttpStatusException(code, L.t("GitHub answered with error $code.", "ردّ GitHub بالخطأ $code."))
                }
            } finally {
                cancel.setHook(null)
                conn.disconnect()
            }
        }
    }
}
