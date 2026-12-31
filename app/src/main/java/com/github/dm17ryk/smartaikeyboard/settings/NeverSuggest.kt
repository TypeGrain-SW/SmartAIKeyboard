package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import java.text.Collator
import java.util.Locale

/**
 * The user's "Never suggest" words (#45): one list for every language, kept on this phone in its own
 * SharedPreferences file, one word per line. A word is saved twice (#1110): as it was written ([KEY_WRITTEN]), which each
 * language reads by its own capitals, and in the form older versions compare ([KEY_WORDS], [BlockedWords.key]), so that
 * they still read the list and a backup of it. One that is only there was saved by such a version and keeps its rule.
 * Settings > Dictionary & learning > Never suggest changes it; the keyboard listens to the file and
 * follows at once (LlmKeyboardService). It goes into a backup file (BackupContents) but not into
 * Android's cloud backup, like the saved words; Restore defaults and Forget everything learned leave it.
 * The words are never logged.
 */
class NeverSuggest(
    context: Context,
    /** The capitals of the languages that are on: they tell whether two ways of writing are one word. */
    private val casings: () -> Collection<Casing> = { LanguagesUi.languages(context).enabled().map { Casing.of(it.id) }.distinct() },
) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** The list as it is kept: the words of an older version ([saved], in their compared form) and those as [written]. */
    private class Words(val saved: Set<String>, val written: Set<String>) {
        val all: Set<String> get() = saved + written

        /** What older versions read: every word in its compared form. */
        val keys: Set<String> get() = written.mapTo(LinkedHashSet(saved)) { BlockedWords.key(it) }

        operator fun plus(word: String) = Words(saved, written + word)

        operator fun minus(words: Collection<String>) = Words(saved - words.toSet(), written - words.toSet())
    }

    private fun load(): Words {
        val keys = parse(prefs.getString(KEY_WORDS, null))
        // A written word that is not in the older form was removed by an older version, which knows only that form.
        val written = parseWritten(prefs.getString(KEY_WRITTEN, null)).filterTo(LinkedHashSet()) { BlockedWords.key(it) in keys }
        return Words(keys - written.mapTo(HashSet()) { BlockedWords.key(it) }, written)
    }

    /** The words, in the order of the phone's language. */
    fun words(locale: Locale = Locale.getDefault()): List<String> {
        val collator = Collator.getInstance(locale)
        return load().all.sortedWith { a, b -> collator.compare(a, b) }
    }

    /** The list as the keyboard matches it. */
    fun blocked(): BlockedWords = load().let { BlockedWords.of(it.saved, it.written) }

    /** Why [add] would not add [word]; null when it would. */
    fun refusal(word: String): Refusal? = refusal(word, load())

    private fun refusal(word: String, now: Words): Refusal? {
        when (BlockedWords.problem(word)) {
            BlockedWords.Problem.NOT_ONE_WORD -> return Refusal.NOT_ONE_WORD
            BlockedWords.Problem.NO_LETTERS -> return Refusal.NO_LETTERS
            BlockedWords.Problem.TOO_LONG -> return Refusal.TOO_LONG
            null -> Unit
        }
        if (listed(word, now) != null) return Refusal.ALREADY
        val then = now + BlockedWords.asWritten(word)
        val full = then.all.size > MAX_WORDS || format(then.keys).length > MAX_CHARS || format(then.written).length > MAX_CHARS
        return if (full) Refusal.FULL else null
    }

    /** The word of the list, as it is shown, that already stands for [word] in every language that is on; null when none does. */
    fun listed(word: String): String? = listed(word, load())

    private fun listed(word: String, now: Words): String? {
        val key = BlockedWords.key(word)
        if (key in now.saved) return key
        if (now.written.isEmpty()) return null
        val inUse = casings()
        return now.written.firstOrNull { w -> inUse.all { BlockedWords.key(w, it) == BlockedWords.key(word, it) } }
    }

    /** Adds [word] as it is written ([BlockedWords.asWritten]); false when it is refused ([refusal]). */
    fun add(word: String): Boolean {
        val now = load()
        if (refusal(word, now) != null) return false
        save(now + BlockedWords.asWritten(word))
        return true
    }

    /**
     * Removes [word]: the one written just so, as the list shows it, else the one that stands for it ([listed]).
     * False when it was not on the list.
     */
    fun remove(word: String): Boolean {
        val now = load()
        val entry = word.takeIf { it in now.all } ?: listed(word, now) ?: return false
        save(now - listOf(entry))
        return true
    }

    /** Removes every word that keeps [word] from being suggested in a language with the capitals of [casing]. */
    fun suggestAgain(word: String, casing: Casing) {
        val now = load()
        val saved = now.saved.filter { BlockedWords.of(listOf(it)).contains(word, casing) }
        val written = now.written.filter { BlockedWords.key(it, casing) == BlockedWords.key(word, casing) }
        save(now - (saved + written))
    }

    operator fun contains(word: String): Boolean = word in blocked()

    private fun save(words: Words) {
        val edit = prefs.edit()
        for ((key, list) in listOf(KEY_WORDS to words.keys, KEY_WRITTEN to words.written)) {
            if (list.isEmpty()) edit.remove(key) else edit.putString(key, format(list))
        }
        edit.apply()
    }

    /** Why a word is not added. */
    enum class Refusal { NOT_ONE_WORD, NO_LETTERS, TOO_LONG, ALREADY, FULL }

    companion object {
        const val FILE = "never_suggest"
        /** At most this many words: far more than anyone types by hand. */
        const val MAX_WORDS = 2000
        /**
         * At most this many characters saved: a backup file keeps a text of at most 64K characters
         * (BackupFile.Limits.stringChars), and a longer list would be lost on restore.
         */
        const val MAX_CHARS = 60_000
        /** The words in their compared form, one per line ([format]): all an older version knows. */
        const val KEY_WORDS = "words"
        /** The words as they were written, one per line (#1110). */
        const val KEY_WRITTEN = "written"

        /**
         * The words of a saved list, as [format] wrote it: one per line, each in its compared form, every
         * one at most once. A line that is no word (a restored file changed by hand) is left out.
         */
        fun parse(text: String?): Set<String> =
            text.orEmpty().lineSequence().map { BlockedWords.key(it) }.filterTo(LinkedHashSet()) { BlockedWords.problem(it) == null }

        /** The words of [KEY_WRITTEN], cleaned as [parse] does. */
        private fun parseWritten(text: String?): Set<String> =
            text.orEmpty().lineSequence().map(BlockedWords::asWritten).filterTo(LinkedHashSet(), BlockedWords::isValid)

        fun format(words: Collection<String>): String = words.joinToString("\n")
    }
}
