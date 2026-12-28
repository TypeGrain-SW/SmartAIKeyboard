package com.github.dm17ryk.smartaikeyboard.engine.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.security.MessageDigest

/** A downloaded zip is the one the signed catalogue lists, or it is not used (#936). */
class PackVerifierTest {

    private val zip = ByteArray(200_000) { (it * 31).toByte() }

    private fun entry(bytes: ByteArray) = CatalogEntry(
        id = "de", version = 1, minFormat = 1, name = "Deutsch", englishName = "German", size = bytes.size.toLong(),
        sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) },
        urls = listOf("https://packs.example/x.zip"),
    )

    private fun check(bytes: ByteArray) = PackVerifier.check(bytes.inputStream(), entry(zip))

    @Test
    fun `the listed zip is good`() {
        assertEquals(PackVerifier.Result.OK, check(zip))
        // Also when it comes in small pieces.
        val slow = object : InputStream() {
            val from = zip.inputStream()
            override fun read(): Int = from.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int = from.read(b, off, minOf(len, 1000))
        }
        assertEquals(PackVerifier.Result.OK, PackVerifier.check(slow, entry(zip)))
    }

    @Test
    fun `a shorter or a longer one has the wrong size`() {
        for (bytes in listOf(ByteArray(0), zip.copyOf(zip.size - 1), zip.copyOf(zip.size + 1), zip + zip)) {
            assertEquals(PackVerifier.Result.WRONG_SIZE, check(bytes))
        }
    }

    @Test
    fun `one changed byte is the wrong hash`() {
        for (i in listOf(0, 100_000, zip.size - 1)) {
            assertEquals(PackVerifier.Result.WRONG_HASH, check(zip.copyOf().also { it[i] = (it[i] + 1).toByte() }))
        }
    }

    @Test
    fun `a download without end is read one byte past the size at most`() {
        var read = 0L
        val endless = object : InputStream() {
            override fun read(): Int = 0.also { read++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int = len.also { read += len }
        }
        assertEquals(PackVerifier.Result.WRONG_SIZE, PackVerifier.check(endless, entry(zip)))
        assertTrue("$read", read <= zip.size + 1L)
    }
}
