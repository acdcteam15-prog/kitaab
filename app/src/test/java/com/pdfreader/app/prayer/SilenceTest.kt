package com.pdfreader.app.prayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SilenceTest {
    private val m = 60_000L
    private val adhan = 1_000 * m

    @Test fun window() {
        assertNull(Silence.window(adhan, 3, 0))
        val w = Silence.window(adhan, 3, 15)!!
        assertEquals(adhan + 3 * m, w.start)
        assertEquals(adhan + 18 * m, w.end)
        // Jumu'ah: until 30 minutes after a khutbah that begins 40 minutes after the adhan
        assertEquals(adhan + 70 * m, Silence.window(adhan, 3, 15, 40, 30)!!.end)
    }

    /** Silent during the prayer and not outside it, with a little grace for an early alarm. */
    @Test fun covers() {
        val w = Silence.window(adhan, 3, 15)!!
        assertFalse(w.covers(adhan))
        assertTrue(w.covers(w.start - m))
        assertTrue(w.covers(w.start + 5 * m))
        assertFalse(w.covers(w.end))
        assertFalse(w.covers(w.end + 80 * m))
    }
}
