package com.pdfreader.app.update

import com.pdfreader.app.update.UpdateTestSupport.SMALL_PATCH_HEX
import com.pdfreader.app.update.UpdateTestSupport.hex
import com.pdfreader.app.update.UpdateTestSupport.sha
import com.pdfreader.app.update.UpdateTestSupport.smallNew
import com.pdfreader.app.update.UpdateTestSupport.smallOld
import com.pdfreader.app.update.UpdateTestSupport.throwsA
import com.pdfreader.app.update.UpdateTestSupport.withDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

/**
 * What the phone does with a small update: use the patch only on the exact base, check the result, and fall back to the
 * whole APK when anything is wrong. Never hands out a file that was not checked.
 */
class UpdateFlowTest {

    private val apkUrl = "https://example.test/Booky-1_5_0-build1140.apk"
    private val patchUrl = "https://example.test/Booky-1_5_0-build1140-from1139.aiyd"

    /** A network that serves files from memory and remembers what was asked for. */
    private class FakeNet(val files: MutableMap<String, ByteArray>) : UpdateNet {
        val asked = mutableListOf<String>()
        var failWith: ((String) -> Exception?)? = null
        override fun download(url: String, target: File, cancel: CancelToken, onProgress: (Long) -> Unit) {
            asked += url
            cancel.check()
            failWith?.invoke(url)?.let { throw it }
            val b = files[url] ?: throw HttpStatusException(404, "No release found.")
            target.writeBytes(b)
            onProgress(b.size.toLong())
        }
    }

    private fun plan(newApk: ByteArray = smallNew(), patch: ByteArray = hex(SMALL_PATCH_HEX), base: ByteArray = smallOld()) =
        FetchPlan(
            apkUrl = apkUrl, apkSha256 = sha(newApk), apkSize = newApk.size.toLong(),
            patch = PatchInfo(1139, patchUrl, sha(patch), patch.size.toLong(), sha(base), base.size.toLong()),
            patchUrl = patchUrl
        )

    private fun flow(dir: File, net: UpdateNet, installed: ByteArray?, log: MutableList<String> = mutableListOf(), pkg: (File) -> Unit = {}): UpdateFlow {
        val inst = installed?.let { File(dir, "installed.apk").also { f -> f.writeBytes(it) } }
        return UpdateFlow(net, File(dir, "updates"), inst, pkg) { log += it }
    }

    // ---- the patch is applied ---------------------------------------------------------------------
    @Test fun patchOnTheRightBaseBuildsTheNewApkWithoutDownloadingTheWholeApp() = withDir { dir ->
        val net = FakeNet(mutableMapOf(patchUrl to hex(SMALL_PATCH_HEX), apkUrl to ByteArray(0)))
        val stages = mutableListOf<FetchStage>()
        val r = flow(dir, net, smallOld()).fetch(plan(), CancelToken(), { stages += it })
        assertTrue(r.viaPatch)
        assertTrue(r.file.readBytes().contentEquals(smallNew()))
        assertEquals(listOf(patchUrl), net.asked) // the whole APK was never requested
        assertEquals(listOf(FetchStage.PATCH, FetchStage.APPLYING), stages)
        // no leftovers next to the finished file
        assertEquals(listOf("Booky.apk"), File(dir, "updates").list()!!.toList())
    }

    // ---- wrong base -------------------------------------------------------------------------------
    @Test fun patchIsRejectedWhenTheInstalledAppIsNotTheBase() = withDir { dir ->
        val wrongBase = smallOld().also { it[100] = (it[100] + 1).toByte() } // same size, one byte different
        val net = FakeNet(mutableMapOf(patchUrl to hex(SMALL_PATCH_HEX), apkUrl to smallNew()))
        val log = mutableListOf<String>()
        val r = flow(dir, net, wrongBase, log).fetch(plan(), CancelToken())
        assertFalse(r.viaPatch)
        assertEquals(listOf(apkUrl), net.asked) // the patch was not even downloaded
        assertTrue(log.any { it.contains("not the file the patch starts from") })
        assertTrue(r.file.readBytes().contentEquals(smallNew()))
    }

    @Test fun patchIsRejectedWhenTheInstalledAppHasAnotherSize() = withDir { dir ->
        val net = FakeNet(mutableMapOf(patchUrl to hex(SMALL_PATCH_HEX), apkUrl to smallNew()))
        val r = flow(dir, net, smallOld() + byteArrayOf(1)).fetch(plan(), CancelToken())
        assertFalse(r.viaPatch)
        assertEquals(listOf(apkUrl), net.asked)
    }

    @Test fun patchIsRejectedWhenTheInstalledAppCannotBeRead() = withDir { dir ->
        val net = FakeNet(mutableMapOf(patchUrl to hex(SMALL_PATCH_HEX), apkUrl to smallNew()))
        val r = flow(dir, net, installed = null).fetch(plan(), CancelToken())
        assertFalse(r.viaPatch)
        assertEquals(listOf(apkUrl), net.asked)
    }

    // ---- hash mismatch -> the whole APK -------------------------------------------------------------
    @Test fun rebuiltFileWithTheWrongHashFallsBackToTheWholeApk() = withDir { dir ->
        // The patch is valid and builds a file, but version.json says the new app is a different file.
        val realNew = ByteArray(5937) { (it * 7).toByte() }
        val net = FakeNet(mutableMapOf(patchUrl to hex(SMALL_PATCH_HEX), apkUrl to realNew))
        val log = mutableListOf<String>()
        val r = flow(dir, net, smallOld(), log).fetch(plan(newApk = realNew), CancelToken())
        assertFalse(r.viaPatch)
        assertEquals(listOf(patchUrl, apkUrl), net.asked)
        assertTrue(log.any { it.contains("does not match version.json") })
        assertTrue(r.file.readBytes().contentEquals(realNew))
        assertEquals(listOf("Booky.apk"), File(dir, "updates").list()!!.toList()) // the bad rebuilt file is gone
    }

    @Test fun rebuiltFileWithTheWrongSizeFallsBackToTheWholeApk() = withDir { dir ->
        val whole = smallNew() + byteArrayOf(9) // version.json says the new app is one byte longer
        val net = FakeNet(mutableMapOf(patchUrl to hex(SMALL_PATCH_HEX), apkUrl to whole))
        val r = flow(dir, net, smallOld()).fetch(plan(newApk = whole), CancelToken())
        assertFalse(r.viaPatch)
        assertTrue(r.file.readBytes().contentEquals(whole))
    }

    @Test fun aPatchThatDoesNotMatchItsOwnChecksumFallsBackToTheWholeApk() = withDir { dir ->
        val damaged = hex(SMALL_PATCH_HEX).also { it[it.size - 3] = (it[it.size - 3] + 1).toByte() }
        val net = FakeNet(mutableMapOf(patchUrl to damaged, apkUrl to smallNew()))
        val r = flow(dir, net, smallOld()).fetch(plan(), CancelToken()) // plan() has the checksum of the good patch
        assertFalse(r.viaPatch)
        assertEquals(listOf(patchUrl, apkUrl), net.asked)
        assertTrue(r.file.readBytes().contentEquals(smallNew()))
    }

    @Test fun aBrokenPatchWithTheRightChecksumFallsBackToTheWholeApk() = withDir { dir ->
        val junk = ByteArray(60) { 3 }
        val net = FakeNet(mutableMapOf(patchUrl to junk, apkUrl to smallNew()))
        val log = mutableListOf<String>()
        val r = flow(dir, net, smallOld(), log).fetch(plan(patch = junk), CancelToken())
        assertFalse(r.viaPatch)
        assertTrue(log.any { it.contains("not an update patch") })
        assertTrue(r.file.readBytes().contentEquals(smallNew()))
    }

    @Test fun aMissingPatchFileFallsBackToTheWholeApk() = withDir { dir ->
        val net = FakeNet(mutableMapOf(apkUrl to smallNew())) // the patch answers 404
        val r = flow(dir, net, smallOld()).fetch(plan(), CancelToken())
        assertFalse(r.viaPatch)
        assertEquals(listOf(patchUrl, apkUrl), net.asked)
    }

    @Test fun aWrongPackageAfterTheRebuildFallsBackToTheWholeApk() = withDir { dir ->
        var calls = 0
        val net = FakeNet(mutableMapOf(patchUrl to hex(SMALL_PATCH_HEX), apkUrl to smallNew()))
        // the package check refuses the first file (the rebuilt one) and accepts the second
        val r = flow(dir, net, smallOld()) { calls++; if (calls == 1) throw UpdateException("wrong package") }.fetch(plan(), CancelToken())
        assertFalse(r.viaPatch)
        assertEquals(listOf(patchUrl, apkUrl), net.asked)
    }

    // ---- never an unchecked file --------------------------------------------------------------------
    @Test fun aWholeApkWithTheWrongHashIsNeverHandedOut() = withDir { dir ->
        val bad = smallNew().also { it[0] = (it[0] + 1).toByte() }
        val net = FakeNet(mutableMapOf(apkUrl to bad))
        val f = flow(dir, net, installed = null)
        assertTrue(throwsA<UpdateException> { f.fetch(plan(), CancelToken()) })
        assertFalse(File(dir, "updates/Booky.apk").exists())
    }

    @Test fun aFinishedGoodFileIsReusedAndABadOneIsReplaced() = withDir { dir ->
        val net = FakeNet(mutableMapOf(apkUrl to smallNew()))
        val f = flow(dir, net, installed = null)
        File(dir, "updates").mkdirs()
        File(dir, "updates/Booky.apk").writeBytes(smallNew())
        val r1 = f.fetch(plan(), CancelToken())
        assertTrue(net.asked.isEmpty())
        assertTrue(r1.file.readBytes().contentEquals(smallNew()))
        File(dir, "updates/Booky.apk").writeBytes(ByteArray(10)) // damaged on the phone
        val r2 = f.fetch(plan(), CancelToken())
        assertEquals(listOf(apkUrl), net.asked)
        assertTrue(r2.file.readBytes().contentEquals(smallNew()))
    }

    // ---- pause and lost connection ------------------------------------------------------------------
    @Test fun aLostConnectionDuringThePatchIsNotAReasonToDownloadTheWholeApp() = withDir { dir ->
        val net = FakeNet(mutableMapOf(patchUrl to hex(SMALL_PATCH_HEX), apkUrl to smallNew()))
        net.failWith = { url -> if (url == patchUrl) IOException("connection reset") else null }
        assertTrue(throwsA<IOException> { flow(dir, net, smallOld()).fetch(plan(), CancelToken()) })
        assertEquals(listOf(patchUrl), net.asked) // it waits and continues the patch later
    }

    @Test fun pausingStopsTheFetch() = withDir { dir ->
        val net = FakeNet(mutableMapOf(patchUrl to hex(SMALL_PATCH_HEX), apkUrl to smallNew()))
        val token = CancelToken().also { it.cancel() }
        assertTrue(throwsA<UpdateCancelled> { flow(dir, net, smallOld()).fetch(plan(), token) })
        assertFalse(File(dir, "updates/Booky.apk").exists())
    }
}
