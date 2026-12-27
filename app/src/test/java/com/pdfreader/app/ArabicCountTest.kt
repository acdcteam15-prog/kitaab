package com.pdfreader.app

import com.pdfreader.app.ui.base.L
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Arabic word follows its number: صفحة واحدة، صفحتان، 5 صفحات، 20 صفحة، 100 صفحة، 103 صفحات. */
class ArabicCountTest {
    @Test fun pages() {
        assertEquals("صفحة واحدة", L.pagesAr(1)); assertEquals("صفحتان", L.pagesAr(2)); assertEquals("صفحتين", L.pagesAr(2, true))
        assertEquals("5 صفحات", L.pagesAr(5)); assertEquals("20 صفحة", L.pagesAr(20)); assertEquals("103 صفحات", L.pagesAr(103))
    }

    @Test fun days() {
        assertEquals("يومان", L.daysAr(2)); assertEquals("يومين", L.daysAr(2, true)); assertEquals("10 أيام", L.daysAr(10))
        assertEquals("11 يومًا", L.daysAr(11)); assertEquals("100 يوم", L.daysAr(100)); assertEquals("0 يوم", L.daysAr(0))
        assertEquals("7 أيام متتالية", L.rowAr(7)); assertEquals("15 يومًا متتاليًا", L.rowAr(15))
    }

    @Test fun others() {
        assertEquals("كتابين", L.booksAr(2, true)); assertEquals("ختمتان", L.khatmasAr(2)); assertEquals("مرتان", L.timesAr(2)); assertEquals("آيتان", L.ayatAr(2))
    }
}
