package com.pdfreader.app.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuranStateTest {

    @Test fun bookmarkToggleAndDeleteSurvivesMerge() {
        val phone = QuranState(); val cloud = QuranState()
        phone.toggleBookmark(10, 100); cloud.toggleBookmark(10, 100)
        assertTrue(phone.isBookmarked(10))
        phone.toggleBookmark(10, 200)                 // removed later on the phone
        val m = QuranState.merge(cloud, phone)
        assertFalse(m.isBookmarked(10))
        cloud.toggleBookmark(20, 300)
        assertTrue(QuranState.merge(phone, cloud).isBookmarked(20))
    }

    @Test fun notesNewestWins() {
        val a = QuranState(); val b = QuranState()
        a.setNote(5, "old", 1); b.setNote(5, "new", 2)
        assertEquals("new", QuranState.merge(a, b).noteOf(5))
        a.setNote(5, "", 3)
        assertNull(QuranState.merge(a, b).noteOf(5))
    }

    @Test fun lastPositionNewestWins() {
        val a = QuranState(); val b = QuranState()
        a.setLast(100, 10); b.setLast(50, 20)
        assertEquals(50, QuranState.merge(a, b).lastG)
    }

    @Test fun khatmaPlanAndWird() {
        val s = QuranState()
        s.startKhatma(today = 1000, days = 30, fromG = 0, now = 1)
        val k = s.khatma!!
        assertEquals(208, k.targetEnd(1000))         // ceil(6236/30)
        assertEquals(208, k.remainingToday(1000, 0))
        assertFalse(s.advanceKhatma(150, 1000, 2))
        assertEquals(150, s.readToday(1000))
        assertEquals(58, k.remainingToday(1000, s.readToday(1000)))
        assertFalse(s.advanceKhatma(100, 1000, 3))   // going back never un-reads
        assertEquals(150, k.pos)
        assertTrue(s.advanceKhatma(QuranIndex.TOTAL, 1001, 4))
        assertEquals(1, s.khatmasDone)
        assertEquals(100, k.percent())
    }

    @Test fun beingAheadOfThePlanDoesNotMarkTodaysWirdDone() {
        // day 8 of a 40-day plan, the mark far ahead (45%): nothing read today, so today's wird is NOT done
        val k = Khatma(startDay = 100, days = 40, startG = 0, pos = 2800)
        val wird = k.wirdToday(107, 0)
        assertEquals(105, wird)                                // ceil((6236 - 2800) / 33 days left)
        assertEquals(wird, k.remainingToday(107, 0))
        // reading it: the target stays, what remains goes down to zero only when it is really read
        k.pos = 2800 + 50
        assertEquals(wird, k.wirdToday(107, 50))
        assertEquals(wird - 50, k.remainingToday(107, 50))
        k.pos = 2800 + wird
        assertEquals(0, k.remainingToday(107, wird))
    }

    @Test fun samePlanOnTwoPhonesKeepsTheMarkSetLast() {
        val a = QuranState(); a.startKhatma(1000, 30, 0, 1)
        val b = a.copy(khatma = a.khatma!!.copy())
        a.advanceKhatma(300, 1000, 5); b.advanceKhatma(500, 1001, 4)
        assertEquals(300, QuranState.merge(a, b).khatma!!.pos)   // a's mark was set later
    }
}
