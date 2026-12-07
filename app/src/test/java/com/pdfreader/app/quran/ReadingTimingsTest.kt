package com.pdfreader.app.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingTimingsTest {

    private val verses = """{"_meta":{},"rows":[["1:1",13360,18215,true,50],["1:2",18265,21760,true,500],["1:2",30000,33000,false,0],["2:1",5000,9000,true,0]]}"""
    private val specials = """{"chapters":{"1":{"basmala":{"end_ms":12460,"same_voice":true,"start_ms":7840}},"2":{"basmala":{"end_ms":4220,"same_voice":false,"start_ms":60}},"3":{"basmala":{"end_ms":4000,"start_ms":100}}}}"""

    @Test fun readsCanonicalTakesAndBasmalas() {
        val t = ReadingTimingsParser.parse(verses, specials)
        assertEquals(3, t.verses.size)
        assertEquals(18265L, t.verses[VerseTimings.key(1, 2)]!![0])           // the repeated take is ignored
        assertEquals(21760L, t.verses[VerseTimings.key(1, 2)]!![1])
        assertEquals(7840L, t.basmala[1]!![0])
        assertNull(t.basmala[2])                                              // another voice: not played as the reciter's basmala
        assertEquals(4000L, t.basmala[3]!![1])
    }

    @Test fun worksWithoutSpecials() {
        assertTrue(ReadingTimingsParser.parse(verses, null).basmala.isEmpty())
    }

    @Test fun everyReadingReciterHasAUrlForEverySurah() {
        for (r in ReadingReciters.all) {
            assertEquals("https://x/001.mp3".length, "https://x/%03d.mp3".format(1).length)
            for (s in 1..114) assertTrue(r.id, r.chapterUrl(s).endsWith(String.format("%03d.mp3", s)))
            assertTrue(r.zipUrl.endsWith("${r.slug}.zip"))
            assertTrue(r.planId.startsWith(ReadingReciters.PREFIX))
            assertEquals(r.id, ReadingReciters.byId(r.planId)!!.id)
        }
        assertEquals(0, ReadingReciters.forReading("duri").size)               // no per-ayah source found for Al-Duri
    }
}
