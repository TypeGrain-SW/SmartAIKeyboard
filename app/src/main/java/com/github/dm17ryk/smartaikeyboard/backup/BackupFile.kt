package com.github.dm17ryk.smartaikeyboard.backup

import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The type of one stored setting, and its tag in the backup's JSON. */
enum class PrefType(val tag: String) {
    BOOLEAN("boolean"),
    INT("int"),
    LONG("long"),
    STRING("string");

    /** Whether [value], as SharedPreferences gives it, is of this type. */
    fun accepts(value: Any?): Boolean = when (this) {
        BOOLEAN -> value is Boolean
        INT -> value is Int
        LONG -> value is Long
        STRING -> value is String
    }
}

/** Which settings a backup may hold: the type of [key] in the SharedPreferences [file], or null for one it never holds. */
fun interface BackupSchema {
    fun typeOf(file: String, key: String): PrefType?
}

/**
 * What a backup holds (#58): the settings, by SharedPreferences file and key, the saved words
 * (files/userdict/<lang>.txt) and what was learned from typing (files/personal/<lang>.txt), each as
 * the text of its file. [BackupContents] says which settings go in and which never do.
 */
data class BackupData(
    val appVersionCode: Long,
    val appVersionName: String,
    /** When the backup was made, epoch ms. */
    val createdAt: Long,
    /** File -> key -> value: a Boolean, Int, Long or String, as [PrefType] says. */
    val settings: Map<String, Map<String, Any>>,
    /** Language code -> the text of its saved-words file. */
    val words: Map<String, String>,
    /** Language code -> the text of its personal model file. */
    val learned: Map<String, String>,
)

/** Why a file could not be read as a backup, or why a restore could not be made; nothing was changed. */
enum class BackupProblem {
    /** Neither a backup zip nor an encrypted backup. */
    NOT_A_BACKUP,
    /** A backup, but broken: a bad zip, bad JSON, a missing field, a value of the wrong type. */
    DAMAGED,
    /** Encrypted, and no password was given. */
    NEEDS_PASSWORD,
    /** Encrypted, and the password did not open it: a wrong password, or a damaged file (GCM cannot tell them apart). */
    WRONG_PASSWORD,
    /** Over the size limits ([BackupFile.Limits]). */
    TOO_LARGE,
    /** Made by a newer version of the format: this app cannot read it safely. */
    NEWER_FORMAT,
    /** The file was read, but the phone could not write the restore; everything was put back. */
    NOT_WRITTEN,
    /**
     * The learned words on the phone could not be read (#751): the personal store cannot be used this
     * run, failed to read them, or a text file of an older version could not be taken in. Nothing was
     * saved or changed; free space or a restart of the phone may help.
     */
    WORDS_UNREADABLE,
}

class BackupException(val problem: BackupProblem, detail: String, cause: Throwable? = null) : IOException(detail, cause)

/**
 * The backup file (#58), format 1. One file, of one of two kinds, told apart by its first bytes:
 *
 * **Without a password: a zip** (it starts with `PK`) holding one entry, `backup.json`, in UTF-8.
 * Anyone who opens the file can read the words in it; the page says so before saving.
 *
 * **With a password: an encrypted zip**, the same zip sealed with AES-256-GCM behind a 42-byte header:
 *
 * | Bytes | What |
 * |---|---|
 * | 0-7 | `TGBACKUP` in ASCII |
 * | 8 | Container version: 1 (a higher one is refused as [BackupProblem.NEWER_FORMAT]) |
 * | 9 | Key derivation: 1 = PBKDF2-HMAC-SHA256 over the password's UTF-8 bytes |
 * | 10-13 | Iterations, big-endian: [ITERATIONS] when written; [MIN_ITERATIONS]..[MAX_ITERATIONS] accepted |
 * | 14-29 | Salt: 16 random bytes |
 * | 30-41 | GCM IV (nonce): 12 random bytes |
 * | 42- | The zip, encrypted, then the 16-byte GCM tag |
 *
 * The 256-bit key is PBKDF2 of the password with the salt; the header is the GCM additional data, so
 * a changed header fails like a wrong password. Only javax.crypto is used.
 *
 * **backup.json:**
 * ```
 * {
 *   "format": 1,
 *   "app": { "versionCode": 10203, "versionName": "1.2.3" },
 *   "created": 1767268800000,
 *   "settings": { "<prefs file>": { "<key>": { "<type tag>": <value> } } },
 *   "words":    { "<lang>": "<text of files/userdict/<lang>.txt>" },
 *   "learned":  { "<lang>": "<text of files/personal/<lang>.txt>" }
 * }
 * ```
 * Type tags are [PrefType.tag]: `boolean`, `int`, `long`, `string`. A `format` above [FORMAT] is
 * refused as [BackupProblem.NEWER_FORMAT] before anything else is read.
 *
 * **Reading checks everything and loads nothing**: the file and unzipped sizes, the zip, the JSON,
 * every required field and its type, the language codes (letters, digits, `-` and `_`, so never a path)
 * and the text sizes. Settings the [BackupSchema] does not know (another file, another key) and
 * unknown JSON fields are skipped; a known setting of the wrong type makes the whole file
 * [BackupProblem.DAMAGED]. The texts are only text here: [BackupContents.plan] parses them with the
 * keyboard's own readers and writes them anew before anything on the phone changes.
 */
object BackupFile {
    const val FORMAT = 1
    /** The zip's one entry. */
    const val ENTRY = "backup.json"

    /** PBKDF2 iterations written (OWASP's 2023 figure for PBKDF2-HMAC-SHA256). */
    const val ITERATIONS = 600_000
    /** Fewer is refused: a file must not be opened with a weaker key than this app makes. */
    const val MIN_ITERATIONS = 100_000
    /** More is refused: a crafted file must not keep the phone busy for minutes. */
    const val MAX_ITERATIONS = 10_000_000

    private val MAGIC = "TGBACKUP".toByteArray(Charsets.US_ASCII)
    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private const val CONTAINER_VERSION: Byte = 1
    private const val KDF_PBKDF2_SHA256: Byte = 1
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val HEADER_BYTES = 8 + 1 + 1 + 4 + SALT_BYTES + IV_BYTES
    private const val CIPHER = "AES/GCM/NoPadding"

    /** Language codes: a letter, then letters, digits, '-' or '_'; never a dot or a slash. */
    private val LANG = Regex("[A-Za-z][A-Za-z0-9_-]{0,15}")

    /** How much a backup may hold: far above a real one, low enough for a phone's memory. */
    data class Limits(
        val fileBytes: Int = 16 * MIB,
        val unzippedBytes: Int = 24 * MIB,
        /** Characters of one language's text (a personal model is a few MB at its own limits). */
        val textChars: Int = 8 * MIB,
        val stringChars: Int = 64 * 1024,
        val languages: Int = 64,
        val zipEntries: Int = 16,
    )

    /** Whether [bytes] are an encrypted backup: a password is needed to read them. */
    fun isEncrypted(bytes: ByteArray): Boolean = bytes.startsWith(MAGIC)

    /** Reads all of [input], refusing more than [limit] bytes as [BackupProblem.TOO_LARGE]. */
    fun readAll(input: InputStream, limit: Int = Limits().fileBytes): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(BUFFER)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > limit) throw BackupException(BackupProblem.TOO_LARGE, "over $limit bytes")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /**
     * The backup file of [data]: a zip, or with a non-empty [password] the encrypted zip. [password] is
     * not cleared here; the caller does that.
     */
    fun write(
        data: BackupData,
        password: CharArray?,
        random: SecureRandom = SecureRandom(),
        iterations: Int = ITERATIONS,
    ): ByteArray {
        val zip = zip(encode(data).toByteArray(Charsets.UTF_8))
        if (password == null || password.isEmpty()) return zip
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "iterations out of range" }
        return encrypt(zip, password, random, iterations)
    }

    /** Reads and checks a backup file; throws [BackupException] on any problem. */
    fun read(bytes: ByteArray, password: CharArray?, schema: BackupSchema, limits: Limits = Limits()): BackupData {
        if (bytes.size > limits.fileBytes) throw BackupException(BackupProblem.TOO_LARGE, "file over ${limits.fileBytes} bytes")
        val zip = when {
            bytes.startsWith(MAGIC) -> {
                if (password == null) throw BackupException(BackupProblem.NEEDS_PASSWORD, "encrypted")
                decrypt(bytes, password)
            }
            bytes.startsWith(ZIP_MAGIC) -> bytes
            else -> throw BackupException(BackupProblem.NOT_A_BACKUP, "unknown file")
        }
        return decode(unzip(zip, limits), schema, limits)
    }

    // ------------------------------------------------------------------ JSON

    private fun encode(data: BackupData): String {
        val settings = JSONObject()
        data.settings.forEach { (file, values) ->
            val keys = JSONObject()
            values.forEach { (key, value) -> keys.put(key, JSONObject().put(typeOf(value).tag, value)) }
            settings.put(file, keys)
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("app", JSONObject().put("versionCode", data.appVersionCode).put("versionName", data.appVersionName))
            .put("created", data.createdAt)
            .put("settings", settings)
            .put("words", JSONObject(data.words))
            .put("learned", JSONObject(data.learned))
            .toString()
    }

    private fun typeOf(value: Any): PrefType =
        PrefType.entries.firstOrNull { it.accepts(value) } ?: throw IllegalArgumentException("not a setting value: ${value.javaClass}")

    private fun decode(json: String, schema: BackupSchema, limits: Limits): BackupData {
        val root = try {
            JSONObject(json)
        } catch (e: JSONException) {
            throw damaged("not JSON", e)
        }
        val format = whole(root.opt("format")) ?: throw damaged("no format")
        if (format > FORMAT) throw BackupException(BackupProblem.NEWER_FORMAT, "format $format")
        if (format < 1) throw damaged("format $format")
        val app = root.optJSONObject("app") ?: throw damaged("no app")
        val versionCode = whole(app.opt("versionCode")) ?: throw damaged("no versionCode")
        val versionName = (app.opt("versionName") ?: "") as? String ?: throw damaged("versionName")
        val created = whole(root.opt("created")) ?: throw damaged("no created")
        return BackupData(
            appVersionCode = versionCode,
            appVersionName = versionName.take(limits.stringChars),
            createdAt = created,
            settings = settings(root.optJSONObject("settings") ?: throw damaged("no settings"), schema, limits),
            words = texts(root.optJSONObject("words") ?: throw damaged("no words"), limits),
            learned = texts(root.optJSONObject("learned") ?: throw damaged("no learned"), limits),
        )
    }

    private fun settings(json: JSONObject, schema: BackupSchema, limits: Limits): Map<String, Map<String, Any>> {
        val out = LinkedHashMap<String, Map<String, Any>>()
        json.keys().forEach { file ->
            val keys = json.optJSONObject(file) ?: throw damaged("settings $file")
            val values = LinkedHashMap<String, Any>()
            keys.keys().forEach { key ->
                val type = schema.typeOf(file, key) ?: return@forEach // not one this app backs up: skipped
                values[key] = value(type, keys.opt(key), limits) ?: throw damaged("$file/$key is not a ${type.tag}")
            }
            if (values.isNotEmpty()) out[file] = values
        }
        return out
    }

    private fun value(type: PrefType, tagged: Any?, limits: Limits): Any? {
        val v = (tagged as? JSONObject)?.opt(type.tag) ?: return null
        return when (type) {
            PrefType.BOOLEAN -> v as? Boolean
            PrefType.INT -> whole(v)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
            PrefType.LONG -> whole(v)
            PrefType.STRING -> (v as? String)?.takeIf { it.length <= limits.stringChars }
        }
    }

    /** A whole JSON number (org.json reads it as Int or Long), else null. */
    private fun whole(v: Any?): Long? = when (v) {
        is Int -> v.toLong()
        is Long -> v
        else -> null
    }

    private fun texts(json: JSONObject, limits: Limits): Map<String, String> {
        if (json.length() > limits.languages) throw BackupException(BackupProblem.TOO_LARGE, "${json.length()} languages")
        val out = LinkedHashMap<String, String>()
        json.keys().forEach { lang ->
            if (!LANG.matches(lang)) throw damaged("language code")
            val text = json.opt(lang) as? String ?: throw damaged("text of $lang")
            if (text.length > limits.textChars) throw BackupException(BackupProblem.TOO_LARGE, "text of $lang")
            out[lang] = text
        }
        return out
    }

    /** Whether [lang] may name a language's file: the same rule as a backup's language codes. */
    fun isLanguageCode(lang: String): Boolean = LANG.matches(lang)

    // ------------------------------------------------------------------ zip

    private fun zip(json: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(ENTRY))
            zip.write(json)
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    /** The text of [ENTRY]; every entry counts towards [Limits.unzippedBytes], and none is written anywhere. */
    private fun unzip(bytes: ByteArray, limits: Limits): String {
        var json: ByteArray? = null
        var total = 0L
        var entries = 0
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                val buf = ByteArray(BUFFER)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (++entries > limits.zipEntries) throw BackupException(BackupProblem.TOO_LARGE, "$entries zip entries")
                    val wanted = entry.name == ENTRY
                    if (wanted && json != null) throw damaged("two $ENTRY")
                    val out = if (wanted) ByteArrayOutputStream() else null
                    while (true) {
                        val n = zip.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > limits.unzippedBytes) throw BackupException(BackupProblem.TOO_LARGE, "unzipped over ${limits.unzippedBytes}")
                        out?.write(buf, 0, n)
                    }
                    if (out != null) json = out.toByteArray()
                }
            }
        } catch (e: BackupException) {
            throw e
        } catch (e: IOException) {
            throw damaged("bad zip", e)
        } catch (e: IllegalArgumentException) {
            throw damaged("bad zip", e) // a malformed entry name
        }
        val found = json ?: throw damaged("no $ENTRY")
        val decoder = Charsets.UTF_8.newDecoder()
        return try {
            decoder.decode(java.nio.ByteBuffer.wrap(found)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            throw damaged("not UTF-8", e)
        }
    }

    // ------------------------------------------------------------------ encryption

    private fun encrypt(zip: ByteArray, password: CharArray, random: SecureRandom, iterations: Int): ByteArray {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val header = header(iterations, salt, iv)
        val key = Pbkdf2.sha256(password, salt, iterations)
        try {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(header)
            return header + cipher.doFinal(zip)
        } finally {
            key.fill(0)
        }
    }

    private fun decrypt(bytes: ByteArray, password: CharArray): ByteArray {
        if (bytes.size < HEADER_BYTES + TAG_BITS / 8) throw damaged("too short")
        val version = bytes[MAGIC.size]
        if (version > CONTAINER_VERSION) throw BackupException(BackupProblem.NEWER_FORMAT, "container $version")
        if (version != CONTAINER_VERSION || bytes[MAGIC.size + 1] != KDF_PBKDF2_SHA256) throw damaged("header")
        val iterations = ((bytes[10].toInt() and 0xFF) shl 24) or ((bytes[11].toInt() and 0xFF) shl 16) or
            ((bytes[12].toInt() and 0xFF) shl 8) or (bytes[13].toInt() and 0xFF)
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) throw damaged("iterations $iterations")
        if (password.isEmpty()) throw BackupException(BackupProblem.WRONG_PASSWORD, "empty password")
        val salt = bytes.copyOfRange(14, 14 + SALT_BYTES)
        val iv = bytes.copyOfRange(14 + SALT_BYTES, HEADER_BYTES)
        val key = Pbkdf2.sha256(password, salt, iterations)
        try {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(bytes, 0, HEADER_BYTES)
            return cipher.doFinal(bytes, HEADER_BYTES, bytes.size - HEADER_BYTES)
        } catch (e: GeneralSecurityException) {
            // AEADBadTagException: a wrong password and a changed byte look the same to GCM.
            throw BackupException(BackupProblem.WRONG_PASSWORD, "wrong password or damaged file", e)
        } finally {
            key.fill(0)
        }
    }

    private fun header(iterations: Int, salt: ByteArray, iv: ByteArray): ByteArray =
        MAGIC + byteArrayOf(
            CONTAINER_VERSION, KDF_PBKDF2_SHA256,
            (iterations ushr 24).toByte(), (iterations ushr 16).toByte(), (iterations ushr 8).toByte(), iterations.toByte(),
        ) + salt + iv

    private fun ByteArray.startsWith(prefix: ByteArray) =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

    private fun damaged(what: String, cause: Throwable? = null) = BackupException(BackupProblem.DAMAGED, what, cause)

    private const val MIB = 1024 * 1024
    private const val BUFFER = 64 * 1024
}
