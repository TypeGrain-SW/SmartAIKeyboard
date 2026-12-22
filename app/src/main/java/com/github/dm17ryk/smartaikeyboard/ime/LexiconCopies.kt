package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFormatException
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * The copies of the compiled word lists that the app maps (#644): [dir]/<lang>.lex, in
 * noBackupFilesDir. The APK keeps each file compressed (it shrinks to about a third), and a
 * compressed asset cannot be mapped, so it is copied out once and mapped from there.
 *
 * [stamp] tells one install of the app from the next (its last update time). Beside each copy:
 * - `<lang>.lex.checked` holds the stamp under which the copy was last read whole through a stream
 *   and its CRC found right ([LexiconFile.check]). Only then is the copy mapped without that pass
 *   ([LexiconFile.Mapped.bodyChecked]): a bad block of the storage shows in a stream as an
 *   IOException, but through a map it stops the app at every load.
 * - `<lang>.lex.failed` holds the stamp under which a checked copy still did not open ([failed]:
 *   another format version, other misspellings left out), or the APK's own file failed its check.
 *   Until the app changes, that language reads its words from the text ([readingText]): a new copy
 *   of the same file would not open either.
 *
 * A copy that could not be made (a full disk, an error of the storage) leaves no mark: it is not tried
 * again until the keyboard starts again ([LexiconCopies] lives as long as the keyboard), so not at
 * every load, and not never. A copy is not started when the disk could not take it and
 * [STORAGE_RESERVE] more.
 *
 * Every copy is written to a temporary file of its own, checked, and then renamed into place, so a
 * load cut off leaves the old copy or none, never half a file under the name.
 *
 * The copy of every bundled language used once is kept, up to about 51 MB for the three: the keyboard
 * cycles through all of them (it has no setting that switches one off), so a later switch maps it at
 * once instead of copying it again. [clean] removes the copies of languages the app no longer bundles.
 */
internal class LexiconCopies(
    private val dir: File,
    private val stamp: String,
    /** The bytes the disk under [dir] can still take; tests pass their own. */
    private val usableSpace: (File) -> Long = File::getUsableSpace,
    /** Told of each copy made: its file name, its size and how long the copy and its check took. */
    private val onCopied: (name: String, bytes: Long, ms: Long) -> Unit = { _, _, _ -> },
) {

    /** The copies that could not be made since the keyboard started (file names): not tried again. */
    private val notCopied = HashSet<String>()

    /**
     * There is no copy of a compiled word list to map, for a reason of the copies themselves (see
     * [LexiconCopies]): the caller reads the text, and does not mark the language [failed].
     */
    class Unavailable(message: String, cause: Throwable? = null) : IOException(message, cause)

    /**
     * The compiled word list at [path] in the assets, mapped from its copy here; [open] reads the
     * asset. The copy is made when there is none, when it is not the APK's file (another header, which
     * holds the CRC of all the rest, or another length), or when a stream check of it fails.
     *
     * @throws Unavailable when there is no copy that works: the caller reads the text.
     */
    fun map(path: String, open: () -> InputStream): LexiconFile.Mapped = synchronized(LOCK) {
        val name = path.substringAfterLast('/')
        if (read(File(dir, name + FAILED)) == stamp) throw Unavailable("$name did not open in this install before")
        if (name in notCopied) throw Unavailable("$name could not be copied since the keyboard started")
        try {
            val target = File(dir, name)
            val checked = File(dir, name + CHECKED)
            val header = open().use { readHeader(it) }
            val same = target.isFile && target.length() == LexiconFile.fileSize(header) &&
                target.inputStream().use { readHeader(it) }.contentEquals(header)
            if (!same || (read(checked) != stamp && !passes(target))) {
                checked.delete()
                val started = System.nanoTime()
                copy(path, target, LexiconFile.fileSize(header), open)
                onCopied(name, target.length(), (System.nanoTime() - started) / NANOS_PER_MS)
            }
            if (read(checked) != stamp) write(checked, stamp)
            LexiconFile.Mapped(LexiconFile.map(target), bodyChecked = true)
        } catch (e: LexiconFormatException) {
            // The APK's own file fails its check (another version, a bad CRC): so would every copy of it.
            markFailed(name)
            throw Unavailable("$name fails its check: ${e.message}", e)
        } catch (e: IOException) {
            // The asset unreadable, the disk full, a storage error: tried again at the next start.
            notCopied += name
            throw Unavailable("no copy of $name to map: ${e.message}", e)
        }
    }

    /**
     * The copy of [lang] was checked but still did not open (another format version, other misspellings
     * left out): a new copy of the same file would not either, so the text is read until the app changes.
     */
    fun failed(lang: String) = synchronized(LOCK) { markFailed("$lang.${LexiconFile.EXTENSION}") }

    /** The languages that read their text in this install ([failed] marks of this stamp). */
    fun readingText(): Set<String> = synchronized(LOCK) {
        dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(FAILED) && read(it) == stamp }
            .mapTo(HashSet()) { it.name.removeSuffix(FAILED).substringBefore('.') }
    }

    /**
     * Deletes everything in the folder but the copies of [keep] (file names, `ru.lex`) and their marks:
     * the temporary files of copies cut off, and the copies of languages the app no longer bundles.
     */
    fun clean(keep: Collection<String>) = synchronized(LOCK) {
        val kept = keep.flatMap { listOf(it, it + CHECKED, it + FAILED) }.toSet()
        dir.listFiles().orEmpty().filter { it.isFile && it.name !in kept }.forEach { it.delete() }
    }

    private fun markFailed(name: String) {
        File(dir, name).delete()
        File(dir, name + CHECKED).delete()
        write(File(dir, name + FAILED), stamp)
    }

    /**
     * Copies [path] ([bytes] long) to [target] through a temporary file, checked before it is renamed
     * into place.
     */
    private fun copy(path: String, target: File, bytes: Long, open: () -> InputStream) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot make $dir")
        // The old copy, replaced, gives its room back only after the rename.
        val room = usableSpace(dir)
        // A header too short to give a length (-1) is copied anyway: its check then says what is wrong.
        if (bytes >= 0 && room < bytes + STORAGE_RESERVE) throw IOException("no room for $bytes bytes: $room free")
        val tmp = File.createTempFile("${target.name}.", TMP, dir)
        try {
            open().use { input -> tmp.outputStream().use { out -> input.copyTo(out, COPY_BUFFER) } }
            tmp.inputStream().buffered(COPY_BUFFER).use { LexiconFile.check(it) }
            // On Android a rename replaces the old copy in one step (a corrector still reading the old
            // one keeps its pages). Windows, where the JVM tests run, will not rename over a file.
            if (!tmp.renameTo(target) && !(target.delete() && tmp.renameTo(target))) {
                throw IOException("cannot move the copy of $path into place")
            }
        } finally {
            tmp.delete() // gone already once renamed
        }
    }

    /** Whether [file] reads whole through a stream and its CRC is right. */
    private fun passes(file: File): Boolean = try {
        file.inputStream().buffered(COPY_BUFFER).use { LexiconFile.check(it) }
        true
    } catch (e: IOException) {
        false
    }

    private fun read(mark: File): String? = try {
        if (mark.isFile) mark.readText() else null
    } catch (e: IOException) {
        null
    }

    /** A torn write only leaves a mark that matches no stamp: the copy is checked again. */
    private fun write(mark: File, value: String) {
        try {
            mark.writeText(value)
        } catch (e: IOException) {
            mark.delete()
        }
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

    private companion object {
        /** Serialises the copies of every instance: two loads never write one file at once. */
        val LOCK = Any()
        const val CHECKED = ".checked"
        const val FAILED = ".failed"
        const val TMP = ".tmp"
        const val COPY_BUFFER = 1 shl 16
        /** Left free on the disk after a copy, for the rest of the phone: 16 MB. */
        const val STORAGE_RESERVE = 16L * 1024 * 1024
        const val NANOS_PER_MS = 1_000_000L
    }
}
