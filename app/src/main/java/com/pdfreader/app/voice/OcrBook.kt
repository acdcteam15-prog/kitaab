package com.pdfreader.app.voice

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName

/** One page of OCR text. [n] counts from 1, like the page number printed by a PDF viewer. */
data class OcrPage(
    @SerializedName("n") val n: Int = 0,
    @SerializedName("body") val body: String? = null,
    @SerializedName("notes") val notes: String? = null,
    @SerializedName("conf") val conf: Float? = null
)

/** The text of a whole book as made by tools/ocr/ocr_book.py on the PC. */
data class OcrBook(
    @SerializedName("version") val version: Int = 1,
    @SerializedName("engine") val engine: String? = null,
    @SerializedName("pages") val pages: List<OcrPage>? = null
) {
    private val byNumber: Map<Int, OcrPage> by lazy { (pages ?: emptyList()).associateBy { it.n } }

    /** Page text by REAL page index (counts from 0), or null when this book has no text for it. */
    fun pageAt(index0: Int): OcrPage? = byNumber[index0 + 1]

    val pageCount: Int get() = pages?.size ?: 0

    companion object {
        private val gson = Gson()

        /** Parses the file; returns null when it is not a usable text file (empty, wrong shape, broken JSON). */
        fun parse(json: String): OcrBook? = try {
            val b = gson.fromJson(json, OcrBook::class.java)
            if (b != null && !b.pages.isNullOrEmpty() && b.pages.any { it.n > 0 && !it.body.isNullOrBlank() }) b else null
        } catch (e: Exception) { null }
    }
}
