package com.pdfreader.app.voice

import android.content.Context
import com.pdfreader.app.data.sync.DriveStore
import java.io.File

/**
 * The OCR text of books, kept on the phone in files/ocr/<bookId>.json.
 * It comes either from Drive (next to the PDF, named "<book>.ocr.json") or from a file the user picks.
 */
class OcrTextStore(private val context: Context) {

    private val dir: File get() = File(context.filesDir, "ocr").apply { mkdirs() }

    private fun fileFor(bookId: String) = File(dir, bookId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    fun has(bookId: String): Boolean = bookId.isNotEmpty() && fileFor(bookId).exists()

    fun load(bookId: String): OcrBook? {
        if (bookId.isEmpty()) return null
        val f = fileFor(bookId)
        if (!f.exists()) return null
        return OcrBook.parse(f.readText(Charsets.UTF_8))
    }

    /** Checks the text first, then keeps it. Returns the book, or null (and keeps nothing) when it is not usable. */
    fun save(bookId: String, json: String): OcrBook? {
        if (bookId.isEmpty()) return null
        val book = OcrBook.parse(json) ?: return null
        val tmp = File(dir, "tmp_" + fileFor(bookId).name)
        tmp.writeText(json, Charsets.UTF_8)
        if (!tmp.renameTo(fileFor(bookId))) { fileFor(bookId).delete(); tmp.renameTo(fileFor(bookId)) }
        return book
    }

    fun delete(bookId: String) { fileFor(bookId).delete() }

    /** Looks for "<bookName>.ocr.json" in the user's Drive folder. Blocking: call from a background thread. */
    fun fetchFromDrive(ownerName: String, bookName: String, bookId: String): OcrBook? {
        val store = DriveStore(context)
        val drive = store.driveService() ?: return null
        val folderId = store.ensureUserFolder(drive, ownerName)
        val wanted = bookName.removeSuffix(".pdf") + ".ocr.json"
        val files = drive.files().list()
            .setQ("name = '${store.esc(wanted)}' and '$folderId' in parents and trashed = false")
            .setFields("files(id)").setSpaces("drive").execute().files
        val id = files?.firstOrNull()?.id ?: return null
        return save(bookId, store.download(drive, id))
    }
}
