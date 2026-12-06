package com.pdfreader.app.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MushafLayoutTest {

    private fun asset(name: String): File =
        listOf("src/main/assets/quran/$name", "app/src/main/assets/quran/$name").map(::File).first { it.exists() }

    private val layout = MushafLayout(asset("pages.txt").readLines())
    private val ayat = asset("quran.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }

    @Test fun sixHundredFourPagesOfFifteenLines() {
        assertEquals(604, layout.pages.size)
        for ((p, rows) in layout.pages.withIndex()) assertEquals("page ${p + 1}", if (p < 2) 8 else 15, rows.size)
    }

    @Test fun everyWordAndRingIsShownExactlyOnceInOrder() {
        val seen = IntArray(QuranIndex.TOTAL)
        val rings = IntArray(QuranIndex.TOTAL)
        for (rows in layout.pages) for (r in rows) if (r is MushafLayout.Row.Text) for (it in r.items) {
            when (it.kind) {
                MushafLayout.Item.WORDS -> {
                    assertEquals("words of ayah ${it.g} arrive in order", seen[it.g], it.from)
                    seen[it.g] = it.to + 1
                }
                MushafLayout.Item.END -> {
                    assertEquals("ring of ayah ${it.g} comes after its last word", ayat[it.g].split(' ').size, seen[it.g])
                    rings[it.g]++
                }
            }
        }
        for (g in 0 until QuranIndex.TOTAL) {
            assertEquals("words of ayah $g", ayat[g].split(' ').size, seen[g])
            assertEquals("ring of ayah $g", 1, rings[g])
        }
    }

    @Test fun surahBannersMatchTheSurahsAndBasmalaFollows() {
        val banners = layout.pages.flatten().filterIsInstance<MushafLayout.Row.Header>().map { it.surah }
        assertEquals((1..114).toList(), banners)
        val basmalas = layout.pages.flatten().count { it is MushafLayout.Row.Basmala }
        assertEquals(112, basmalas)               // all but Al-Fatiha (ayah 1) and At-Tawbah
    }

    @Test fun pagesGoForwardAndKnowTheirAyat() {
        assertEquals(0, layout.pageOfAyah(0))
        assertEquals(1, layout.pageOfAyah(7))                       // Al-Baqarah starts on page 2
        assertEquals(603, layout.pageOfAyah(QuranIndex.TOTAL - 1))
        for (p in 1 until 604) assertTrue("page ${p + 1} starts after page $p", layout.startAyah[p] > layout.startAyah[p - 1])
        for (g in listOf(0, 261, 1000, 6235)) {
            assertTrue(layout.lastPageOfAyah(g) >= layout.pageOfAyah(g))
            assertEquals(layout.pageOfAyah(g), layout.startAyah.indexOfLast { it <= g })
        }
    }
}

class MushafJustifyTest {

    @Test fun lineThatFitsIsStretchedToTheFullWidth() {
        val p = MushafJustify.plan(floatArrayOf(40f, 50f, 30f), 200f, 2f, 6f, 40f)
        assertEquals(40f, p.gap, 0.001f)
        assertEquals(0f, p.offset, 0.001f)
        assertEquals(1f, p.scale, 0.001f)
        assertEquals(200f, 120f + 2 * p.gap + p.offset, 0.001f)
    }

    @Test fun shortLastLineKeepsItsGapAndIsCentred() {
        val p = MushafJustify.plan(floatArrayOf(40f, 30f), 300f, 2f, 6f, 20f)
        assertEquals(6f, p.gap, 0.001f)
        assertEquals((300f - 76f) / 2f, p.offset, 0.001f)
        assertEquals(1f, p.scale, 0.001f)
    }

    @Test fun lineThatCannotFitIsScaledDown() {
        val p = MushafJustify.plan(floatArrayOf(100f, 100f, 100f), 290f, 5f, 8f, 30f)
        assertEquals(5f, p.gap, 0.001f)
        assertEquals(290f / 310f, p.scale, 0.001f)
    }

    @Test fun singleWordIsCentred() {
        val p = MushafJustify.plan(floatArrayOf(60f), 200f, 2f, 6f, 40f)
        assertEquals(70f, p.offset, 0.001f)
    }

    @Test fun fitSizeKeepsPagesNearlyTheSameSize() {
        // widest line 12 em at a 100 px reference -> clamped up to 16 em: size = 100 * 400 / 1600
        val small = MushafJustify.fitSize(floatArrayOf(1100f), intArrayOf(2), 100f, 400f, 0.1f, 99f)
        assertEquals(25f, small, 0.001f)
        // widest line 25 em -> clamped down to 19.5 em
        val wide = MushafJustify.fitSize(floatArrayOf(2480f), intArrayOf(2), 100f, 400f, 0.1f, 99f)
        assertEquals(100f * 400f / 1950f, wide, 0.001f)
        // never above the maximum
        assertEquals(10f, MushafJustify.fitSize(floatArrayOf(1100f), intArrayOf(2), 100f, 400f, 0.1f, 10f), 0.001f)
    }
}
