package com.github.dm17ryk.smartaikeyboard.store

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.github.dm17ryk.smartaikeyboard.debug.WordFree
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.TouchPlace
import com.github.dm17ryk.smartaikeyboard.engine.TouchTable
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The counts behind "My typing" (#1179): a [TouchTable] for each language, layout and way of holding, kept on the phone
 * in `no_backup/touch/<language>.txt` ([dir]), so never in Android's backup. Nothing here is sent anywhere.
 *
 * While the person types only the memory is touched, and no file is read: what was counted since the last [save] is a
 * table of its own, added to the file's on [executor] when the keyboard hides. A keyboard killed while it shows loses
 * that showing's counts, nothing else. Words come once their message ends.
 *
 * Who calls decides what counts: the keyboard leaves out every field it does not learn in.
 */
class TypingCounts @VisibleForTesting internal constructor(
    private val dir: File,
    private val executor: ExecutorService,
    private val today: () -> Long,
) {
    /** Counted and not yet saved, by [TouchPlace]. Guarded by this object. */
    private var fresh = HashMap<String, TouchTable>()

    /**
     * The files [forget] could not delete, each by its name, time and length, as [PersonalStore.knowFiles] notes one (#751): never
     * read again, only deleted once they can be. A file written there later is another one. Beside [dir], which may be read-only.
     */
    private val left = File(dir.path + ".left")

    /** Goes up as everything is forgotten: what was counted or noted before never comes back. Guarded by this object. */
    private var generation = 0

    /** Held while the files are read or written. Taken before this object's lock, never after it. */
    private val files = Any()

    // The last keys, only to tell a time between two letters and a letter deleted for its neighbour. Never stored.
    private var lastPlace: TouchPlace? = null
    private var lastLetter = NONE
    private var deleted = NONE
    private var lastAt = 0L

    /** The presses so far, to tell which place was used last ([TouchTable.used]). Guarded by this object. */
    private var uses = 0L

    private fun table(place: TouchPlace) = fresh.getOrPut(place.lang + "\t" + place.id) { TouchTable(place, today()) }

    // ---------------------------------------------------------------- typing

    /** A tap on the letter key [ch] at [at] (ms). */
    @Synchronized
    fun press(place: TouchPlace, ch: Char, touch: Touch, at: Long) {
        if (touch.picked || !place.holds(ch)) return pause()
        if (place !== lastPlace) pause()
        val table = table(place)
        table.press(ch, touch.dx, touch.dy)
        table.used = ++uses
        if (lastLetter != NONE) table.interval(at - lastAt)
        if (deleted != NONE && at - lastAt in 0..TouchTable.MAX_INTERVAL_MS && areNeighbours(place, deleted, ch)) table.missed(deleted, ch)
        lastPlace = place
        lastLetter = ch
        deleted = NONE
        lastAt = at
    }

    @Synchronized
    fun space(place: TouchPlace) {
        table(place).run { spaces += 1; used = ++uses }
        pause()
    }

    /** One letter deleted: followed at once by a neighbour key, that one was meant. */
    @Synchronized
    fun delete(at: Long) {
        val letter = if (at - lastAt in 0..TouchTable.MAX_INTERVAL_MS) lastLetter else NONE
        lastLetter = NONE
        deleted = letter
        lastAt = at
    }

    /** Any other key, or a field where nothing is counted: the next key follows on from nothing. */
    @Synchronized
    fun pause() {
        lastLetter = NONE
        deleted = NONE
    }

    /** Where a word was typed, noted as it began, to count it there once the message is done. */
    class Mark internal constructor(internal val place: TouchPlace, internal val generation: Int)

    @Synchronized
    fun mark(place: TouchPlace) = Mark(place, generation)

    /** [typed] stayed in the message as [final]; [putRight]: the keyboard changed it by itself. The words are not kept. */
    fun word(mark: Mark, typed: String, final: String, putRight: Boolean) {
        val place = mark.place
        val slip = if (typed == final) null else WordFree.slip(typed, final, place.geometry)
        synchronized(this) {
            if (mark.generation != generation) return
            val table = table(place)
            table.words += 1
            if (putRight) table.putRight += 1
            val at = slip?.pos
            val hit = at?.let(typed::getOrNull)?.lowercaseChar()?.takeIf(place::holds)
            val meant = at?.let(final::getOrNull)?.lowercaseChar()?.takeIf(place::holds)
            when (slip?.kind) {
                WordFree.NEIGHBOUR -> if (hit != null && meant != null) table.missed(hit, meant)
                WordFree.OMISSION -> meant?.let(table::lost)
                WordFree.DOUBLING -> hit?.let(table::doubled)
                WordFree.LETTER_FOR_SPACE -> table.letterForSpace += 1
                WordFree.SPACE_FOR_LETTER -> table.spaceForLetter += 1
                WordFree.MISSED_SPACE -> table.missedSpace += 1
            }
        }
    }

    private fun areNeighbours(place: TouchPlace, a: Char, b: Char): Boolean =
        a != b && place.geometry.distance(a, b).let { it != null && it <= WordFree.NEIGHBOUR_DISTANCE }

    // ---------------------------------------------------------------- the files

    private fun file(lang: String) = File(dir, "$lang.txt")

    /** Adds what was counted to the files, on [executor]. Never waits. */
    fun save() {
        if (synchronized(this) { fresh.isNotEmpty() }) executor.execute { synchronized(files) { saveNow() } }
    }

    /** Under [files]. What cannot be written (a full disk, a phone not unlocked yet) waits for the next save. */
    private fun saveNow() {
        deleteLeft()
        val taken = synchronized(this) { fresh.also { fresh = HashMap() } }
        for ((lang, tables) in taken.values.groupBy { it.place.lang }) {
            try {
                val all = TouchTable.merged(readFile(lang), tables).onEach(TouchTable::fade)

                dir.mkdirs()
                val next = File(dir, "$lang.tmp")
                next.writeText(TouchTable.encode(all))
                if (!next.renameTo(file(lang))) throw java.io.IOException("not renamed")
            } catch (e: java.io.IOException) {
                Log.w(TAG, "counts not saved: ${e.javaClass.simpleName}")
                synchronized(this) { for (t in tables) fresh[lang + "\t" + t.place.id]?.add(t) ?: fresh.put(lang + "\t" + t.place.id, t) }
            }
        }
    }

    private fun readFile(lang: String): List<TouchTable> =
        file(lang).takeIf { it.isFile && !(left.isFile && noteOf(it) in left.readLines()) }?.let { TouchTable.decode(lang, it.readText()) }.orEmpty()

    private fun noteOf(file: File) = "${file.name}\t${file.lastModified()}\t${file.length()}"

    /** Under [files]: deletes what [left] names, as far as it can be by now. */
    private fun deleteLeft() {
        try {
            if (!left.isFile) return
            val notes = left.readLines()
            val there = dir.listFiles() ?: if (dir.exists()) return else emptyArray()
            if (there.filter { noteOf(it) in notes }.filterNot(File::delete).isEmpty()) left.delete()
        } catch (e: java.io.IOException) {
            Log.w(TAG, "old counts not deleted: ${e.javaClass.simpleName}")
        }
    }

    /** Every table, by language, what was just counted included; [done] is called on [executor], with null when they cannot be read. */
    fun read(done: (Map<String, List<TouchTable>>?) -> Unit) = executor.execute {
        val all = synchronized(files) {
            saveNow()
            try {
                dir.listFiles().orEmpty().filter { it.extension == "txt" }.map { it.nameWithoutExtension }.sorted().associateWith(::readFile).filterValues { it.isNotEmpty() }
            } catch (e: java.io.IOException) {
                Log.w(TAG, "counts not read: ${e.javaClass.simpleName}")
                null
            }
        }
        done(all)
    }

    /**
     * Deletes every count, in memory and on the disk. Does disk work: not for the main thread. True when nothing is left. A file
     * that cannot be deleted is noted in [left], so its numbers are gone all the same; throws when it cannot be noted either.
     */
    fun forget(): Boolean = synchronized(files) {
        synchronized(this) {
            fresh = HashMap()
            generation++
            pause()
        }
        val kept = dir.listFiles().orEmpty().filterNot { it.delete() || !it.exists() }
        if (kept.isEmpty()) left.delete()
        else {
            Log.w(TAG, "${kept.size} files of counts could not be deleted: never read again, deleted later")
            left.writeText(kept.joinToString("\n", transform = ::noteOf))
        }
        kept.isEmpty()
    }

    /** [forget] on [executor]; [done] hears there whether nothing is left. */
    fun forget(done: (Boolean) -> Unit) = executor.execute { done(try { forget() } catch (e: java.io.IOException) { false }) }

    /** Waits until everything queued so far has run. */
    @VisibleForTesting
    internal fun await() { executor.submit {}.get() }

    companion object {
        private const val TAG = "TypingCounts"
        private const val DAY_MS = 86_400_000L
        private const val NONE = '\u0000'

        /** The folder in `no_backup/`. */
        const val DIR = "touch"

        /** The day a test's counts begin, so that its picture is the same every day. */
        @VisibleForTesting
        internal var dayForTests: Long? = null

        @Volatile private var instance: Pair<Context, TypingCounts>? = null

        /** The process's one; a test's new app gets its own, as with [PersonalData.of]. */
        fun of(context: Context): TypingCounts {
            val app = context.applicationContext ?: context
            instance?.takeIf { it.first === app }?.let { return it.second }
            return synchronized(this) {
                instance?.takeIf { it.first === app }?.second ?: run {
                    val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "typing-counts").apply { isDaemon = true } }
                    TypingCounts(File(app.noBackupFilesDir, DIR), executor) { dayForTests ?: (System.currentTimeMillis() / DAY_MS) }.also { instance = app to it }
                }
            }
        }
    }
}