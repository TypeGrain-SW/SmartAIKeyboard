package com.github.dm17ryk.smartaikeyboard.ime

import android.content.res.AssetManager
import com.github.dm17ryk.smartaikeyboard.engine.AssetSource
import com.github.dm17ryk.smartaikeyboard.engine.LanguageSource
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

/** The languages bundled with the app (#476): each read from the app's assets through an [AssetSource]. */
object BuiltInLanguages {
    /**
     * The source of [lang]; a language without assets reads as one with no files. With
     * [lexiconDir] (noBackupFilesDir/lexicons in the app), its compiled word list is mapped from a
     * copy there ([mapCopy], #644); without it the words are read from their text.
     */
    fun source(assets: AssetManager, lang: String, lexiconDir: File? = null): LanguageSource =
        AssetSource(
            lang, list = { folder -> assets.list(folder) }, openAsset = { path -> assets.open(path) },
            mapAsset = lexiconDir?.let { dir -> { path: String -> mapCopy(path, dir) { assets.open(path) } } },
        )

    /** Serialises the copies: two loads never write one file at once. */
    private val copyLock = Any()

    /**
     * Maps the compiled word list at [path] from its copy in [dir] (#644). The APK keeps the file
     * compressed (it shrinks to about a third), and a compressed asset cannot be mapped, so it is
     * copied out once: on the first load, and again after an update brings another file, told by
     * its header, which holds the CRC of all the rest ([LexiconFile]). The copy is written whole to
     * a temporary file and then renamed over the old one, so a load cut off leaves the old copy or
     * none, never half a file; [LexiconFile.open] checks the CRC of what it maps in any case.
     */
    internal fun mapCopy(path: String, dir: File, open: () -> InputStream): ByteBuffer = synchronized(copyLock) {
        val target = File(dir, path.substringAfterLast('/'))
        val header = open().use { readHeader(it) }
        val current = target.isFile && target.inputStream().use { readHeader(it) }.contentEquals(header)
        if (!current) {
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot make $dir")
            val tmp = File(dir, "${target.name}.tmp")
            open().use { input -> tmp.outputStream().use { out -> input.copyTo(out, COPY_BUFFER) } }
            // On Android a rename replaces the old copy in one step (a corrector still reading the old
            // one keeps its pages). Windows, where the JVM tests run, will not rename over a file.
            if (!tmp.renameTo(target) && !(target.delete() && tmp.renameTo(target))) {
                tmp.delete()
                throw IOException("cannot move the copy of $path into place")
            }
        }
        LexiconFile.map(target)
    }

    /** Deletes the copy of [lang]'s word list in [dir], so the next load copies it again (after it failed to open). */
    fun forgetCopy(lang: String, dir: File) {
        synchronized(copyLock) { File(dir, "$lang.${LexiconFile.EXTENSION}").delete() }
    }

    /** The first [LexiconFile.HEADER_SIZE] bytes of [input], or fewer when it is shorter. */
    private fun readHeader(input: InputStream): ByteArray {
        val bytes = ByteArray(LexiconFile.HEADER_SIZE)
        var n = 0
        while (n < bytes.size) {
            val read = input.read(bytes, n, bytes.size - n)
            if (read < 0) break
            n += read
        }
        return bytes.copyOf(n)
    }

    private const val COPY_BUFFER = 1 shl 16
}
