package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import java.text.Collator
import java.util.Locale

/**
 * The user's "Never suggest" words (#45): one list for every language, kept on this phone in its own
 * SharedPreferences file, one word per line, in the form they are compared in ([BlockedWords.key]).
 * Settings > Dictionary & learning > Never suggest changes it; the keyboard listens to the file and
 * follows at once (LlmKeyboardService). It goes into a backup file (BackupContents) but not into
 * Android's cloud backup, like the saved words; Restore defaults and Forget everything learned leave it.
 * The words are never logged.
 */
class NeverSuggest(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** The words, in the order of the phone's language. */
    fun words(locale: Locale = Locale.getDefault()): List<String> {
        val collator = Collator.getInstance(locale)
        return parse(prefs.getString(KEY_WORDS, null)).sortedWith { a, b -> collator.compare(a, b) }
    }

    /** The list as the keyboard matches it. */
    fun blocked(): BlockedWords = BlockedWords.of(parse(prefs.getString(KEY_WORDS, null)))

    /** Adds [word]; false when it is no word ([BlockedWords.isValid]) or already on the list. */
    fun add(word: String): Boolean {
        val key = BlockedWords.key(word)
        val now = parse(prefs.getString(KEY_WORDS, null))
        if (!BlockedWords.isValid(key) || key in now) return false
        save(now + key)
        return true
    }

    /** Removes [word] (in any case); false when it was not on the list. */
    fun remove(word: String): Boolean {
        val key = BlockedWords.key(word)
        val now = parse(prefs.getString(KEY_WORDS, null))
        if (key !in now) return false
        save(now - key)
        return true
    }

    operator fun contains(word: String): Boolean = BlockedWords.key(word) in parse(prefs.getString(KEY_WORDS, null))

    private fun save(words: Collection<String>) {
        if (words.isEmpty()) prefs.edit().remove(KEY_WORDS).apply() else prefs.edit().putString(KEY_WORDS, format(words)).apply()
    }

    companion object {
        const val FILE = "never_suggest"
        /** The words, one per line ([format]). */
        const val KEY_WORDS = "words"

        /**
         * The words of a saved list, as [format] wrote it: one per line, each in its compared form, every
         * one at most once. A line that is no word (a restored file changed by hand) is left out.
         */
        fun parse(text: String?): Set<String> =
            text.orEmpty().lineSequence().map(BlockedWords::key).filterTo(LinkedHashSet(), BlockedWords::isValid)

        fun format(words: Collection<String>): String = words.joinToString("\n")
    }
}
