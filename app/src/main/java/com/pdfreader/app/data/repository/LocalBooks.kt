package com.pdfreader.app.data.repository

import android.content.Context
import androidx.room.withTransaction
import androidx.work.WorkManager
import com.pdfreader.app.data.local.AppDatabase
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.utils.PreferenceManager
import com.pdfreader.app.worker.UploadWorker
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Books of somebody who reads without a Google account. They live in the same folder as downloaded books, under an id
 * that starts with "local-". When the person connects Google Drive, each one is uploaded and takes its Drive id, and the
 * reading position, bookmarks, highlights and shelf move with it.
 */
object LocalBooks {
    const val PREFIX = "local-"

    /** The book on screen now: its id must not change under the reader. */
    @Volatile var openBookId: String? = null

    fun isLocal(bookId: String) = bookId.startsWith(PREFIX)

    /** A line for "delete the PDF" questions, because a local book has no copy anywhere else. */
    fun onlyCopyNote(bookId: String): String =
        if (isLocal(bookId)) "\n\n" + L.t("⚠ This PDF is only on this phone. Deleting it cannot be undone.", "⚠ هذا الملف على هذا الهاتف فقط، ولا يمكن استرجاعه بعد الحذف.") else ""

    private fun dir(ctx: Context) = File(ctx.getExternalFilesDir(null), "books").apply { mkdirs() }
    private fun marks(ctx: Context) = ctx.getSharedPreferences("local_books", Context.MODE_PRIVATE)

    /** Adds [file] (a private copy, which is consumed) to the library: on this phone for a guest, else through Drive. */
    fun add(ctx: Context, file: File, name: String, owner: String) {
        if (owner == PreferenceManager.GUEST) import(ctx, file, name, owner) else UploadWorker.enqueue(ctx, file, name, owner)
    }

    private fun import(ctx: Context, file: File, name: String, owner: String) {
        val id = PREFIX + UUID.randomUUID()
        val target = File(dir(ctx), "$id.pdf")
        if (!file.renameTo(target)) {
            file.copyTo(target, overwrite = true)
            if (target.length() != file.length()) { target.delete(); throw IOException("copy failed") }
            file.delete()
        }
        writeMeta(ctx, id, name, owner)
    }

    private fun writeMeta(ctx: Context, id: String, name: String, owner: String) =
        File(dir(ctx), "$id.json").writeText(JSONObject().put("id", id).put("name", name).put("owner", owner).put("thumbnailUrl", "").toString())

    private class Meta(val id: String, val name: String, val pdf: File)

    private fun of(ctx: Context, owner: String): List<Meta> =
        dir(ctx).listFiles { f -> f.name.startsWith(PREFIX) && f.extension == "json" }.orEmpty().mapNotNull { f ->
            runCatching { JSONObject(f.readText()) }.getOrNull()?.takeIf { it.optString("owner") == owner }?.let {
                Meta(it.getString("id"), it.getString("name"), File(dir(ctx), it.getString("id") + ".pdf"))
            }
        }.filter { it.pdf.exists() }

    /** The guest signed in: everything they had now belongs to [owner]. */
    suspend fun moveGuestTo(ctx: Context, owner: String) {
        val guest = PreferenceManager.GUEST
        val db = AppDatabase.getInstance(ctx)
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.progressDao().changeOwner(guest, owner, now)
            db.bookmarkDao().changeOwner(guest, owner)
            db.highlightDao().changeOwner(guest, owner)
            db.bookCategoryDao().changeOwner(guest, owner)
        }
        of(ctx, guest).forEach { writeMeta(ctx, it.id, it.name, owner) }
    }

    /** Queues every local book of a signed-in person that is not on Drive yet (also after a failed try). */
    fun uploadPending(ctx: Context, owner: String) {
        if (owner.isEmpty() || owner == PreferenceManager.GUEST) return
        of(ctx, owner).forEach { UploadWorker.enqueue(ctx, it.pdf, it.name, owner, localId = it.id) }
    }

    /** The Drive id of a local book that was uploaded but not switched over yet (it was open in the reader). */
    fun uploadedId(ctx: Context, localId: String): String? = marks(ctx).getString(localId, null)
    fun rememberUploaded(ctx: Context, localId: String, driveId: String) { marks(ctx).edit().putString(localId, driveId).commit() }

    /** Moves the reading data from the local id to the Drive id, then removes the local copy. */
    suspend fun adopt(ctx: Context, localId: String, driveId: String) {
        val db = AppDatabase.getInstance(ctx)
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.progressDao().changeBook(localId, driveId, now)
            db.bookmarkDao().changeBook(localId, driveId)
            db.highlightDao().changeBook(localId, driveId)
            db.bookCategoryDao().changeBook(localId, driveId)
        }
        val prefs = PreferenceManager(ctx)
        if (prefs.lastOpenedBookId == localId) prefs.lastOpenedBookId = driveId
        prefs.getBookZoom(localId).let { if (it > 0f) prefs.setBookZoom(driveId, it) }
        removeFiles(ctx, localId)
        marks(ctx).edit().remove(localId).apply()
    }

    private fun removeFiles(ctx: Context, id: String) {
        File(dir(ctx), "$id.json").delete()
        File(dir(ctx), "$id.pdf").delete()
        File(File(ctx.getExternalFilesDir(null), "thumbs"), "$id.png").delete()
    }

    /** The person deleted the book: a waiting upload of it is dropped too. */
    fun cancelUpload(ctx: Context, id: String) { WorkManager.getInstance(ctx).cancelUniqueWork("ul_$id") }
}
