package com.github.dm17ryk.smartaikeyboard.backup

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The backup file (#58): its two kinds, the checks on reading, and the key derivation. Robolectric:
 * org.json. Conscrypt off: the JVM's own JCE provider does the AES-GCM and HMAC, as the phone's does
 * (Robolectric's Conscrypt jar is unsigned, so the JVM's JCE refuses it for Mac and Cipher).
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class BackupFileTest {

    private val schema = BackupSchema { file, key ->
        when ("$file/$key") {
            "typing/autocorrect" -> PrefType.STRING
            "typing/learn_from_typing" -> PrefType.BOOLEAN
            "sound/volume_pct" -> PrefType.INT
            "typing/stamp" -> PrefType.LONG
            else -> null
        }
    }

    private val data = BackupData(
        appVersionCode = 10203,
        appVersionName = "1.2.3",
        createdAt = 1_767_268_800_000L,
        settings = mapOf(
            "typing" to mapOf("autocorrect" to "STRONG", "learn_from_typing" to false, "stamp" to 1_700_000_000_000L),
            "sound" to mapOf("volume_pct" to 35),
        ),
        words = mapOf("en" to "learned-words v1\nw\thello\tt\t3\t1\t2\t0\n", "he" to "learned-words v1\nw\tשלום\tt\t1\t1\t1\t1\n"),
        learned = mapOf("ru" to "personal-model v1\nb\t0.0\nw\tпривет\t2.0\n"),
    )

    @Test
    fun `a file without a password is a zip that reads back the same`() {
        val bytes = BackupFile.write(data, password = null)
        assertFalse(BackupFile.isEncrypted(bytes))
        assertEquals("PK", String(bytes, 0, 2, Charsets.US_ASCII))
        assertEquals(data, BackupFile.read(bytes, null, schema))
        // A plain zip anyone can open: the words are readable in it, as the page warns.
        assertTrue(entryText(bytes).contains("hello"))
    }

    @Test
    fun `a file with a password reads back the same, and only with that password`() {
        val password = "кот שלום 42".toCharArray()
        val bytes = BackupFile.write(data, password.copyOf())
        assertTrue(BackupFile.isEncrypted(bytes))
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("hello"))
        assertEquals(data, BackupFile.read(bytes, password, schema))
        assertProblem(BackupProblem.WRONG_PASSWORD) { BackupFile.read(bytes, "кот שלום 43".toCharArray(), schema) }
        assertProblem(BackupProblem.WRONG_PASSWORD) { BackupFile.read(bytes, CharArray(0), schema) }
        assertProblem(BackupProblem.NEEDS_PASSWORD) { BackupFile.read(bytes, null, schema) }
    }

    @Test
    fun `the encrypted header holds the format, the iterations, a fresh salt and IV`() {
        val a = BackupFile.write(data, "pw".toCharArray())
        val b = BackupFile.write(data, "pw".toCharArray())
        assertEquals("TGBACKUP", String(a, 0, 8, Charsets.US_ASCII))
        assertEquals(1, a[8].toInt())
        assertEquals(1, a[9].toInt())
        val iterations = ((a[10].toInt() and 0xFF) shl 24) or ((a[11].toInt() and 0xFF) shl 16) or
            ((a[12].toInt() and 0xFF) shl 8) or (a[13].toInt() and 0xFF)
        assertEquals(BackupFile.ITERATIONS, iterations)
        assertFalse("salt and IV are random", a.copyOfRange(14, 42).contentEquals(b.copyOfRange(14, 42)))
    }

    @Test
    fun `a changed byte anywhere in an encrypted file is a wrong password or a damaged file`() {
        val password = "pw".toCharArray()
        val bytes = BackupFile.write(data, password.copyOf())
        // In the salt, the IV, the ciphertext and the tag (the header is the GCM additional data).
        for (at in listOf(20, 35, 60, bytes.size - 1)) {
            val changed = bytes.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            assertProblem(BackupProblem.WRONG_PASSWORD) { BackupFile.read(changed, password, schema) }
        }
    }

    @Test
    fun `truncated and corrupt files are refused`() {
        val plain = BackupFile.write(data, null)
        assertProblem(BackupProblem.DAMAGED) { BackupFile.read(plain.copyOf(plain.size / 2), null, schema) }
        val encrypted = BackupFile.write(data, "pw".toCharArray())
        assertProblem(BackupProblem.WRONG_PASSWORD) { BackupFile.read(encrypted.copyOf(encrypted.size - 5), "pw".toCharArray(), schema) }
        assertProblem(BackupProblem.DAMAGED) { BackupFile.read(encrypted.copyOf(30), "pw".toCharArray(), schema) }
        assertProblem(BackupProblem.NOT_A_BACKUP) { BackupFile.read("hello".toByteArray(), null, schema) }
        assertProblem(BackupProblem.NOT_A_BACKUP) { BackupFile.read(ByteArray(0), null, schema) }
        assertProblem(BackupProblem.DAMAGED) { BackupFile.read(zipOf(BackupFile.ENTRY to "{not json"), null, schema) }
        assertProblem(BackupProblem.DAMAGED) { BackupFile.read(zipOf("other.txt" to "x"), null, schema) }
    }

    @Test
    fun `missing fields and values of the wrong type make the file damaged`() {
        val good = JSONObject(entryText(BackupFile.write(data, null)))
        listOf("format", "app", "created", "settings", "words", "learned").forEach { field ->
            val broken = JSONObject(good.toString()).apply { remove(field) }
            assertProblem(BackupProblem.DAMAGED, field) { BackupFile.read(zipOf(BackupFile.ENTRY to broken.toString()), null, schema) }
        }
        val wrongType = JSONObject(good.toString()).apply {
            getJSONObject("settings").getJSONObject("typing").put("learn_from_typing", JSONObject().put("string", "yes"))
        }
        assertProblem(BackupProblem.DAMAGED) { BackupFile.read(zipOf(BackupFile.ENTRY to wrongType.toString()), null, schema) }
        val notText = JSONObject(good.toString()).apply { getJSONObject("words").put("en", 5) }
        assertProblem(BackupProblem.DAMAGED) { BackupFile.read(zipOf(BackupFile.ENTRY to notText.toString()), null, schema) }
        // A language code that would be a path is never a file name.
        val path = JSONObject(good.toString()).apply { getJSONObject("learned").put("../../shared_prefs/x", "a") }
        assertProblem(BackupProblem.DAMAGED) { BackupFile.read(zipOf(BackupFile.ENTRY to path.toString()), null, schema) }
        val outOfInt = JSONObject(good.toString()).apply {
            getJSONObject("settings").getJSONObject("sound").put("volume_pct", JSONObject().put("int", 5_000_000_000L))
        }
        assertProblem(BackupProblem.DAMAGED) { BackupFile.read(zipOf(BackupFile.ENTRY to outOfInt.toString()), null, schema) }
    }

    @Test
    fun `unknown fields, files and keys are skipped`() {
        val json = JSONObject(entryText(BackupFile.write(data, null))).apply {
            put("future", JSONObject().put("x", 1))
            getJSONObject("app").put("buildTime", 5)
            getJSONObject("settings").put("app_languages", JSONObject().put("app:com.chat", JSONObject().put("string", "he")))
            getJSONObject("settings").getJSONObject("typing").put("new_key", JSONObject().put("float", 1.5))
            getJSONObject("settings").getJSONObject("typing").put("debug_token", JSONObject().put("string", "secret"))
        }
        val read = BackupFile.read(zipOf(BackupFile.ENTRY to json.toString(), "notes.txt" to "hi"), null, schema)
        assertEquals(data, read)
    }

    @Test
    fun `a newer format is refused before anything else is read`() {
        val newer = JSONObject().put("format", BackupFile.FORMAT + 1).put("everything", "different")
        assertProblem(BackupProblem.NEWER_FORMAT) { BackupFile.read(zipOf(BackupFile.ENTRY to newer.toString()), null, schema) }
        val encrypted = BackupFile.write(data, "pw".toCharArray()).also { it[8] = 2 }
        assertProblem(BackupProblem.NEWER_FORMAT) { BackupFile.read(encrypted, "pw".toCharArray(), schema) }
    }

    @Test
    fun `oversized files are refused`() {
        val small = BackupFile.Limits(fileBytes = 1000, unzippedBytes = 4000, textChars = 100, languages = 2)
        val big = data.copy(words = mapOf("en" to "learned-words v1\n" + "w\tword\tt\t1\t1\t1\t0\n".repeat(500)))
        val bytes = BackupFile.write(big, null)
        assertProblem(BackupProblem.TOO_LARGE) { BackupFile.read(bytes, null, schema, small) }
        // A zip bomb: small on disk, huge unzipped.
        val bomb = zipOf(BackupFile.ENTRY to " ".repeat(100_000))
        assertTrue(bomb.size < 1000)
        assertProblem(BackupProblem.TOO_LARGE) { BackupFile.read(bomb, null, schema, small) }
        assertProblem(BackupProblem.TOO_LARGE) { BackupFile.read(BackupFile.write(big, null), null, schema, small.copy(fileBytes = 1_000_000, unzippedBytes = 1_000_000)) }
        val many = data.copy(words = mapOf("en" to "", "ru" to "", "he" to ""))
        assertProblem(BackupProblem.TOO_LARGE) { BackupFile.read(BackupFile.write(many, null), null, schema, small.copy(fileBytes = 10_000, unzippedBytes = 10_000)) }
        assertProblem(BackupProblem.TOO_LARGE) { BackupFile.readAll(ByteArrayInputStream(ByteArray(2000)), limit = 1000) }
        assertEquals(1000, BackupFile.readAll(ByteArrayInputStream(ByteArray(1000)), limit = 1000).size)
    }

    @Test
    fun `iterations outside the accepted range are refused`() {
        val bytes = BackupFile.write(data, "pw".toCharArray())
        val few = bytes.copyOf().also { it[10] = 0; it[11] = 0; it[12] = 0; it[13] = 10 }
        assertProblem(BackupProblem.DAMAGED) { BackupFile.read(few, "pw".toCharArray(), schema) }
        val many = bytes.copyOf().also { it[10] = 0x7F }
        assertProblem(BackupProblem.DAMAGED) { BackupFile.read(many, "pw".toCharArray(), schema) }
    }

    @Test
    fun `PBKDF2 matches RFC 7914 and the JVM's own PBKDF2WithHmacSHA256`() {
        // RFC 7914, section 11: P = "passwd", S = "salt", c = 1 (the first 32 of its 64 bytes).
        assertEquals(
            "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc",
            hex(Pbkdf2.sha256("passwd".toCharArray(), "salt".toByteArray(), 1)),
        )
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        for ((password, iterations) in listOf("password" to 2, "кот שלום 🙂" to 1000, "x" to 4096)) {
            val jvm = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256)).encoded
            assertArrayEquals(password, jvm, Pbkdf2.sha256(password.toCharArray(), salt, iterations))
        }
    }

    @Test
    fun `the key derivation time on this JVM is printed`() {
        val started = System.nanoTime()
        Pbkdf2.sha256("a long backup password".toCharArray(), ByteArray(16), BackupFile.ITERATIONS)
        val ms = (System.nanoTime() - started) / 1_000_000
        println("PBKDF2-HMAC-SHA256, ${BackupFile.ITERATIONS} iterations: $ms ms on this JVM")
        assertTrue("$ms ms", ms < 30_000)
    }

    private fun assertProblem(expected: BackupProblem, what: String = "", block: () -> Unit) {
        try {
            block()
            fail("expected $expected $what")
        } catch (e: BackupException) {
            assertEquals("${e.message} $what", expected, e.problem)
        }
    }

    private fun entryText(zip: ByteArray): String = ZipInputStream(ByteArrayInputStream(zip)).use { z ->
        generateSequence { z.nextEntry }.first { it.name == BackupFile.ENTRY }
        z.readBytes().toString(Charsets.UTF_8)
    }

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            entries.forEach { (name, text) ->
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray())
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
}
