package com.pdfreader.app.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuranProgressTest {

    private fun running(days: Int = 0, start: Long = 1000): QuranState = QuranState().apply { startKhatma(start, days, 0, 1) }

    @Test fun oneMarkOnlyAndSettingItReplacesTheOldOne() {
        val st = running()
        assertEquals(-1, st.progressG())
        st.setProgress(100, 1000, 10)
        assertEquals(100, st.progressG())
        st.setProgress(250, 1000, 20)
        assertEquals(250, st.progressG())              // replaced, not added
        st.setProgress(40, 1001, 30)
        assertEquals(40, st.progressG())               // can be moved back to fix a mistake
        assertEquals(41, st.khatma!!.pos)
    }

    @Test fun readingCountsOnlyForwardMovement() {
        val st = running()
        st.setProgress(99, 1000, 1)                    // 100 ayat
        st.setProgress(49, 1000, 2)                    // back: nothing added
        st.setProgress(149, 1000, 3)                   // 100 more
        assertEquals(200, st.readToday(1000))
    }

    @Test fun markAtTheLastAyahFinishesAndWritesTheHistory() {
        val st = running(days = 30, start = 1000)
        st.addReadTime(1000, 3600, 5)
        st.addReadTime(1004, 1800, 6)
        assertFalse(st.setProgress(QuranIndex.TOTAL - 2, 1004, 7))
        assertTrue(st.setProgress(QuranIndex.TOTAL - 1, 1004, 8))
        assertEquals(1, st.khatmasDone)
        val r = st.khitmas.single()
        assertEquals(5, r.days)                        // days 1000..1004
        assertEquals(30, r.plannedDays)
        assertEquals(5400L, r.readSecs)
        assertEquals(QuranIndex.TOTAL, r.ayat)
        assertEquals(-1, st.progressG())               // finished: no running mark
        assertFalse(st.setProgress(5, 1005, 9))        // nothing to move until a new khitma starts
    }

    @Test fun noTargetMeansNoDailyWird() {
        val k = running(days = 0).khatma!!
        assertEquals(0, k.remainingToday(1000, 0))
        assertEquals(0, k.neededPerDay(1000))
    }

    @Test fun clearingTheMarkKeepsTheKhitma() {
        val st = running()
        st.setProgress(300, 1000, 1)
        st.clearProgress(2)
        assertEquals(-1, st.progressG())
        assertTrue(st.khatma != null)
    }

    @Test fun readingTimeNeverMovesTheMarkOnAnotherPhone() {
        val a = running(); a.setProgress(500, 1000, 100)
        val b = a.copy(khatma = a.khatma!!.copy()); b.setProgress(900, 1000, 200)   // b set the mark later
        a.addReadTime(1000, 600, 300)                                                  // a only read for a while, later
        val m = QuranState.merge(a, b)
        assertEquals(900, m.progressG())
        assertEquals(600L, m.khatma!!.readSecs)
        assertEquals(600L, m.readSecs["1000"])
    }

    @Test fun historyIsMergedWithoutDuplicates() {
        val a = QuranState(); val b = QuranState()
        a.khitmas.add(QKhitma(10, 40, 31, 30, 100, QuranIndex.TOTAL, 1)); a.khatmasDone = 1
        b.khitmas.add(QKhitma(10, 40, 31, 30, 900, QuranIndex.TOTAL, 1))
        b.khitmas.add(QKhitma(50, 70, 21, 0, 0, QuranIndex.TOTAL, 2)); b.khatmasDone = 2
        val m = QuranState.merge(a, b)
        assertEquals(2, m.khitmas.size)
        assertEquals(900L, m.khitmas[0].readSecs)
        assertEquals(2, m.khatmasDone)
    }

    @Test fun statsAverageFastestAndSpeed() {
        val st = QuranState()
        st.khitmas.add(QKhitma(0, 29, 30, 30, 30 * 1800L, QuranIndex.TOTAL, 1))
        st.khitmas.add(QKhitma(40, 49, 10, 0, 10 * 3600L, QuranIndex.TOTAL, 2))
        st.khatmasDone = 2
        val s = QuranStats.summary(st)
        assertEquals(2, s.count)
        assertEquals(20, s.averageDays)
        assertEquals(10, s.fastestDays); assertEquals(30, s.longestDays)
        assertEquals(QuranIndex.TOTAL * 2 / 40, s.ayatPerDay)
        assertEquals(54000L + 36000L, s.averageReadSecs * 2)
        assertEquals((54000L + 36000L) / 60 / 40, s.minutesPerDay.toLong())
    }

    @Test fun streakCountsDaysInARowEndingTodayOrYesterday() {
        val st = QuranState()
        st.readSecs["99"] = 120; st.readSecs["100"] = 61; st.readSecs["102"] = 500
        assertEquals(2, QuranStats.streak(st, 101))     // read 99, 100; not yet today (101)
        assertEquals(0, QuranStats.streak(st, 104))
        st.readSecs["101"] = 70
        assertEquals(4, QuranStats.streak(st, 102))
        assertEquals(0, QuranStats.milestone(10)); assertEquals(25, QuranStats.milestone(25)); assertEquals(75, QuranStats.milestone(99)); assertEquals(100, QuranStats.milestone(100))
    }

    @Test fun oldSavedStateStillLoadsWithEmptyHistory() {
        val st = com.google.gson.Gson().fromJson("""{"lastG":3,"khatma":{"startDay":5,"days":30,"startG":0,"pos":10,"finishedDay":-1}}""", QuranState::class.java)
        assertEquals(9, st.progressG())
        assertTrue(st.khitmas.isEmpty())
        assertEquals(0L, st.khatma!!.readSecs)
    }
}
