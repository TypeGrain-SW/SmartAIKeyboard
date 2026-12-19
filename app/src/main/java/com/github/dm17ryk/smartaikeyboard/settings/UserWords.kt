package com.github.dm17ryk.smartaikeyboard.settings

import com.github.dm17ryk.smartaikeyboard.engine.KnownLanguages
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import java.io.File
import java.io.IOException

/**
 * What the keyboard learned, as files under the app's files dir: the learned words in
 * userdict/<lang>.txt (a [LearnedWords] list, written by CorrectorRepository and the dictionary
 * page) and the rest of the personal model in personal/. Plain file work, so it is tested without Android.
 */
object UserWords {
    const val DICT_DIR = "userdict"
    const val PERSONAL_DIR = "personal"

    /**
     * Held by the settings while they change the files and by the keyboard while it writes them,
     * so a write queued before a change can never land after it.
     */
    val LOCK = Any()

    /**
     * Runs the keyboard's [write] unless the settings changed the files after it was queued:
     * [queuedAt] is the change stamp seen when the write was queued, [currentStamp] reads it now.
     * Returns false when the write was dropped as stale.
     */
    fun writeIfUnchanged(queuedAt: Long, currentStamp: () -> Long, write: () -> Unit): Boolean =
        synchronized(LOCK) {
            if (currentStamp() != queuedAt) return false
            write()
            true
        }

    /**
     * The languages with a keyboard dictionary ([KnownLanguages], whose lists show even while empty)
     * first, then any other language that has a saved-words file.
     */
    fun languages(filesDir: File): List<String> {
        val saved = File(filesDir, DICT_DIR).listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".txt") }
            .map { it.name.removeSuffix(".txt") }
            .sorted()
        return (KnownLanguages.ids + saved).distinct()
    }

    /**
     * The learned words of [lang]. A file of the old format (one word per line) is read with the
     * use counts of the personal model; [personalCount] gives them (read from personal/ by default).
     * A missing or unreadable file gives an empty list.
     */
    fun load(filesDir: File, lang: String, personalCount: ((String) -> Double?)? = null): LearnedWords {
        val file = file(filesDir, lang)
        if (!file.isFile) return LearnedWords()
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (e: IOException) {
            return LearnedWords()
        }
        val counts = personalCount ?: lazyPersonalCounts(filesDir, lang)
        return LearnedWords.parse(text, counts)
    }

    /** Writes [words] as the learned words of [lang]; a half-written file never replaces the saved one. */
    fun save(filesDir: File, lang: String, words: LearnedWords) {
        val file = file(filesDir, lang)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.bufferedWriter(Charsets.UTF_8).use { words.save(it) }
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
    }

    /** Loads the words of [lang], applies [change] and saves them when it returns true. */
    fun edit(filesDir: File, lang: String, change: (LearnedWords) -> Boolean): Boolean {
        val words = load(filesDir, lang)
        if (!change(words)) return false
        save(filesDir, lang, words)
        return true
    }

    /** Deletes everything in userdict/ and personal/ (the folders themselves stay). */
    fun forgetAll(filesDir: File) {
        listOf(DICT_DIR, PERSONAL_DIR).forEach { name ->
            File(filesDir, name).listFiles().orEmpty().forEach { it.deleteRecursively() }
        }
    }

    /** The personal model's word counts, read only if asked for (an old-format file). */
    private fun lazyPersonalCounts(filesDir: File, lang: String): (String) -> Double? {
        val model by lazy {
            val file = File(File(filesDir, PERSONAL_DIR), "$lang.txt")
            try {
                if (file.isFile) file.bufferedReader(Charsets.UTF_8).use { PersonalModel.load(lang, it) } else null
            } catch (e: IOException) {
                null
            }
        }
        return { word -> model?.wordCount(word)?.takeIf { it > 0.0 } }
    }

    private fun file(filesDir: File, lang: String) = File(File(filesDir, DICT_DIR), "$lang.txt")
}
