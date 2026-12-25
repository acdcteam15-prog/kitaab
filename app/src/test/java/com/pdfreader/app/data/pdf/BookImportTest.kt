package com.pdfreader.app.data.pdf

import com.pdfreader.app.data.repository.LocalBooks
import com.pdfreader.app.sync.SyncKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookImportTest {
    private val id = "1AbCdEfGhIjKlMnOpQrStUvWxYz_-12345"

    @Test fun findsTheIdInEveryKindOfLink() {
        assertEquals(id, BookImport.driveId("https://drive.google.com/file/d/$id/view?usp=sharing"))
        assertEquals(id, BookImport.driveId("https://drive.google.com/open?id=$id"))
        assertEquals(id, BookImport.driveId("https://drive.google.com/uc?export=download&id=$id"))
        assertEquals(id, BookImport.driveId("اقرأ هذا الكتاب:\nhttps://drive.google.com/file/d/$id/view\nBooky"))
    }

    @Test fun refusesOtherLinks() {
        assertNull(BookImport.driveId("https://example.com/file/d/$id/view"))
        assertNull(BookImport.driveId("https://drive.google.com/drive/folders/$id"))
        assertNull(BookImport.driveId("hello"))
    }

    @Test fun readsArabicFileNames() {
        assertEquals("كتاب.pdf", BookImport.fileName("attachment; filename=\"x.pdf\"; filename*=UTF-8''%D9%83%D8%AA%D8%A7%D8%A8.pdf"))
        assertEquals("a+b.pdf", BookImport.fileName("attachment; filename*=UTF-8''a+b.pdf"))
        assertEquals("plain.pdf", BookImport.fileName("attachment;filename=\"plain.pdf\""))
        assertNull(BookImport.fileName(null))
    }

    @Test fun syncKeyMustBeLongRandomHex() {
        assertTrue(SyncKey.isValid("0f".repeat(32)))
        assertFalse(SyncKey.isValid("Ahmed"))
        assertFalse(SyncKey.isValid("0f".repeat(31)))
        assertFalse(SyncKey.isValid(null))
    }

    @Test fun localIdsAreRecognised() {
        assertTrue(LocalBooks.isLocal("local-123")); assertFalse(LocalBooks.isLocal(id))
    }
}
