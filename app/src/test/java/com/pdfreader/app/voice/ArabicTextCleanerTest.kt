package com.pdfreader.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArabicTextCleanerTest {

    @Test fun dropsPageNumbersAndRulesButKeepsWords() {
        val raw = "بسم الله الرحمن الرحيم\n١٥\n10\nIV\n1.\n= \nثم قال الإمام"
        assertEquals("بسم الله الرحمن الرحيم ثم قال الإمام", ArabicTextCleaner.clean(raw))
    }

    @Test fun removesFootnoteMarkersAndEmptyBrackets() {
        assertEquals("كتاب المقاصد الحسنة للزرقاني.", ArabicTextCleaner.clean("كتاب المقاصد الحسنة () للزرقاني."))
        assertEquals("نص ثم متابعة.", ArabicTextCleaner.clean("نص (١) ثم ( 12 ) متابعة."))
    }

    @Test fun removesLostClosingQuoteDigit() {
        assertEquals("لأحب بلاد الله إلى الله.", ArabicTextCleaner.clean("لأحب بلاد الله إلى الله.٤"))
    }

    @Test fun keepsRealNumbersInsideSentences() {
        assertEquals("الحديث رقم ٦٠ وهو صحيح.", ArabicTextCleaner.clean("الحديث رقم ٦٠ وهو صحيح."))
    }

    @Test fun joinsLinesAndFixesSpacing() {
        assertEquals("هذا سطر أول، وهذا ثانٍ.", ArabicTextCleaner.clean("هذا سطر أول ،\nوهذا ثانٍ ."))
    }

    @Test fun dotRunsBecomeOnePause() {
        assertEquals("وبدأ الإسلام غريباً…", ArabicTextCleaner.clean("وبدأ الإسلام غريباً. . ."))
    }

    @Test fun emptyAndNullGiveNothing() {
        assertEquals("", ArabicTextCleaner.clean(null))
        assertEquals("", ArabicTextCleaner.clean("  \n 12 \n"))
        assertTrue(ArabicTextCleaner.speakable("١٢").isEmpty())
    }

    @Test fun splitsAtSentenceEnds() {
        val parts = ArabicTextCleaner.sentences("الأول واضح. هل الثاني كذلك؟ نعم! ثم انتهى")
        assertEquals(listOf("الأول واضح.", "هل الثاني كذلك؟", "نعم!", "ثم انتهى"), parts)
    }

    @Test fun longSentenceIsCutAtASpaceOrComma() {
        val long = (1..120).joinToString(" ") { "كلمة" }
        val parts = ArabicTextCleaner.sentences(long, maxLen = 100)
        assertTrue(parts.size > 3)
        assertTrue(parts.all { it.length <= 190 })
        assertEquals(long, parts.joinToString(" "))
    }

    @Test fun dropsPiecesWithoutLetters() {
        assertEquals(listOf("كلام"), ArabicTextCleaner.sentences("… . كلام"))
    }
}
