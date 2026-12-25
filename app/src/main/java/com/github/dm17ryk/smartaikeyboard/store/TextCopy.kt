package com.github.dm17ryk.smartaikeyboard.store

import android.util.Log
import com.github.dm17ryk.smartaikeyboard.engine.ForgottenWord
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.StringReader
import java.util.concurrent.TimeUnit

/**
 * A safety net for the first move into the store (#736): the text files of a language, as they were,
 * copied into [dir] (`no_backup/`, [PersonalStore.TEXT_COPY_DIR]) before its first move, once, so a
 * move that goes wrong never loses what the user learned. Nothing reads it: it is there to be taken
 * back by hand.
 *
 * It holds words, so it keeps the deletion rule of the store: every deletion is made on it too
 * ([scrub]), a word deleted leaving no trace there; a copy that cannot be changed is deleted whole.
 * It goes [DAYS] days after it was made ([expire]), at Forget all and with the deletion of its language.
 */
internal class TextCopy(private val dir: File, private val clock: () -> Long) {
    /** When the copy was made, in milliseconds: the first file kept writes it. */
    private val stamp = File(dir, STAMP)

    private fun fileOf(lang: String, what: String) = File(File(dir, what), "$lang.txt")

    /**
     * Keeps [bytes], the text file of [what] of [lang], unless a copy of it is kept already (a move
     * killed and tried again). True once the copy is on disk.
     */
    fun keep(lang: String, what: String, bytes: ByteArray): Boolean {
        val copy = fileOf(lang, what)
        if (copy.isFile) return true
        return try {
            copy.parentFile?.mkdirs()
            if (!stamp.isFile) write(stamp, clock().toString().toByteArray())
            write(copy, bytes)
            true
        } catch (e: IOException) {
            Log.w(TAG, "text copy not written: ${e.javaClass.simpleName}")
            false
        }
    }

    /**
     * Deletes the copy once it is [DAYS] days old, or when its time cannot be read or lies ahead of now
     * (the clock was set back, or was wrong when it was made): such a copy could otherwise outlive its
     * days. True when none is left that old.
     */
    fun expire(): Boolean {
        if (!dir.exists()) return true
        val made = try {
            stamp.readText().trim().toLongOrNull()
        } catch (e: IOException) {
            null
        }
        val age = made?.let { clock() - it }
        if (age != null && age >= 0 && age < TimeUnit.DAYS.toMillis(DAYS)) return true
        return deleteAll()
    }

    /**
     * [d] made on the copy as on the store: true once no file of the copy holds what [d] deletes. A
     * file that cannot be read or written back is deleted.
     */
    fun scrub(d: PendingDeletions.Deletion): Boolean {
        if (!dir.exists()) return true
        return when (d.action) {
            PendingDeletions.Action.ALL -> deleteAll()
            PendingDeletions.Action.LANGUAGE -> WHATS.all { delete(fileOf(d.lang, it)) }
            else -> WHATS.all { what -> scrubFile(fileOf(d.lang, what), what, d) }
        }
    }

    /**
     * Deletes the whole copy. What cannot be deleted now goes at the next [expire] (#751): its stamp goes
     * first, or is set to the epoch, and a copy without a readable time, or that old, is past its days.
     */
    fun deleteAll(): Boolean {
        if (!dir.exists() || dir.deleteRecursively()) return true
        if (stamp.exists() && !stamp.delete()) {
            try {
                write(stamp, "0".toByteArray())
            } catch (e: IOException) {
                Log.w(TAG, "text copy not deleted, nor marked to be: ${e.javaClass.simpleName}")
            }
        }
        return false
    }

    private fun scrubFile(file: File, what: String, d: PendingDeletions.Deletion): Boolean {
        if (!file.isFile) return true
        return try {
            val text = file.readText(Charsets.UTF_8)
            val after = if (what == PersonalStore.WORDS) scrubWords(text, d) else scrubModel(text, d)
            if (after != null) write(file, after.toByteArray(Charsets.UTF_8))
            true
        } catch (e: IOException) {
            Log.w(TAG, "text copy not scrubbed, deleted: ${e.javaClass.simpleName}")
            delete(file)
        } catch (e: RuntimeException) {
            Log.w(TAG, "text copy not read, deleted: ${e.javaClass.simpleName}")
            delete(file)
        }
    }

    /** The words of [text] with [d] made, leaving no trace of a word deleted; null when [d] changes nothing there. */
    private fun scrubWords(text: String, d: PendingDeletions.Deletion): String? {
        val words = LearnedWords.parse(text)
        val before = words.toText()
        when (d.action) {
            PendingDeletions.Action.WORD -> {
                words.forget(d.word, clock())
                val gone = ForgottenWord(d.word)
                words.removedEntries().map { it.word }.filter(gone::isWord).forEach(words::dropRemoved)
            }
            PendingDeletions.Action.REMOVED -> words.dropRemoved(d.word)
            PendingDeletions.Action.CLEAR_REMOVED -> words.clearRemoved()
            else -> return null
        }
        val after = words.toText()
        // A line the parser did not take may still hold the word: written again without it.
        return after.takeIf { it != before || (d.word.isNotEmpty() && text.contains(d.word)) }
    }

    /** The model of [text] with the word of [d] forgotten; null when [d] is no word's or changes nothing. */
    private fun scrubModel(text: String, d: PendingDeletions.Deletion): String? {
        if (d.action != PendingDeletions.Action.WORD && d.action != PendingDeletions.Action.NAME) return null
        val model = PersonalModel.load(d.lang, BufferedReader(StringReader(text)))
        val before = StringBuilder().also(model::save).toString()
        model.forgetWord(d.word)
        val after = StringBuilder().also(model::save).toString()
        return after.takeIf { it != before || text.contains(d.word) }
    }

    private fun delete(file: File): Boolean = file.delete() || !file.exists()

    /** Writes [bytes] in place of [file]: beside it, synced, then renamed over it. */
    private fun write(file: File, bytes: ByteArray) {
        val next = File(file.path + ".new")
        FileOutputStream(next).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        if (!next.renameTo(file) && !(file.delete() && next.renameTo(file))) {
            next.delete()
            throw IOException("not renamed")
        }
    }

    companion object {
        private const val TAG = "TextCopy"

        /** How long the copy is kept. */
        const val DAYS = 14L

        private const val STAMP = "made-at"

        private val WHATS = listOf(PersonalStore.WORDS, PersonalStore.MODEL)
    }
}
