package com.pdfreader.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class OcrBookTest {

    private val good = """{"version":1,"engine":"indra-ocr","pages":[
        {"n":1,"body":"الصفحة الأولى","notes":"حاشية","conf":0.96},
        {"n":3,"body":"الصفحة الثالثة"}]}"""

    @Test fun parsesPagesByRealIndex() {
        val b = OcrBook.parse(good)
        assertNotNull(b)
        assertEquals("الصفحة الأولى", b!!.pageAt(0)?.body)
        assertNull(b.pageAt(1))                       // page 2 has no text
        assertEquals("الصفحة الثالثة", b.pageAt(2)?.body)
        assertEquals(2, b.pageCount)
    }

    @Test fun rejectsUnusableFiles() {
        assertNull(OcrBook.parse(""))
        assertNull(OcrBook.parse("not json"))
        assertNull(OcrBook.parse("""{"pages":[]}"""))
        assertNull(OcrBook.parse("""{"pages":[{"n":1,"body":"  "}]}"""))
        assertNull(OcrBook.parse("""{"version":1}"""))
    }
}
