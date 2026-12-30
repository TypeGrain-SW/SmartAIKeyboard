package com.github.dm17ryk.smartaikeyboard.packs

import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile
import com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/**
 * The words of the installed packs, compiled on this phone and mapped (#993), as those of a bundled
 * language are (#644): [PackSource.compiled], made from the pack's text once, after the install, or when
 * the keyboard needs it and there is none it can use. The pack keeps its text, so a file that is damaged,
 * or of another [LexiconFile.VERSION] after an update of the app, is made again without a download.
 *
 * Beside it, `words.lex.checked` says under which install of the app ([stamp]) the file was last read whole
 * through a stream and found right. Only then is it mapped without that: a bad block of the storage throws
 * in a stream, but through a map it stops the app.
 *
 * The file gets its name in one rename once it is whole and checked, so work cut off leaves only a
 * temporary file, deleted before the next. The text is never read into the heap for typing instead:
 * without the file the language types on its layout.
 */
internal class PackLexicons(
    private val stamp: String,
    /** How many bytes the heap can still grow by. */
    private val freeHeap: () -> Long,
    private val usableSpace: (File) -> Long = File::getUsableSpace,
    /** What was made and what went wrong, for the debug log. */
    private val report: (String) -> Unit = {},
) {
    /** The caller no longer wants the words ([open]). */
    class Stopped : IOException("no longer wanted")

    /**
     * Compiles the words of [pack], just installed. False when that did not work: [open] tries again. False as well
     * when [stopped], asked while it is compiled, says that the pack is no longer wanted.
     */
    fun prepare(pack: PackSource, stopped: () -> Boolean = { false }): Boolean = try {
        open(pack, Languages.misspellings(pack).leftOut, stopped) != null
    } catch (e: Stopped) {
        false
    } catch (e: Exception) {
        false.also { report("${pack.id} ${pack.manifest.version}: not compiled: $e") }
    } catch (e: OutOfMemoryError) {
        false.also { report("${pack.id} ${pack.manifest.version}: not compiled: $e") }
    }

    /**
     * The words of [pack] without [exclude], mapped, with the word pairs; compiled first when need be, which
     * takes seconds. Null when the pack's word list is not there. [stopped] is asked while it is compiled.
     *
     * @throws Stopped when [stopped] says so.
     * @throws IOException when the file cannot be written: no room, an error of the storage.
     * @throws OutOfMemoryError when the heap has no room to compile; nothing was begun.
     */
    fun open(pack: PackSource, exclude: Set<String>, stopped: () -> Boolean = { false }): Lexicon? {
        if (isChecked(pack)) mapped(pack, exclude)?.let { return it }
        if (!pack.has(LanguageEntry.WORDS)) return null
        while (!LOCK.tryLock(WAIT_MS, TimeUnit.MILLISECONDS)) if (stopped()) throw Stopped()
        try {
            // Whoever held the lock may have made it.
            if (passes(pack, exclude)) mapped(pack, exclude)?.let { return it }
            make(pack, exclude, stopped)
            return LexiconFile.open(LexiconFile.map(pack.compiled), exclude, checkBody = false)
        } finally {
            LOCK.unlock()
        }
    }

    /** The words of [pack] when they are compiled and checked already: nothing is made and nobody waited for. Null otherwise. */
    fun ready(pack: PackSource): Lexicon? = if (isChecked(pack)) mapped(pack, Languages.misspellings(pack).leftOut) else null

    private fun mapped(pack: PackSource, exclude: Set<String>): Lexicon? = try {
        LexiconFile.open(LexiconFile.map(pack.compiled), exclude, checkBody = false)
    } catch (e: IOException) {
        null.also { report("${pack.id} ${pack.manifest.version}: ${e.message}") }
    } catch (e: RuntimeException) {
        null.also { report("${pack.id} ${pack.manifest.version}: $e") }
    }

    private fun make(pack: PackSource, exclude: Set<String>, stopped: () -> Boolean) {
        val started = System.nanoTime()
        pack.dir.listFiles().orEmpty().filter { it.name.endsWith(TMP) }.forEach { it.delete() }
        checkHeap(pack)
        fun text(entry: LanguageEntry): BufferedReader = pack.open(entry)?.let { Stoppable(it, stopped) } ?: throw IOException("$entry is gone")
        val part = File.createTempFile("part.", TMP, pack.dir)
        val whole = File.createTempFile("words.", TMP, pack.dir)
        try {
            LexiconFile.compile(
                { text(LanguageEntry.WORDS) }, if (pack.has(LanguageEntry.BIGRAMS)) ({ text(LanguageEntry.BIGRAMS) }) else null,
                exclude, part, whole, Casing.of(pack.id),
            ) { bytes ->
                if (stopped()) throw Stopped()
                val room = usableSpace(pack.dir)
                if (room < bytes + SPARE_BYTES) throw IOException("no room for $bytes bytes: $room free")
            }
            whole.inputStream().use { LexiconFile.check(it) }
            mark(pack).delete()
            // Android renames over the old file; Windows, where the tests run, does not.
            val file = pack.compiled
            if (!whole.renameTo(file) && !(file.delete() && whole.renameTo(file))) throw IOException("not renamed")
            setChecked(pack)
        } finally {
            part.delete()
            whole.delete() // gone already once renamed
        }
        report("${pack.id} ${pack.manifest.version}: compiled ${pack.compiled.length()} bytes in ${(System.nanoTime() - started) / NANOS_PER_MS} ms")
    }

    /**
     * Compiling must not take the last of the heap: any other thread of the keyboard could then be the one that
     * runs out. An estimate from the size of the lists, with room for the keyboard ([HEAP_ROOM]).
     */
    private fun checkHeap(pack: PackSource) {
        val lines = pack.open(LanguageEntry.WORDS)?.use { text -> text.lineSequence().count() } ?: 0
        val pairs = pack.manifest.files[PAIRS]?.bytes ?: 0L
        val need = maxOf(lines * WORD_HEAP, pairs * PAIR_HEAP) + HEAP_ROOM
        if (freeHeap() >= need) return
        Runtime.getRuntime().gc() // what is free counts garbage as used
        val free = freeHeap()
        if (free < need) throw OutOfMemoryError("compiling the words of ${pack.id} needs $need bytes of heap, $free free")
    }

    // --- the mark ---

    private fun mark(pack: PackSource) = File(pack.dir, "${pack.compiled.name}.checked")

    private fun markOf(pack: PackSource) = "$stamp ${pack.compiled.length()} ${pack.compiled.lastModified()}"

    private fun isChecked(pack: PackSource): Boolean = try {
        pack.compiled.isFile && mark(pack).isFile && mark(pack).readText() == markOf(pack)
    } catch (e: IOException) {
        false
    }

    /** A mark that is not whole matches nothing: the file is read once more. */
    private fun setChecked(pack: PackSource) = try {
        mark(pack).writeText(markOf(pack))
    } catch (e: IOException) {
        mark(pack).delete()
        Unit
    }

    /** Whether the file is there, left out [exclude] and reads whole through a stream; marked when it does. */
    private fun passes(pack: PackSource, exclude: Set<String>): Boolean = pack.compiled.isFile && try {
        pack.compiled.inputStream().use { LexiconFile.check(it, exclude) }
        setChecked(pack)
        true
    } catch (e: IOException) {
        report("${pack.id} ${pack.manifest.version}: ${e.message}")
        false
    }

    private class Stoppable(text: BufferedReader, private val stopped: () -> Boolean) : BufferedReader(text) {
        override fun readLine(): String? = if (stopped()) throw Stopped() else super.readLine()
    }

    companion object {
        /** One list is compiled at a time, whoever asks: two would need the heap of both. */
        private val LOCK = ReentrantLock()
        private const val WAIT_MS = 50L
        private const val TMP = ".tmp"
        private const val NANOS_PER_MS = 1_000_000L
        private const val MB = 1024L * 1024
        private val PAIRS = LanguageManifest.fileOf(LanguageEntry.BIGRAMS)

        /** What stays free on the disk. [PackStore] asked for more before the install ([diskRoom]). */
        const val SPARE_BYTES = 16 * MB

        /**
         * The heap a line of the word list takes while the words are compiled. Measured 2026-12-29 on a PC, the smallest
         * heap that was enough: Russian (405,344 words) 104 MB, English (141,821) 48 MB, Hebrew (148,482) 40 MB.
         */
        const val WORD_HEAP = 300L

        /** The same for a byte of the list of word pairs, while the pairs are compiled. */
        const val PAIR_HEAP = 4L

        /** The heap left to the rest of the keyboard meanwhile. */
        const val HEAP_ROOM = 24 * MB

        /** About what compiling lists of [text] bytes takes on the disk, the temporary file included. */
        fun diskRoom(text: Long): Long = 5 * text
    }
}