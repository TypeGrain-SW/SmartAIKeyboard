package com.github.dm17ryk.smartaikeyboard.engine.pack

import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * The signature of the pack catalogue (#936): ECDSA P-256 with SHA-256 over the exact bytes of
 * catalog.json, in catalog.json.sig (DER, as `openssl dgst -sign` writes it). The platform's own
 * classes check it on every Android version the app runs on. [PackCatalog.read] asks here before it
 * parses a byte.
 */
object CatalogSignature {
    /**
     * The public keys a catalogue may be signed with, one line each as `tools/packs/catalog.py public`
     * prints it. Two at once only while one key replaces another.
     *
     * The one key was made by the owner on 2026-12-29 (#1039); its private half is a file with a password
     * that only the owner has. Only the public half ever goes here. Never the test key of
     * src/test/resources/catalog: its private half is in the repository, so anyone could sign with it
     * (a unit test checks).
     */
    val KEYS: List<String> = listOf(
        "3059301306072a8648ce3d020106082a8648ce3d03010703420004" +
            "f1415d747a213b6f3343cbb22aeb234973a21b8bb8732b755b77bdb20bbc4bb2" +
            "1a7399371d569c0e1451b0b80e1b76524e99d6109b9fa8839dff216a0b4983a6",
    )

    /** A P-256 signature is at most 72 bytes in DER: a longer file is refused unread. */
    const val MAX_BYTES = 72

    /** Whether [signature] is one of [bytes] by any of [keys]. False for no keys and for a broken signature. */
    internal fun verify(bytes: ByteArray, signature: ByteArray, keys: List<String>): Boolean {
        if (signature.isEmpty() || signature.size > MAX_BYTES) return false
        return keys.any { key ->
            try {
                Signature.getInstance("SHA256withECDSA").run {
                    initVerify(publicKey(key))
                    update(bytes)
                    verify(signature)
                }
            } catch (e: GeneralSecurityException) {
                false
            }
        }
    }

    /**
     * The key of one line of [KEYS]: the hex of its X.509 form, always with [P256_HEADER], so a key of
     * another curve or kind is never used.
     *
     * @throws GeneralSecurityException when it is no such key.
     */
    internal fun publicKey(hex: String): PublicKey {
        if (hex.length != KEY_HEX_LENGTH || !hex.startsWith(P256_HEADER) || hex.any { it !in '0'..'9' && it !in 'a'..'f' }) {
            throw GeneralSecurityException("not a P-256 public key in lower-case hex")
        }
        val der = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(der))
    }

    /** What the X.509 form of every P-256 key starts with: an EC key, the curve prime256v1, an uncompressed point. */
    private const val P256_HEADER = "3059301306072a8648ce3d020106082a8648ce3d03010703420004"

    /** The header, then the point's two coordinates of 32 bytes. */
    private const val KEY_HEX_LENGTH = P256_HEADER.length + 2 * 64
}
