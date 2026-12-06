package com.pdfreader.app.update

import com.pdfreader.app.update.UpdateTestSupport.throwsA
import com.pdfreader.app.update.UpdateTestSupport.withDir
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress

/** The download continues where it stopped (HTTP Range) against a real local server. */
class HttpResumeTest {

    private val blob = ByteArray(300_000) { ((it * 31) xor (it shr 7)).toByte() }

    private class Server(blob: ByteArray, val honorRange: Boolean = true, val cutFirstAt: Int = -1) {
        val ranges = mutableListOf<String?>()
        private var requests = 0
        val http: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val url: String get() = "http://127.0.0.1:${http.address.port}/file.bin"

        init {
            http.createContext("/file.bin") { ex ->
                requests++
                val range = ex.requestHeaders.getFirst("Range")
                ranges += range
                var start = 0
                if (honorRange && range != null && range.startsWith("bytes=")) start = range.substringAfter('=').substringBefore('-').toInt()
                val len = blob.size - start
                if (start > 0) {
                    ex.responseHeaders.add("Content-Range", "bytes $start-${blob.size - 1}/${blob.size}")
                    ex.sendResponseHeaders(206, len.toLong())
                } else {
                    ex.sendResponseHeaders(200, len.toLong())
                }
                val out = ex.responseBody
                if (requests == 1 && cutFirstAt >= 0) {
                    out.write(blob, start, cutFirstAt) // the line breaks: fewer bytes than announced
                    out.flush()
                    ex.close()
                } else {
                    out.write(blob, start, len)
                    out.close()
                }
            }
            http.start()
        }

        fun stop() = http.stop(0)
    }

    @Test fun aBrokenDownloadContinuesWithRangeAndEndsWithTheSameFile() = withDir { dir ->
        val s = Server(blob, cutFirstAt = 100_000)
        try {
            val net = HttpUpdateNet({ "" }, allowHttp = true)
            val target = File(dir, "Booky.apk")
            assertTrue(throwsA<IOException> { net.download(s.url, target, CancelToken()) {} })
            assertFalse(target.exists())
            assertEquals(100_000L, File(dir, "Booky.apk.part").length()) // what arrived is kept
            var last = 0L
            net.download(s.url, target, CancelToken()) { last = it }
            assertEquals("bytes=100000-", s.ranges[1]) // the second request asked for the rest only
            assertTrue(target.readBytes().contentEquals(blob))
            assertFalse(File(dir, "Booky.apk.part").exists())
            assertEquals(blob.size.toLong(), last)
        } finally {
            s.stop()
        }
    }

    @Test fun aServerThatIgnoresRangeGetsAFreshStartNotACorruptFile() = withDir { dir ->
        val s = Server(blob, honorRange = false)
        try {
            val target = File(dir, "x.bin")
            File(dir, "x.bin.part").writeBytes(blob.copyOf(50_000)) // an old part
            HttpUpdateNet({ "" }, allowHttp = true).download(s.url, target, CancelToken()) {}
            assertTrue(target.readBytes().contentEquals(blob))
        } finally {
            s.stop()
        }
    }

    @Test fun aNonHttpsAddressIsRefusedInTheApp() = withDir { dir ->
        assertTrue(throwsA<UpdateException> { HttpUpdateNet({ "" }).download("http://127.0.0.1:1/x", File(dir, "a"), CancelToken()) {} })
    }

    @Test fun cancellingStopsBeforeAnyRequest() = withDir { dir ->
        val s = Server(blob)
        try {
            val token = CancelToken().also { it.cancel() }
            assertTrue(throwsA<UpdateCancelled> { HttpUpdateNet({ "" }, allowHttp = true).download(s.url, File(dir, "a"), token) {} })
            assertTrue(s.ranges.isEmpty())
        } finally {
            s.stop()
        }
    }
}
