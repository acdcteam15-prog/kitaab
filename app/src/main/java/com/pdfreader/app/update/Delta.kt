package com.pdfreader.app.update

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.InflaterInputStream

/**
 * Small updates ("patches"): the phone downloads only the bytes that changed and builds the new APK from the APK that
 * is already installed. This is a 1:1 port of AIy's lib/logic/delta.dart and reads the SAME file format, which the
 * GitHub build makes with bsdiff (see .github/workflows/release.yml):
 *
 *   "AIYD1\n" | newSize (int64 LE) | zlib stream of records
 *   record = x, y, z (three int64 LE) | x bytes "diff" | y bytes "extra"
 *
 * new[p .. p+x)     = old[o .. o+x) + diff   (byte by byte, modulo 256; outside the old file counts as 0)
 * new[p+x .. p+x+y) = extra
 * then p += x + y and o += x + z  (z may be negative).
 *
 * It reads the old file and writes the new one in small pieces, so it needs very little memory even for a 60 MB APK.
 * The magic text stays "AIYD1" on purpose: it is the file format of the patch maker, not a name.
 */
class DeltaException(message: String) : Exception(message)

object Delta {
    private val MAGIC = byteArrayOf(0x41, 0x49, 0x59, 0x44, 0x31, 0x0a) // "AIYD1\n"
    private const val HEADER = 14
    private const val CHUNK = 64 * 1024
    private const val MAX_NEW_SIZE = 1L shl 31

    /** Pulls exact numbers of bytes out of the inflated stream. A stream that ends early is a damaged patch. */
    private class Pull(private val input: InputStream) {
        fun readInto(dst: ByteArray, len: Int) {
            var got = 0
            while (got < len) {
                val n = try {
                    input.read(dst, got, len - got)
                } catch (e: IOException) {
                    throw DeltaException("The update patch is damaged.")
                }
                if (n < 0) throw DeltaException("The update patch is cut short.")
                got += n
            }
        }
    }

    private fun le64(b: ByteArray, at: Int): Long = ByteBuffer.wrap(b, at, 8).order(ByteOrder.LITTLE_ENDIAN).long

    /**
     * Builds [outFile] from [oldFile] and [patchFile]. Throws [DeltaException] when the patch is not valid.
     * The caller must still check the result (size and SHA-256): this function only follows the patch.
     */
    fun apply(oldFile: File, patchFile: File, outFile: File) {
        val head = ByteArray(HEADER)
        FileInputStream(patchFile).use { input ->
            var got = 0
            while (got < HEADER) {
                val n = input.read(head, got, HEADER - got)
                if (n < 0) break
                got += n
            }
            if (got < HEADER) throw DeltaException("The update patch is too short.")
        }
        for (i in MAGIC.indices) {
            if (head[i] != MAGIC[i]) throw DeltaException("This is not an update patch.")
        }
        val newSize = le64(head, 6)
        if (newSize < 0 || newSize > MAX_NEW_SIZE) throw DeltaException("The update patch has a wrong size.")

        RandomAccessFile(oldFile, "r").use { old ->
            FileOutputStream(outFile).use { out ->
                FileInputStream(patchFile).use { raw ->
                    var skipped = 0L
                    while (skipped < HEADER) {
                        val s = raw.skip(HEADER - skipped)
                        if (s <= 0) throw DeltaException("The update patch is too short.")
                        skipped += s
                    }
                    val pull = Pull(InflaterInputStream(BufferedInputStream(raw, CHUNK)))
                    val oldLen = old.length()
                    val rec = ByteArray(24)
                    val diff = ByteArray(CHUNK)
                    val base = ByteArray(CHUNK)
                    var newPos = 0L
                    var oldPos = 0L
                    while (newPos < newSize) {
                        pull.readInto(rec, 24)
                        val x = le64(rec, 0)
                        val y = le64(rec, 8)
                        val z = le64(rec, 16)
                        if (x < 0 || y < 0 || newPos + x + y > newSize) throw DeltaException("The update patch is damaged.")
                        // x bytes: old bytes plus the stored difference
                        var left = x
                        var o = oldPos
                        while (left > 0) {
                            val n = minOf(left, CHUNK.toLong()).toInt()
                            pull.readInto(diff, n)
                            // the part of this piece that lies inside the old file
                            val from = maxOf(o, 0L)
                            val to = minOf(o + n, oldLen)
                            java.util.Arrays.fill(base, 0, n, 0.toByte())
                            if (to > from) {
                                old.seek(from)
                                old.readFully(base, (from - o).toInt(), (to - from).toInt())
                            }
                            for (i in 0 until n) diff[i] = ((diff[i] + base[i]) and 0xff).toByte()
                            out.write(diff, 0, n)
                            left -= n
                            o += n
                        }
                        newPos += x
                        oldPos += x
                        // y bytes: new data
                        left = y
                        while (left > 0) {
                            val n = minOf(left, CHUNK.toLong()).toInt()
                            pull.readInto(diff, n)
                            out.write(diff, 0, n)
                            left -= n
                        }
                        newPos += y
                        oldPos += z
                    }
                    out.flush()
                }
            }
        }
    }
}
