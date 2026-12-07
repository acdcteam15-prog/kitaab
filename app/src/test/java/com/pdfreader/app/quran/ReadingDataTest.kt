package com.pdfreader.app.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReadingDataTest {

    private fun asset(name: String): File =
        listOf("src/main/assets/quran/$name", "app/src/main/assets/quran/$name").map(::File).first { it.exists() }

    private fun load(id: String): ReadingData {
        fun lines(n: String) = asset("readings/$n").readLines()
        return ReadingData(Readings.byId(id), lines("$id.txt").filter { it.isNotEmpty() }, lines("$id.meta"), lines("$id.pg").filter { it.isNotEmpty() })
    }

    private val ids = listOf("warsh", "qalun", "duri", "shubah")

    @Test fun everyReadingLoadsWithSixHundredFourPagesOfFifteenRows() {
        for (id in ids) {
            val r = load(id)
            assertEquals(604, r.layout.pages.size)
            for ((p, rows) in r.layout.pages.withIndex()) assertEquals("$id page ${p + 1}", if (p < 2) 8 else 15, rows.size)
        }
    }

    @Test fun ayahCountsMatchTheirCountingSystems() {
        assertEquals(6215, load("warsh").total)      // 6214 ayat + the unnumbered basmala of Al-Fatiha
        assertEquals(6215, load("qalun").total)
        assertEquals(6218, load("duri").total)
        assertEquals(6236, load("shubah").total)
        assertTrue(load("warsh").unnumberedBasmala)
        assertTrue(!load("shubah").unnumberedBasmala)
    }

    @Test fun everyWordIsDrawnOnceInOrderAndEveryAyahHasItsRing() {
        for (id in ids) {
            val r = load(id)
            val seen = IntArray(r.total); val rings = IntArray(r.total)
            for (rows in r.layout.pages) for (row in rows) if (row is MushafLayout.Row.Text) for (it in row.items) when (it.kind) {
                MushafLayout.Item.WORDS -> { assertEquals("$id words of entry ${it.g} in order", seen[it.g], it.from); seen[it.g] = it.to + 1 }
                MushafLayout.Item.END -> rings[it.g]++
            }
            for (g in 0 until r.total) {
                assertEquals("$id entry $g shows all its words", r.ayat[g].split(' ').size, seen[g])
                val numbered = !(g == 0 && r.unnumberedBasmala)
                assertEquals("$id entry $g ring", if (numbered) 1 else 0, rings[g])
            }
        }
    }

    @Test fun numbersAndHafsMappingRoundTrip() {
        val hafs = QuranIndex(asset("meta.txt").readLines())
        for (id in ids) {
            val r = load(id)
            // Al-Fatiha, Al-Baqarah and the last surah keep their numbers
            assertEquals(1, r.surahOf(0)); assertEquals(114, r.surahOf(r.total - 1))
            assertEquals(r.ayahCount(114), r.ayahNumber(r.total - 1))
            for (g in 0 until QuranIndex.TOTAL) {
                val e = r.fromHafs(g)
                assertTrue("$id g=$g entry $e", e in 0 until r.total)
                // the same surah in both numberings
                assertEquals("$id g=$g surah", hafs.surahOf(g).number, r.surahOf(e))
            }
            for (e in 0 until r.total) assertEquals("$id entry $e surah", r.surahOf(e), hafs.surahOf(r.toHafs(e)).number)
            // moving along the Quran never moves backwards
            var last = -1
            for (g in 0 until QuranIndex.TOTAL) { val e = r.fromHafs(g); assertTrue("$id monotonic at $g", e >= last); last = e }
        }
        // Al-Fatiha: Hafs counts the basmala as ayah 1, Warsh does not, so Hafs 1:2 is Warsh 1:1
        val w = load("warsh")
        assertEquals(0, w.fromHafs(0)); assertEquals(1, w.ayahNumber(w.fromHafs(1)))
        val s = load("shubah")
        for (g in 0 until QuranIndex.TOTAL) assertEquals(g, s.fromHafs(g))   // Shu'ba counts like Hafs
    }

    @Test fun lastEntryOfHafsCoversSplitAyat() {
        for (id in ids) {
            val r = load(id)
            for (g in 0 until QuranIndex.TOTAL) {
                val e = r.lastEntryOfHafs(g)
                assertTrue("$id g=$g", r.toHafs(e) <= g)
                assertTrue("$id g=$g next entry is later", e + 1 >= r.total || r.toHafs(e + 1) > g)
                assertTrue("$id g=$g not before first part", e >= r.fromHafs(g) || r.toHafs(e) <= g)
            }
        }
    }

    @Test fun headersNameTheSurahAndJuz() {
        for (id in ids) {
            val r = load(id)
            assertEquals(1, r.pageSurah(0)); assertEquals(1, r.pageJuz(0))
            assertTrue(r.pageSurah(603) in 112..114); assertEquals(30, r.pageJuz(603))
        }
    }
}
