package com.github.dm17ryk.smartaikeyboard.engine.pack

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/** The catalogue fixture (#936, src/test/resources/catalog), signed by tools/packs/catalog.py with a throw-away key. */
object TestCatalog {
    private val dir = File(TestData.resourceDir, "catalog")

    val bytes: ByteArray get() = File(dir, "catalog.json").readBytes()
    val signature: ByteArray get() = File(dir, "catalog.json.sig").readBytes()
    val publicKey: String get() = File(dir, "test_key.pub").readText().trim()

    /** [bytes] signed with the test key. */
    fun sign(bytes: ByteArray): ByteArray {
        val pem = File(dir, "test_key.pem").readText().substringAfter("-----BEGIN PRIVATE KEY-----").substringBefore("-----END")
        val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(Base64.getMimeDecoder().decode(pem)))
        return Signature.getInstance("SHA256withECDSA").run {
            initSign(key)
            update(bytes)
            sign()
        }
    }
}
