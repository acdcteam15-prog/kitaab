package com.pdfreader.app.update

import com.pdfreader.app.update.UpdateTestSupport.AIY_GOLDEN_HEX
import com.pdfreader.app.update.UpdateTestSupport.SMALL_PATCH_HEX
import com.pdfreader.app.update.UpdateTestSupport.hex
import com.pdfreader.app.update.UpdateTestSupport.oldByte
import com.pdfreader.app.update.UpdateTestSupport.throwsA
import com.pdfreader.app.update.UpdateTestSupport.withDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The patch apply (port of AIy's delta.dart): reads the same patch files as AIy's reference maker. */
class DeltaTest {

    private fun applyBytes(dir: File, old: ByteArray, patch: ByteArray): ByteArray {
        File(dir, "old.bin").writeBytes(old)
        File(dir, "p.patch").writeBytes(patch)
        Delta.apply(File(dir, "old.bin"), File(dir, "p.patch"), File(dir, "new.bin"))
        return File(dir, "new.bin").readBytes()
    }

    @Test fun patchFromTheGitHubBuildMakerRebuildsTheNewFileExactly() = withDir { dir ->
        val built = applyBytes(dir, UpdateTestSupport.smallOld(), hex(SMALL_PATCH_HEX))
        assertTrue(built.contentEquals(UpdateTestSupport.smallNew()))
    }

    @Test fun patchFromAiyReferenceMakerRebuildsTheNewFileExactly() = withDir { dir ->
        val old = ByteArray(300000) { oldByte(it).toByte() }
        val expected = java.io.ByteArrayOutputStream().apply {
            write(old, 0, 1000)
            write("CHANGED-BYTES-HERE!!".toByteArray())
            write(old, 1020, 150000 - 1020)
            write(("INSERTED".repeat(500)).toByteArray())
            write(old, 150000, 250000 - 150000)
            write(("TAIL-".repeat(100)).toByteArray())
        }.toByteArray()
        assertTrue(applyBytes(dir, old, hex(AIY_GOLDEN_HEX)).contentEquals(expected))
    }

    @Test fun aCutPatchIsRefused() = withDir { dir ->
        val good = hex(AIY_GOLDEN_HEX)
        assertTrue(throwsA<DeltaException> { applyBytes(dir, ByteArray(10), good.copyOf(good.size / 2)) })
    }

    @Test fun aFileThatIsNotAPatchIsRefused() = withDir { dir ->
        assertTrue(throwsA<DeltaException> { applyBytes(dir, ByteArray(10), ByteArray(40) { 7 }) })
        assertTrue(throwsA<DeltaException> { applyBytes(dir, ByteArray(10), ByteArray(5) { 1 }) })
    }

    @Test fun aWrongSizeInTheHeaderIsRefused() = withDir { dir ->
        val p = hex(SMALL_PATCH_HEX)
        // new size = -1
        for (i in 6 until 14) p[i] = 0xff.toByte()
        assertTrue(throwsA<DeltaException> { applyBytes(dir, UpdateTestSupport.smallOld(), p) })
    }

    @Test fun aDamagedBodyNeverGivesTheRightFile() = withDir { dir ->
        val p = hex(SMALL_PATCH_HEX)
        p[p.size - 6] = (p[p.size - 6] + 1).toByte() // breaks the zlib stream
        val ok = try {
            val built = applyBytes(dir, UpdateTestSupport.smallOld(), p)
            !built.contentEquals(UpdateTestSupport.smallNew())
        } catch (e: DeltaException) {
            true
        }
        assertTrue(ok)
    }

    @Test fun theRightPatchOnAWrongBaseGivesAWrongFile() = withDir { dir ->
        val wrong = UpdateTestSupport.smallOld().also { it[10] = (it[10] + 1).toByte() }
        val built = applyBytes(dir, wrong, hex(SMALL_PATCH_HEX))
        assertTrue(!built.contentEquals(UpdateTestSupport.smallNew()))
        assertEquals(UpdateTestSupport.smallNew().size, built.size)
    }
}
