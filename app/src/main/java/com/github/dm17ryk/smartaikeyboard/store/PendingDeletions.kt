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
 * ([Action.code]), the language, and the word when the action has one. A line that does not read is
 * dropped, with a count in the log and never the word. The file is replaced whole on every change
 * (written beside it, synced, then renamed over it), so a kill leaves the old list or the new one.
 *
 * The list is kept in memory too: a deletion the file could not take (a full disk) is still made, and
 * still held back in this run until the store holds it; only a kill then loses it.
 */
internal class PendingDeletions(private val file: File) {
    enum class Action(val code: String, val hasWord: Boolean) {
        /** [PersonalStore.deleteWord]. */
        WORD("word", true),

        /** [PersonalStore.dropRemoved]. */
        REMOVED("removed", true),

        /** [PersonalStore.clearRemoved]. */
        CLEAR_REMOVED("clear-removed", false),

        /** [PersonalStore.deleteLanguage]. */
        LANGUAGE("language", false),
    }

    data class Deletion(val action: Action, val lang: String, val word: String = "")

    /** The next list, written and synced beside [file] before it is renamed over it. */
    private val newFile = File(file.path + ".new")
    private var list: MutableList<Deletion>? = null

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
    fun add(d: Deletion): Boolean {
        val list = loaded()
        list += d
        return encodable(d) && write(list)
    }

    /** The store holds [d]: it leaves the list, and the file goes once the list is empty. */
    @Synchronized
    fun done(d: Deletion): Boolean {
        val list = loaded()
        if (!list.remove(d)) return true
        return write(list)
    }

    /** Empties the list and deletes the file: the store was deleted whole. */
    @Synchronized
    fun clear(): Boolean {
        list = ArrayList()
        return write(emptyList())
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
        val lines = text.lineSequence().filter { it.isNotEmpty() }.toList()
        val read = lines.mapNotNullTo(ArrayList(), ::deletionOf)
        if (read.size < lines.size) Log.w(TAG, "${lines.size - read.size} pending deletions unreadable, dropped")
        return read
    }

    /** Writes [list] in place of the file, or deletes the file when [list] is empty. False when that failed. */
    private fun write(list: List<Deletion>): Boolean {
        if (list.isEmpty()) {
            newFile.delete()
            return (file.delete() || !file.exists()) && !newFile.exists()
        }
        return try {
            file.parentFile?.mkdirs()
            val text = list.filter(::encodable).joinToString("") { "$VERSION\t${it.action.code}\t${it.lang}\t${it.word}\n" }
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

        /** The version of a line: a line of another one is not read. */
        const val VERSION = "1"

        private const val MAX_LANG_LENGTH = 16

        /** Whether [d] can be a line: no field holds a tab or a line break, and the word is one ([LearnedWords.isValid]). */
        fun encodable(d: Deletion): Boolean =
            isLang(d.lang) && if (d.action.hasWord) LearnedWords.isValid(d.word) else d.word.isEmpty()

        private fun isLang(lang: String) =
            lang.isNotEmpty() && lang.length <= MAX_LANG_LENGTH && lang.all { it.isLetterOrDigit() || it == '-' || it == '_' }

        /** The deletion of a [line], null when it does not read. */
        fun deletionOf(line: String): Deletion? {
            val f = line.split('\t')
            if (f.size != 4 || f[0] != VERSION) return null
            val action = Action.entries.firstOrNull { it.code == f[1] } ?: return null
            return Deletion(action, f[2], f[3]).takeIf(::encodable)
        }
    }
}
