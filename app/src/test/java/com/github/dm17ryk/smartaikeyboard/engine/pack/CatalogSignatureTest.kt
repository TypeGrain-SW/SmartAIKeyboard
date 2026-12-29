package com.github.dm17ryk.smartaikeyboard.engine.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

/** The catalogue's signature (#936): only the exact bytes signed by a key of the list are believed. */
class CatalogSignatureTest {

    private val bytes = TestCatalog.bytes
    private val signature = TestCatalog.signature
    private val key = TestCatalog.publicKey

    private fun newKey(curve: String): String =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(curve)) }.generateKeyPair()
            .public.encoded.joinToString("") { "%02x".format(it) }

    @Test
    fun `the fixture signed by the tool is good`() {
        assertTrue(CatalogSignature.verify(bytes, signature, listOf(key)))
        assertTrue(CatalogSignature.verify(bytes, TestCatalog.sign(bytes), listOf(key)))
    }

    @Test
    fun `any changed byte, of the catalogue or of the signature, is refused`() {
        for (i in bytes.indices) {
            val changed = bytes.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertFalse("byte $i", CatalogSignature.verify(changed, signature, listOf(key)))
        }
        assertFalse(CatalogSignature.verify(bytes + ' '.code.toByte(), signature, listOf(key)))
        for (i in signature.indices) {
            val changed = signature.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertFalse("signature byte $i", CatalogSignature.verify(bytes, changed, listOf(key)))
        }
    }

    @Test
    fun `no signature, a cut one, a long one and one of zeros are refused`() {
        val zeros = byteArrayOf(0x30, 6, 2, 1, 0, 2, 1, 0) // r = s = 0, which a broken verifier takes
        for (bad in listOf(ByteArray(0), signature.copyOf(signature.size - 1), signature + ByteArray(100), ByteArray(72), zeros)) {
            assertFalse(CatalogSignature.verify(bytes, bad, listOf(key)))
        }
    }

    @Test
    fun `another key is refused, and any key of the list is enough`() {
        val other = newKey("secp256r1")
        assertFalse(CatalogSignature.verify(bytes, signature, listOf(other)))
        assertTrue(CatalogSignature.verify(bytes, signature, listOf(other, key)))
        assertTrue(CatalogSignature.verify(bytes, signature, listOf("broken", key)))
    }

    @Test
    fun `an empty list of keys refuses every catalogue`() {
        assertFalse(CatalogSignature.verify(bytes, signature, emptyList()))
    }

    @Test
    fun `the app has no key yet, so it takes no catalogue`() {
        // When the owner's real key is added, this list has its line, and the fixture is still refused.
        assertEquals(emptyList<String>(), CatalogSignature.KEYS)
        assertEquals(CatalogResult.BadSignature, PackCatalog.read(bytes.inputStream(), signature.inputStream(), 0))
    }

    @Test
    fun `the test key is not in the app's list, and every key there is a P-256 key`() {
        assertFalse(TestCatalog.publicKey in CatalogSignature.KEYS.map { it.trim().lowercase() })
        CatalogSignature.KEYS.forEach(CatalogSignature::publicKey)
    }

    @Test
    fun `only a P-256 key is a key`() {
        CatalogSignature.publicKey(key)
        for (bad in listOf("", "zz", key.uppercase(), key.dropLast(2), key + "00", key.dropLast(1) + "g", newKey("secp384r1"))) {
            try {
                CatalogSignature.publicKey(bad)
                fail(bad)
            } catch (e: GeneralSecurityException) {
                // refused, as it should be
            }
        }
    }
}
