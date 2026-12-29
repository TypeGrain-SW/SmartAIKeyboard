package com.github.dm17ryk.smartaikeyboard.engine.pack

import java.io.InputStream
import java.security.MessageDigest

/** Whether a downloaded zip is the one the signed catalogue lists (#936). Asked before it is opened as a zip. */
object PackVerifier {
    enum class Result { OK, WRONG_SIZE, WRONG_HASH }

    /** Checks all of [zip] against [entry]; reads at most one byte more than its size. The caller closes [zip]. */
    fun check(zip: InputStream, entry: CatalogEntry): Result {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1 shl 16)
        var left = entry.size
        while (true) {
            // One byte past the end shows a file that goes on.
            val n = zip.read(buffer, 0, minOf(buffer.size.toLong(), left + 1).toInt())
            if (n < 0) break
            if (n > left) return Result.WRONG_SIZE
            left -= n
            digest.update(buffer, 0, n)
        }
        if (left != 0L) return Result.WRONG_SIZE
        val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
        return if (sha256 == entry.sha256) Result.OK else Result.WRONG_HASH
    }
}
