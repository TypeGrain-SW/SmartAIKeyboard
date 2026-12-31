package com.github.dm17ryk.smartaikeyboard.store

import android.util.Log
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * The deletions the user made that the personal store may not hold yet (#727): written to [file]
 * before the store is asked, taken off once the store holds the deletion, so one the store could not
 * make (a full disk, a newer database beside this version) is made at the next start, before anything
 * is written over it. The file holds the words deleted: it is private, in `no_backup/` (no backup or
 * device transfer takes it), and deleted as soon as it is empty; it lives for the length of a delete
 * unless the store fails.
 *
 * One line per deletion, its fields split by tabs: the line's version ([VERSION]), the action
 * ([Action.code]), the language, the word when the action has one, and the deletion's [Deletion.id]
 * when it has one (the same deletion in two lists has the same id: [PersonalStore]'s notes for the
 * text files hold the same lines). A deletion of a word has its time after that ([Deletion.at], #841), on a
 * line of version [TIMED], which a build before it keeps for this one. The file is replaced whole on
 * every change (written beside it, synced, then renamed over it), so a kill leaves the old list or the
 * new one: a line cut off can come only from a damaged file system. Each line is read on its own; one
 * that does not read, or a last one without its line break (cut off), is dropped, with a count in the
 * log and never the word. A line of a newer version (written by a newer build, then an older one was
 * installed) is kept as it is, for the build that knows it.
 *
 * The list is kept in memory too: a deletion the file could not take (a full disk) is still made; only
 * a kill before the store makes it loses it.
 */
internal class PendingDeletions(private val file: File) {
    /**
     * [version]: the version of its line. A line of a version this build does not read is kept as it
     * is ([foreign]): #727's build keeps a [ALL] line and never acts on it.
     */
    enum class Action(val code: String, val hasWord: Boolean, val version: Int = 1) {
        /** [PersonalStore.deleteWord]. */
        WORD("word", true),

        /** [PersonalStore.dropRemoved]. */
        REMOVED("removed", true),

        /** [PersonalStore.clearRemoved]. */
        CLEAR_REMOVED("clear-removed", false),

        /** [PersonalStore.deleteLanguage]. */
        LANGUAGE("language", false),

        /**
         * Forget everything learned (#736): written before anything is deleted, so a kill on the way
         * makes it again at the next start, before anything is loaded. No language: [ALL_LANG].
         */
        ALL("all", false, version = 2),

        /**
         * [PersonalStore.deleteName] (#811): a name the user deleted, which was no learned word. A build that
         * does not know the line keeps it as it is ([foreign]) for the build that does: version 3, which the
         * builds since #736 do not read.
         */
        NAME("name", true, version = 3),

        /** [PersonalStore.deleteName] without its counts (#811): only the capital rows and the Removed mark, the counts, pairs and phrases stay. */
        NAME_ROW("name-row", true, version = 3),
    }

    /**
     * [id]: the same in every list that holds this deletion ([newId]); "" in a line written without one.
     * [at]: when the user deleted the word (#841), so that a word an older build stored after it stays; 0 when
     * not known (a line of a build before #841) and for a deletion of no word ([timed]).
     */
    data class Deletion(val action: Action, val lang: String, val word: String = "", val id: String = "", val at: Long = 0L)

    /** The next list, written and synced beside [file] before it is renamed over it. */
    private val newFile = File(file.path + ".new")
    private var list: MutableList<Deletion>? = null

    /**
     * Lines of another version (a newer build wrote them, then an older one was installed): neither
     * made nor dropped here, written back as they were, so the build that knows them makes them.
     */
    private var foreign: List<String> = emptyList()

    /** The last write failed: the list in memory is not the one on disk ([flush]). */
    private var dirty = false

    /** The deletions not yet held by the store, the oldest first. */
    @Synchronized
    fun all(): List<Deletion> = loaded().toList()

    /** The deletions of [lang] not yet held by the store, the oldest first. */
    @Synchronized
    fun of(lang: String): List<Deletion> = loaded().filter { it.lang == lang }

    /**
     * Adds [d], on disk before this returns. False when the file could not take it (the disk is full, or
     * [d] cannot be a line): the deletion is kept in memory all the same.
     */
    @Synchronized
    fun add(d: Deletion): Boolean = addAll(listOf(d))

    /**
     * As [add], for every one of [ds], with one write. Every deletion this build writes has its id
     * ([newId]): the store marks it made by that id, so a line without one could be made twice.
     */
    @Synchronized
    fun addAll(ds: List<Deletion>): Boolean {
        require(ds.all { it.id.isNotEmpty() }) { "a pending deletion without an id" }
        if (ds.isEmpty()) return true
        val list = loaded()
        list += ds
        return ds.all(::encodable) && write(list)
    }

    /**
     * The store holds [d]: it leaves the list, and the file goes once the list is empty. When the file
     * cannot be written, [d] stays in the list here too, as it stays in the file: memory never differs
     * from the file. The store knows it made [d] (by its id), so neither this run nor the next makes it
     * again over a word added since; the next use tries the write again.
     */
    @Synchronized
    fun done(d: Deletion): Boolean = doneAll(listOf(d))

    /** As [done], for every one of [ds], with one write. */
    @Synchronized
    fun doneAll(ds: List<Deletion>): Boolean {
        val list = loaded()
        val before = ArrayList(list)
        var changed = false
        for (d in ds) changed = list.remove(d) || changed
        if (!changed || write(list)) return true
        // Not written: the list stays as the file has it.
        list.clear()
        list += before
        return false
    }

    /** Whether the file holds the list as memory does, writing it again when the last write failed. */
    @Synchronized
    fun flush(): Boolean {
        val list = loaded()
        if (dirty) write(list)
        return !dirty
    }

    /** Empties the list and deletes the file: the store was deleted whole. */
    @Synchronized
    fun clear(): Boolean {
        list = ArrayList()
        foreign = emptyList()
        return write(emptyList())
    }

    /**
     * Empties the list but the lines [keep] takes, with one write: the store was deleted whole, and a
     * forget all keeps its own line until everything else is gone too. The lines of a newer version go.
     * When the file cannot be written, the list stays as the file has it.
     */
    @Synchronized
    fun clearBut(keep: (Deletion) -> Boolean): Boolean {
        val before = loaded().toList()
        val kept = before.filter(keep)
        val foreignBefore = foreign
        list = ArrayList(kept)
        foreign = emptyList()
        if (write(kept)) return true
        list = ArrayList(before)
        foreign = foreignBefore
        return false
    }

    private fun loaded(): MutableList<Deletion> = list ?: read().also { list = it }

    private fun read(): MutableList<Deletion> {
        newFile.delete() // a list a kill left half-replaced: the file still holds the one before it
        val text = try {
            if (!file.isFile) return ArrayList() // nothing pending
            file.readText(Charsets.UTF_8)
        } catch (e: IOException) {
            Log.w(TAG, "pending deletions not read: ${e.javaClass.simpleName}")
            return ArrayList()
        }
        // Each line is read on its own: a bad one never takes the ones after it along. Only a line
        // ended by a line break is whole; a last one without it was cut off (it could read as a
        // shorter word, so it is never made).
        val lines = text.split('\n')
        val whole = lines.dropLast(1).filter { it.isNotEmpty() }
        val torn = if (lines.last().isNotEmpty()) 1 else 0
        val read = ArrayList<Deletion>()
        val kept = ArrayList<String>()
        for (line in whole) {
            val version = line.substringBefore('\t').toIntOrNull()
            when {
                version != null && version > VERSION.toInt() -> kept += line
                else -> deletionOf(line)?.let { read += it }
            }
        }
        foreign = kept
        val dropped = whole.size - read.size - kept.size + torn
        if (dropped > 0) Log.w(TAG, "$dropped pending deletions unreadable, dropped")
        if (kept.isNotEmpty()) Log.w(TAG, "${kept.size} pending deletions of a newer version, kept")
        // A line an older build wrote without an id gets one now, written before anything is made,
        // so the store can mark it made like any other.
        val unnamed = read.count { it.id.isEmpty() }
        val named = if (unnamed == 0) read else read.mapTo(ArrayList()) { if (it.id.isEmpty()) it.copy(id = newId()) else it }
        // A line dropped may hold a deleted word in plain text: the file is written again without it.
        if ((dropped > 0 || unnamed > 0) && !write(named)) Log.w(TAG, "pending deletions not rewritten")
        return named
    }

    /** Writes [list] in place of the file, or deletes the file when nothing is left. False when that failed. */
    private fun write(list: List<Deletion>): Boolean = writeFile(list).also { dirty = !it }

    private fun writeFile(list: List<Deletion>): Boolean {
        if (list.isEmpty() && foreign.isEmpty()) {
            // A false leaves the file as it was: memory keeps the list as the file has it.
            if (!newFile.delete() && newFile.exists()) return false
            return file.delete() || !file.exists()
        }
        return try {
            file.parentFile?.mkdirs()
            val text = list.filter(::encodable).joinToString("") { lineOf(it) + "\n" } +
                foreign.joinToString("") { "$it\n" }
            FileOutputStream(newFile).use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            // A rename replaces the file in one step on Android; where it cannot replace one (a desktop
            // JVM on Windows, in tests), the old file is deleted first.
            if (!newFile.renameTo(file) && !(file.delete() && newFile.renameTo(file))) throw IOException("not renamed")
            true
        } catch (e: IOException) {
            newFile.delete()
            Log.w(TAG, "pending deletions not written: ${e.javaClass.simpleName}")
            false
        }
    }

    companion object {
        private const val TAG = "PendingDeletions"

        /** The newest version of a line this build reads ([Action.version]): a newer one is not read. */
        const val VERSION = "4"

        /** The version of a line with the deletion's time ([Deletion.at], #841). */
        private const val TIMED = "4"

        /** Whether [action] deletes a word, so its line has the time ([Deletion.at]). */
        fun timed(action: Action): Boolean = action == Action.WORD || action == Action.NAME || action == Action.NAME_ROW

        /** The language field of an [Action.ALL] line. */
        const val ALL_LANG = "*"

        private const val MAX_LANG_LENGTH = 16

        /** A new [Deletion.id]: 16 hex digits, random. */
        fun newId(): String = "%016x".format(random.nextLong())

        private val random = java.security.SecureRandom()

        private fun lineOf(d: Deletion): String {
            val line = "${d.action.code}\t${d.lang}\t${d.word}"
            return when {
                d.at > 0 && d.id.isNotEmpty() -> "$TIMED\t$line\t${d.id}\t${d.at}"
                d.id.isNotEmpty() -> "${d.action.version}\t$line\t${d.id}"
                else -> "${d.action.version}\t$line"
            }
        }

        /** Whether [d] can be a line: no field holds a tab or a line break, the word is one ([LearnedWords.isValid]), the id hex. */
        fun encodable(d: Deletion): Boolean =
            (if (d.action == Action.ALL) d.lang == ALL_LANG else isLang(d.lang)) &&
                (if (d.action.hasWord) LearnedWords.isValid(d.word) else d.word.isEmpty()) &&
                (d.at == 0L || d.at > 0 && timed(d.action)) && d.id.length <= MAX_ID_LENGTH && d.id.all { it in '0'..'9' || it in 'a'..'f' }

        private const val MAX_ID_LENGTH = 32

        private fun isLang(lang: String) =
            lang.isNotEmpty() && lang.length <= MAX_LANG_LENGTH && lang.all { it.isLetterOrDigit() || it == '-' || it == '_' }

        /** The deletion of a [line], null when it does not read. */
        fun deletionOf(line: String): Deletion? {
            val f = line.split('\t')
            if (f[0] == TIMED) return timedOf(f)
            if (f.size !in 4..5) return null
            val action = Action.entries.firstOrNull { it.code == f[1] && it.version.toString() == f[0] } ?: return null
            return Deletion(action, f[2], f[3], f.getOrElse(4) { "" }).takeIf { it.id.isNotEmpty() || f.size == 4 }?.takeIf(::encodable)
        }

        /** The deletion of a line of version [TIMED], its fields [f]: the id and the time are always there. */
        private fun timedOf(f: List<String>): Deletion? {
            if (f.size != 6 || f[4].isEmpty()) return null
            val action = Action.entries.firstOrNull { it.code == f[1] } ?: return null
            val at = f[5].toLongOrNull()?.takeIf { it > 0 } ?: return null
            return Deletion(action, f[2], f[3], f[4], at).takeIf(::encodable)
        }
    }
}
