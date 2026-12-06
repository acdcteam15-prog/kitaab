package com.pdfreader.app.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class QuranIndexTest {

    private fun asset(name: String): File =
        listOf("src/main/assets/quran/$name", "app/src/main/assets/quran/$name").map(::File).first { it.exists() }

    private val idx = QuranIndex(asset("meta.txt").readLines())

    @Test fun structure() {
        assertEquals(114, idx.surahs.size)
        assertEquals(30, idx.juzStarts.size)
        assertEquals(240, idx.quarterStarts.size)
        assertEquals(604, idx.pageStarts.size)
        assertEquals(286, idx.surahs[1].ayahCount)
        assertEquals("البقرة", idx.surahs[1].name)
    }

    @Test fun positions() {
        val kursi = idx.global(2, 255)
        assertEquals(261, kursi)
        assertEquals(2, idx.surahOf(kursi).number)
        assertEquals(255, idx.ayahOf(kursi))
        assertEquals(3, idx.juzOf(kursi))
        assertEquals(42, idx.pageOf(kursi))
        assertEquals(1, idx.pageOf(0))
        assertEquals(604, idx.pageOf(QuranIndex.TOTAL - 1))
        assertEquals(30, idx.juzOf(QuranIndex.TOTAL - 1))
        assertEquals(114, idx.surahOf(QuranIndex.TOTAL - 1).number)
        assertTrue(idx.isSajda(idx.global(7, 206)))
        assertFalse(idx.isSajda(idx.global(7, 205)))
    }

    @Test fun references() {
        assertEquals(idx.global(2, 255), idx.parseReference("2:255"))
        assertEquals(idx.global(2, 255), idx.parseReference("٢:٢٥٥"))
        assertEquals(idx.global(2, 255), idx.parseReference("البقرة 255"))
        assertEquals(idx.global(2, 255), idx.parseReference("سورة البقره ٢٥٥"))
        assertEquals(idx.global(36, 1), idx.parseReference("يس"))
        assertEquals(idx.global(18, 1), idx.parseReference("كهف"))
        assertEquals(idx.pageStarts[49], idx.parseReference("صفحة 50"))
        assertNull(idx.parseReference("2:300"))
        assertNull(idx.parseReference("كلام"))
    }

    @Test fun searchFindsAyatWithoutDiacritics() {
        val lines = asset("search.txt").readLines()
        assertEquals(QuranIndex.TOTAL, lines.size)
        val r = ArabicText.search(lines, "الحي القيوم")
        assertTrue(r.contains(idx.global(2, 255)))
        assertTrue(r.contains(idx.global(3, 2)))
        assertTrue(ArabicText.search(lines, "الصَّلاةَ").contains(idx.global(2, 3)))
        assertTrue(ArabicText.search(lines, "يؤمنون بالغيب").contains(idx.global(2, 3)))
    }

    @Test fun textAssetsHaveEveryAyah() {
        val q = asset("quran.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(QuranIndex.TOTAL, q.size)
        assertTrue(q[idx.global(2, 1)].startsWith("الٓمٓ"))
        val t = asset("muyassar.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(QuranIndex.TOTAL, t.size)
        assertEquals(114, asset("intro.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.size)
    }

    @Test fun highlightMarksTheMatchedWords() {
        val q = asset("quran.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        val sl = asset("search.txt").readLines()
        val g = idx.global(2, 255)
        val r = ArabicText.highlight(q[g], sl[g], "الحي القيوم")
        assertEquals(2, r.size)
        assertTrue(r.all { q[g].substring(it.first, it.last + 1).startsWith("ٱل") })
        val g3 = idx.global(2, 3)
        assertTrue(ArabicText.highlight(q[g3], sl[g3], "الصلاة").isNotEmpty())   // Uthmani spells it with a small waw
        // every search hit gets at least one coloured word
        var missing = 0
        for (h in ArabicText.search(sl, "من")) if (ArabicText.highlight(q[h], sl[h], "من").isEmpty()) missing++
        assertEquals(0, missing)
    }

    @Test fun digits() {
        assertEquals("٢٥٥", QuranIndex.toArabicDigits(255))
        assertEquals("12", QuranIndex.toLatinDigits("١٢"))
    }
}
