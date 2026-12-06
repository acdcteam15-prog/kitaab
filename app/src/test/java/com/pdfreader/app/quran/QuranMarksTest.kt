package com.pdfreader.app.quran

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuranMarksTest {

    @Test fun markKeepsItsColourAndCanBeRecoloured() {
        val st = QuranState()
        assertTrue(st.toggleBookmark(10, 100, color = 2))
        assertEquals(2, st.colorOf(10))
        st.setBookmark(10, 200, 3)
        assertEquals(3, st.colorOf(10))
        assertTrue(st.isBookmarked(10))
        assertEquals(1, st.activeBookmarks().size)
    }

    @Test fun removedMarkIsNotShownAndTheLatestMarkIsTheOneTouchedLast() {
        val st = QuranState()
        st.setBookmark(5, 100, 0)
        st.setBookmark(50, 300, 1)
        st.setBookmark(500, 200, 2)
        assertEquals(50, st.latestBookmark()?.g)
        st.toggleBookmark(50, 400)                 // removed
        assertEquals(500, st.latestBookmark()?.g)
        st.toggleBookmark(500, 500); st.toggleBookmark(5, 600)
        assertNull(st.latestBookmark())
    }

    @Test fun colourIsClampedAndMergeKeepsTheNewerColour() {
        val a = QuranState(); a.setBookmark(7, 100, 99)
        assertEquals(QuranMarks.colors.size - 1, a.colorOf(7))
        val b = QuranState(); b.setBookmark(7, 300, 1)
        val m = QuranState.merge(a, b)
        assertEquals(1, m.colorOf(7))
    }

    @Test fun oldSavedStateWithoutColourStillLoads() {
        val old = """{"lastG":3,"bookmarks":{"9":{"g":9,"label":"","at":5,"deleted":false}}}"""
        val st = Gson().fromJson(old, QuranState::class.java)
        assertTrue(st.isBookmarked(9))
        assertEquals(0, st.colorOf(9))
    }
}
