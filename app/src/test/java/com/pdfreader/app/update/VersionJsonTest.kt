package com.pdfreader.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** version.json parsing (AIy's file format) and how it attaches to a GitHub release. */
class VersionJsonTest {

    private val full = """
        {"versionName":"1.5.0","build":1140,"apk":"https://github.com/o/r/releases/download/v1.5.0-build1140/Booky-1_5_0-build1140.apk",
         "sha256":"AA11","size":60000000,"minBuild":0,"date":"2026-12-06","notes":"Small updates.",
         "patches":[{"from":1139,"url":"https://github.com/o/r/releases/download/v1.5.0-build1140/Booky-1_5_0-build1140-from1139.aiyd",
                     "sha256":"bb","size":4000000,"baseSha256":"cc","baseSize":59000000},
                    {"from":1138,"url":"https://x/p2.aiyd","sha256":"dd","size":5000000,"baseSha256":"ee","baseSize":58000000}]}
    """.trimIndent()

    @Test fun readsEveryField() {
        val m = UpdateParser.parseVersionJson(full)
        assertNotNull(m)
        m!!
        assertEquals("1.5.0", m.versionName)
        assertEquals(1140L, m.build)
        assertEquals("aa11", m.sha256) // compared in lower case
        assertEquals(60000000L, m.size)
        assertEquals("2026-12-06", m.date)
        assertEquals("Small updates.", m.notes)
        assertEquals(2, m.patches.size)
        val p = m.patchFor(1139)
        assertNotNull(p)
        assertEquals(4000000L, p!!.size)
        assertEquals("cc", p.baseSha256)
        assertEquals(59000000L, p.baseSize)
        assertEquals("bb", p.sha256)
    }

    @Test fun findsThePatchThatStartsAtTheInstalledBuildOnly() {
        val m = UpdateParser.parseVersionJson(full)!!
        assertEquals(5000000L, m.patchFor(1138)!!.size)
        assertNull(m.patchFor(1137))
        assertNull(m.patchFor(0))
    }

    @Test fun anOlderFileWithoutPatchesStillWorks() {
        val m = UpdateParser.parseVersionJson("""{"versionName":"1.4.0","build":1133,"apk":"https://x/a.apk","sha256":"aa","size":5,"notes":""}""")
        assertNotNull(m)
        assertTrue(m!!.patches.isEmpty())
        assertNull(m.patchFor(1))
        assertEquals(0L, m.minBuild)
    }

    @Test fun brokenTextGivesNothing() {
        assertNull(UpdateParser.parseVersionJson(null))
        assertNull(UpdateParser.parseVersionJson(""))
        assertNull(UpdateParser.parseVersionJson("not json"))
        assertNull(UpdateParser.parseVersionJson("[1,2,3]"))
        assertNull(UpdateParser.parseVersionJson("\"text\""))
    }

    @Test fun missingOrNullKeysNeverThrow() {
        val m = UpdateParser.parseVersionJson("""{"build":7,"patches":[1,"x",{"from":3}],"notes":null,"size":"big"}""")
        assertNotNull(m)
        m!!
        assertEquals(7L, m.build)
        assertEquals("", m.notes)
        assertEquals(0L, m.size)
        assertEquals(1, m.patches.size) // only the object is a patch; its empty fields are filtered later
        assertEquals("", m.patches[0].baseSha256)
    }

    @Test fun writesTheSameFormatItReads() {
        val m = UpdateParser.parseVersionJson(full)!!
        val again = UpdateParser.parseVersionJson(m.toJson())
        assertEquals(m, again)
    }

    @Test fun aPatchWithoutChecksumsOrHttpsIsNeverUsed() {
        fun meta(patch: String) = UpdateParser.parseVersionJson(
            """{"build":10,"sha256":"aa","size":1000,"patches":[$patch]}"""
        )
        val good = """{"from":9,"url":"https://x/p","sha256":"bb","size":100,"baseSha256":"cc","baseSize":900}"""
        assertNotNull(UpdateFlow.usablePatch(meta(good), 9))
        assertNull(UpdateFlow.usablePatch(meta(good), 8)) // another installed build
        assertNull(UpdateFlow.usablePatch(meta(good.replace("https://", "http://")), 9))
        assertNull(UpdateFlow.usablePatch(meta(good.replace("\"baseSha256\":\"cc\"", "\"baseSha256\":\"\"")), 9))
        assertNull(UpdateFlow.usablePatch(meta(good.replace("\"sha256\":\"bb\"", "\"sha256\":\"\"")), 9))
        assertNull(UpdateFlow.usablePatch(meta(good.replace("\"size\":100", "\"size\":0")), 9))
        // not clearly smaller than the whole app (80% or more): not worth it
        assertNull(UpdateFlow.usablePatch(meta(good.replace("\"size\":100", "\"size\":800")), 9))
        assertNotNull(UpdateFlow.usablePatch(meta(good.replace("\"size\":100", "\"size\":799")), 9))
        // no checksum of the new app: never use a patch
        assertNull(UpdateFlow.usablePatch(UpdateParser.parseVersionJson("""{"build":10,"size":1000,"patches":[$good]}"""), 9))
        assertNull(UpdateFlow.usablePatch(null, 9))
    }

    // ---- attaching it to a GitHub release -------------------------------------------------------------
    private fun release(withVersionJson: Boolean = true): UpdateInfo {
        val v = if (withVersionJson) {
            """,{"name":"version.json","size":900,"url":"https://api.github.com/repos/o/r/releases/assets/3","browser_download_url":"https://github.com/o/r/releases/download/v1.5.0-build1140/version.json"}"""
        } else ""
        val json = """
            {"tag_name":"v1.5.0-build1140","html_url":"https://github.com/o/r/releases/tag/v1.5.0-build1140","published_at":"2026-12-06T10:00:00Z",
             "draft":false,"prerelease":false,"body":"Small updates.",
             "assets":[{"name":"Booky-1_5_0-build1140.apk","size":60000000,"url":"https://api.github.com/repos/o/r/releases/assets/1","browser_download_url":"https://github.com/o/r/releases/download/v1.5.0-build1140/Booky-1_5_0-build1140.apk"},
                       {"name":"Booky-1_5_0-build1140.apk.sha256","size":100,"url":"https://api.github.com/repos/o/r/releases/assets/2","browser_download_url":"https://github.com/o/r/releases/download/v1.5.0-build1140/Booky-1_5_0-build1140.apk.sha256"}$v]}
        """.trimIndent()
        return UpdateParser.parseRelease(json)!!
    }

    @Test fun theReleaseKnowsItsVersionJsonFile() {
        assertNotNull(release().versionJsonAsset)
        assertEquals(3, release().assets.size)
        assertNull(release(withVersionJson = false).versionJsonAsset)
    }

    @Test fun versionJsonIsAttachedOnlyWhenItIsForTheSameBuild() {
        val info = release()
        val meta = UpdateParser.parseVersionJson(full)!!
        val attached = UpdateParser.withMeta(info, meta, 1139)
        assertNotNull(attached.meta)
        assertFalse(attached.required)
        // a version.json of another build must never steer this update
        assertNull(UpdateParser.withMeta(info, meta.copy(build = 1141), 1139).meta)
        assertNull(UpdateParser.withMeta(info, null, 1139).meta)
    }

    @Test fun minBuildForcesTheUpdateOnOlderPhonesOnly() {
        val info = release()
        val meta = UpdateParser.parseVersionJson(full)!!.copy(minBuild = 1140)
        assertTrue(UpdateParser.withMeta(info, meta, 1139).required)
        assertFalse(UpdateParser.withMeta(info, meta, 1140).required)
    }
}
