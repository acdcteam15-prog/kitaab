package com.pdfreader.app.update

import java.io.File

/** Shared helpers of the updater tests (pure JVM). */
object UpdateTestSupport {
    /** Two patches made by the real patch maker used by the GitHub build (bsdiff4 + the same writer as release.yml). */
    const val SMALL_PATCH_HEX =
        "41495944310a311700000000000078daedd2b10980301085e168a5a5e002192043184c1194444c40b281435a3a8c630866052d82ff07c73db8ee71472d1e5d5ea21740d9b4f75352ce6c4aa768829457930f7b45390000e01fac0b668d6654844fc3d9e6be175e0e0000a07871b0f39b7303873584eb"

    /** A patch from AIy's own tests (the reference maker). If it stops working, small updates are broken. */
    const val AIY_GOLDEN_HEX =
        "41495944310a24e203000000000078daedd8a10dc2501080e1571c8a25b0a4091b3450f11252513a0202c908558c4082" +
        "ab2d3b3000b3d490a60e43608812d2ef13f7fb7377cf380b1fcd220013d3f6697d0f9bd36379b876f3e3edb52e2fb602" +
        "000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000" +
        "000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000" +
        "000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000030" +
        "be58ecf3b2cab7aaaaaaaaaaaaaafabb36e7e47ba70f895f050000000000000000000000000000000000000000000000" +
        "000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000" +
        "00000000000000000000000000000000000000000000000000fc8b2a8bbb9531a9f106c07b33a5"

    fun hex(h: String): ByteArray = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    fun oldByte(i: Int): Int = (((i.toLong() * 2654435761L) shr 13) and 0xff).toInt()

    /** The "installed APK" used with [SMALL_PATCH_HEX] (6000 bytes). */
    fun smallOld(): ByteArray = ByteArray(6000) { oldByte(it).toByte() }

    /** The "new APK" that [SMALL_PATCH_HEX] builds from [smallOld]. */
    fun smallNew(): ByteArray {
        val old = smallOld()
        val out = java.io.ByteArrayOutputStream()
        out.write(old, 0, 700)
        out.write("BOOKY-NEW-BYTES!!".toByteArray())
        out.write(old, 720, 3000 - 720)
        repeat(40) { out.write("INSERTED-".toByteArray()) }
        out.write(old, 3000, 5500 - 3000)
        repeat(20) { out.write("TAIL".toByteArray()) }
        return out.toByteArray()
    }

    fun sha(b: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    fun tempDir(): File = java.nio.file.Files.createTempDirectory("booky_upd").toFile()

    /** Runs [block] with a fresh temp folder and removes it afterwards. */
    fun <T> withDir(block: (File) -> T): T {
        val d = tempDir()
        try {
            return block(d)
        } finally {
            d.deleteRecursively()
        }
    }

    /** True when [block] throws an exception of type [T]. */
    inline fun <reified T : Throwable> throwsA(block: () -> Unit): Boolean = try {
        block()
        false
    } catch (e: Throwable) {
        e is T
    }
}
