package com.github.dm17ryk.smartaikeyboard.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A downloaded APK is installed only when its SHA-256 matches the release's .sha256sum file (#335). */
class ApkChecksumTest {

    @get:Rule
    val dir = TemporaryFolder()

    /** "abc" and its SHA-256, as `sha256sum` prints it. */
    private val content = "abc".toByteArray()
    private val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    private fun apk(bytes: ByteArray = content): File = dir.newFile("Typegrain-0.2.0.apk").apply { writeBytes(bytes) }

    @Test
    fun `the hash of a file is its SHA-256 in lowercase hex`() {
        assertEquals(hash, ApkChecksum.sha256(apk()))
    }

    @Test
    fun `a matching file passes`() {
        assertEquals(ApkChecksum.Verdict.OK, ApkChecksum.verify(apk(), "$hash  Typegrain-0.2.0.apk\n", "Typegrain-0.2.0.apk"))
    }

    @Test
    fun `a file that does not match is rejected`() {
        val tampered = apk("abd".toByteArray())
        assertEquals(ApkChecksum.Verdict.MISMATCH, ApkChecksum.verify(tampered, "$hash  Typegrain-0.2.0.apk\n", "Typegrain-0.2.0.apk"))
    }

    @Test
    fun `a checksum file with no hash for the APK is rejected`() {
        val file = apk()
        assertEquals(ApkChecksum.Verdict.NO_HASH, ApkChecksum.verify(file, "", "Typegrain-0.2.0.apk"))
        assertEquals(ApkChecksum.Verdict.NO_HASH, ApkChecksum.verify(file, "not a hash\n", "Typegrain-0.2.0.apk"))
        assertEquals(ApkChecksum.Verdict.NO_HASH, ApkChecksum.verify(file, "$hash  Other.apk\n", "Typegrain-0.2.0.apk"))
    }

    @Test
    fun `the expected hash is read from sha256sum's text and binary forms, or a bare hash`() {
        assertEquals(hash, ApkChecksum.expected("$hash  Typegrain-0.2.0.apk\n", "Typegrain-0.2.0.apk"))
        assertEquals(hash, ApkChecksum.expected("$hash *Typegrain-0.2.0.apk\r\n", "Typegrain-0.2.0.apk"))
        assertEquals(hash, ApkChecksum.expected(hash.uppercase(), "Typegrain-0.2.0.apk"))
        assertEquals(hash, ApkChecksum.expected("$hash  ./dist/Typegrain-0.2.0.apk", "Typegrain-0.2.0.apk"))
        assertNull(ApkChecksum.expected(hash.dropLast(1), "Typegrain-0.2.0.apk"))
    }
}
