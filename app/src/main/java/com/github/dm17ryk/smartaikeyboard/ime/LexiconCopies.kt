package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFormatException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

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
 * - `<lang>.lex.failed` holds the stamp under which a checked copy still did not open ([openFailed]:
 *   another format version, other misspellings left out), or the APK's own file failed its check.
 *   Until the app changes, no copy of it is made again, as a new copy of the same file would not
 *   open either: the language reads the APK's file into the heap ([notMapped], #698). When the
 *   APK's file is the damaged one, that read fails as well, once for the life of the process
 *   (CorrectorRepository), and the language types without corrections until an update.
 *
 * A copy that could not be made (a full disk, an error of the storage) leaves no mark: it is not tried
 * again until the keyboard starts again ([LexiconCopies] lives as long as the keyboard), so not at
 * every load, and not never. A copy is not started when the disk could not take it and the
 * room it leaves free ([reserve]: 2 % of the disk, at least 16 MB and at most 500 MB).
 *
 * Every copy is written to a temporary file of its own, checked, and then renamed into place, so a
 * load cut off leaves the old copy or none, never half a file under the name.
 *
 * The copy of every bundled language used once is kept, up to about 110 MB for the three with their
 * word pairs (#644 stage 2; each copy's room is checked from its own size in its header): the keyboard
 * cycles through all of them (it has no setting that switches one off), so a later switch maps it at
 * once instead of copying it again. [clean] removes the copies of languages the app no longer bundles.
 */
internal class LexiconCopies(
    private val dir: File,
    private val stamp: String,
    /** The bytes the disk under [dir] can still take; tests pass their own. */
    private val usableSpace: (File) -> Long = File::getUsableSpace,
    /** The size of the disk under [dir], which the room left free follows ([reserve]); tests pass their own. */
    private val totalSpace: (File) -> Long = File::getTotalSpace,
    /** Writes a new copy; a test passes one that spoils a byte, as a failing storage would. */
    private val writeTo: (File) -> OutputStream = { it.outputStream() },
    /** Told of each copy made: its file name, its size and how long the copy and its check took. */
    private val onCopied: (name: String, bytes: Long, ms: Long) -> Unit = { _, _, _ -> },
) {

    /** The copies that could not be made since the keyboard started (file names): not tried again. */
    private val notCopied: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * There is no copy of a compiled word list to map, for a reason of the copies themselves (see
     * [LexiconCopies]): the caller reads the APK's file into the heap, and does not call [openFailed].
     */
    class Unavailable(message: String, cause: Throwable? = null) : IOException(message, cause)

    /**
     * The compiled word list at [path] in the assets, mapped from its copy here; [open] reads the
     * asset. The copy is made when there is none, when it is not the APK's file (another header, which
     * holds the CRC of all the rest, or another length), or when a stream check of it fails.
     *
     * @throws Unavailable when there is no copy that works: the caller reads the APK's file into the heap.
     */
    fun map(path: String, open: () -> InputStream): LexiconFile.Mapped = alone(path.substringAfterLast('/')) { name ->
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
     * The copy of [lang] as it stands, for a reader that makes none (the Learned words page, #811): only one
     * the keyboard has read whole and found right in this install ([CHECKED]), so that mapping it is safe
     * without that pass; null when there is none.
     */
    fun checkedCopy(lang: String): File? = alone("$lang.${LexiconFile.EXTENSION}") { name ->
        File(dir, name).takeIf { it.isFile && read(File(dir, name + CHECKED)) == stamp && read(File(dir, name + FAILED)) != stamp }
    }

    /**
     * The checked copy of [lang] was mapped but could not be used. When it no longer passes its
     * stream check, the storage spoiled it since: the copy and its mark go, and the next load copies
     * it again. When it still passes and the open found a [formatError], the file itself is wrong for
     * this app (other misspellings left out): a new copy would not open either, so the APK's file is
     * read into the heap until the app changes. Any other error leaves the copy as it is.
     */
    fun openFailed(lang: String, formatError: Boolean) = alone("$lang.${LexiconFile.EXTENSION}") { name ->
        val copy = File(dir, name)
        if (copy.isFile && !passes(copy)) {
            File(dir, name + CHECKED).delete()
            copy.delete()
        } else if (formatError) {
            markFailed(name)
        }
    }

    /**
     * The languages that read the APK's file into the heap in this install, or try to (`.failed`
     * marks of this stamp): their room is counted as the heap read's.
     */
    fun notMapped(): Set<String> = FOLDER.read {
        dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(FAILED) && read(it) == stamp }
            .mapTo(HashSet()) { it.name.removeSuffix(FAILED).substringBefore('.') }
    }

    /**
     * Deletes everything in the folder but the copies of [keep] (file names, `ru.lex`) and their marks:
     * the temporary files of copies cut off, and the copies of languages the app no longer bundles.
     */
    fun clean(keep: Collection<String>) = FOLDER.write {
        val kept = keep.flatMap { listOf(it, it + CHECKED, it + FAILED) }.toSet()
        dir.listFiles().orEmpty().filter { it.isFile && it.name !in kept }.forEach { it.delete() }
    }

    /** Runs [task] while nothing else works on the copy [name]; the copies of other languages go on (#976). */
    private inline fun <T> alone(name: String, task: (name: String) -> T): T =
        FOLDER.read { synchronized(LOCKS.getOrPut(name) { Any() }) { task(name) } }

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
        // Asked and taken in one step: two copies made at once must not both count on the last room (#976).
        val tmp = synchronized(COPYING) {
            // The old copy, replaced, gives its room back only after the rename.
            val room = usableSpace(dir) - COPYING.values.sum()
            // A header too short to give a length (-1) is copied anyway: its check then says what is wrong.
            if (bytes >= 0 && room < bytes + reserve(dir)) throw IOException("no room for $bytes bytes: $room free")
            File.createTempFile("${target.name}.", TMP, dir).also { COPYING[target.name] = maxOf(bytes, 0L) }
        }
        try {
            // The APK's file is checked as it is copied: a format error here is the APK's own
            // (LexiconFormatException, marked failed until the app changes).
            open().use { input ->
                writeTo(tmp).use { out ->
                    val copying = CopyingStream(input.buffered(COPY_BUFFER), out)
                    LexiconFile.check(copying)
                    copying.drain()
                }
            }
            // Then the copy as it was written: when only the copy is wrong, the storage is, and it is
            // tried again at the next keyboard start.
            try {
                tmp.inputStream().buffered(COPY_BUFFER).use { LexiconFile.check(it) }
            } catch (e: LexiconFormatException) {
                throw IOException("the copy of $path does not read back as written: ${e.message}", e)
            }
            // On Android a rename replaces the old copy in one step (a corrector still reading the old
            // one keeps its pages). Windows, where the JVM tests run, will not rename over a file.
            if (!tmp.renameTo(target) && !(target.delete() && tmp.renameTo(target))) {
                throw IOException("cannot move the copy of $path into place")
            }
        } finally {
            COPYING.remove(target.name)
            tmp.delete() // gone already once renamed
        }
    }

    /**
     * The room a copy leaves free on the disk under [dir], for the rest of the phone: 2 % of the disk
     * ([RESERVE_PARTS]), at least [STORAGE_RESERVE] and at most [RESERVE_CAP]. A 10 GB disk keeps about
     * 200 MB free, a 100 GB or 1 TB one 500 MB, so a copy of up to 49 MB never takes the last of a nearly
     * full disk. The cap is about where Android itself starts to warn of low storage (5 % of the disk, at
     * most 500 MB, by default): a big phone with a gigabyte free still gets its copy, instead of reading
     * the language into the heap for nothing.
     */
    internal fun reserve(dir: File): Long =
        maxOf(STORAGE_RESERVE, minOf(totalSpace(dir) / RESERVE_PARTS, RESERVE_CAP))

    /** [input], writing every byte read from it to [out]: the copy is made by the check that reads it. */
    private class CopyingStream(private val input: InputStream, private val out: OutputStream) : InputStream() {
        override fun read(): Int = input.read().also { if (it >= 0) out.write(it) }

        override fun read(b: ByteArray, off: Int, len: Int): Int =
            input.read(b, off, len).also { if (it > 0) out.write(b, off, it) }

        /** Reads to the end, so the copy is whole whatever the check left unread. */
        fun drain() {
            val buffer = ByteArray(COPY_BUFFER)
            while (read(buffer, 0, buffer.size) >= 0) Unit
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
        /** One lock for each copy, shared by every instance: two loads never write one file at once. */
        val LOCKS = ConcurrentHashMap<String, Any>()

        /** Held for reading while a copy is worked on, for writing while the folder is cleared of leftovers ([clean]). */
        val FOLDER = ReentrantReadWriteLock()

        /** The size of each copy being made now: its room is taken, though the disk may not show it yet. */
        val COPYING = ConcurrentHashMap<String, Long>()
        const val CHECKED = ".checked"
        const val FAILED = ".failed"
        const val TMP = ".tmp"
        const val COPY_BUFFER = 1 shl 16
        /** Left free on the disk after a copy, for the rest of the phone, at least: 16 MB. */
        const val STORAGE_RESERVE = 16L * 1024 * 1024
        /** The share of the disk left free after a copy, between [STORAGE_RESERVE] and [RESERVE_CAP]: 1/50, 2 %. */
        const val RESERVE_PARTS = 50L
        /** Left free on the disk after a copy, at most: 500 MB, Android's own low-storage line at most. */
        const val RESERVE_CAP = 500L * 1024 * 1024
        const val NANOS_PER_MS = 1_000_000L
    }
}
