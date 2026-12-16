package com.github.dm17ryk.smartaikeyboard.update

import java.io.File
import java.security.MessageDigest

/**
 * The check of a downloaded update against the `.sha256sum` file release.yml publishes next to its APK
 * (#335): `sha256sum` output, "<hash>  <file name>". The APK is installed only on [Verdict.OK].
 */
object ApkChecksum {
    enum class Verdict {
        /** The file's SHA-256 is the one published for it. */
        OK,
        /** The file is not what was published (a broken or changed download). */
        MISMATCH,
        /** The checksum file names no hash for this APK. */
        NO_HASH,
    }

    private val HASH = Regex("[0-9a-fA-F]{64}")

    fun verify(apk: File, checksumFile: String, apkName: String): Verdict {
        val expected = expected(checksumFile, apkName) ?: return Verdict.NO_HASH
        return if (sha256(apk) == expected) Verdict.OK else Verdict.MISMATCH
    }

    /**
     * The hash the checksum file gives for [apkName], in lowercase: from a `sha256sum` line for that
     * name (text or binary form, with or without a folder), or a file that is only a hash.
     */
    fun expected(checksumFile: String, apkName: String): String? {
        for (raw in checksumFile.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val hash = line.substringBefore(' ')
            if (!HASH.matches(hash)) continue
            val name = line.substringAfter(' ', "").trim().removePrefix("*").substringAfterLast('/')
            if (name.isEmpty() || name == apkName) return hash.lowercase()
        }
        return null
    }

    /** The SHA-256 of [file] in lowercase hex, read in pieces. */
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private const val BUFFER = 64 * 1024
}
