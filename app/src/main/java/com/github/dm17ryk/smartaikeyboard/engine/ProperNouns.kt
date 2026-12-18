package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader

/**
 * Proper nouns of one language and how they are written (#370): "paris" is "Paris", "москве" is
 * "Москве", "youtube" is "YouTube". The dictionaries are lower-cased word counts, so the corrector
 * finds words in lower case; this list gives them their capitals back afterwards ([apply]).
 *
 * Read from assets/names/<lang>.txt (made by tools/make_proper_nouns.py from how often the sentences
 * of Tatoeba write each word with a capital away from a sentence's start), one written form per line;
 * "#" starts a comment. A form followed by " ?" is also an ordinary word ("Turkey" and "turkey",
 * "China" and "china"): it is only offered on the strip, never put in by itself. A language without a
 * list, or without letter case (Hebrew), has [EMPTY]: nothing changes.
 */
class ProperNouns(entries: List<Entry>) {

    data class Entry(val form: String, val ambiguous: Boolean)

    private val byKey: Map<String, Entry> = entries.associateBy { it.form.lowercase() }

    val size: Int get() = byKey.size

    /** The name [word] spells, whatever its case; null if none. */
    fun lookup(word: String): Entry? = byKey[word.lowercase()]

    /**
     * Whether [word] (any case) is only ever written as a name: listed, and not also an ordinary word
     * ([Entry.ambiguous], "Turkey" and "turkey"). Its lower-case spelling is then no word as written (#464).
     */
    fun isName(word: String): Boolean = lookup(word)?.ambiguous == false

    /**
     * [result] with its proper nouns written as names. [kept]: whether the user keeps a word (lower
     * case) as typed, having undone its capitals before: it is then only offered.
     *
     * - A correction that is a name gets its capitals ("pariss" -> "Paris"); so does the typed word
     *   itself when nothing replaces it ("paris" -> "Paris"), which then leads the suggestions.
     * - A name that is also an ordinary word ("turkey"), or one the user kept in lower case, is
     *   offered second, the last place the strip always shows, and never put in. A correction to a
     *   name the user kept ("parsi" -> "paris") is put in without the capitals, and the name offered.
     * - Only a word typed in lower case, or with a capital first letter alone, is changed: one typed
     *   all in capitals ("PARIS") or with capitals of its own ("PaRis") stays as typed.
     */
    fun apply(result: Corrector.Result, maxResults: Int, kept: (String) -> Boolean): Corrector.Result {
        if (byKey.isEmpty()) return result
        val typed = result.typed
        val auto = result.autoCorrection
        // The correction is a name the user keeps in lower case: the fix goes in, the name is offered.
        val keptName = auto?.takeIf { kept(it.lowercase()) }?.let(::named)
        val named = auto?.takeIf { keptName == null }?.let(::named)
        val own = if (auto == null) lookup(typed)?.takeIf { written(typed, it) != null } else null
        val sure = own?.takeIf { !it.ambiguous && !kept(typed.lowercase()) }?.let { written(typed, it) }
        val suggestions = result.suggestions.map { s -> named(s.text, kept)?.let { s.copy(text = it) } ?: s }
            .distinctBy { it.text }
        val shown = when {
            sure != null -> (listOf(Corrector.Suggestion(sure, 0.0, 0.0, Corrector.Kind.CORRECTION)) + suggestions.filter { it.text != sure })
            own != null -> offered(suggestions, written(typed, own)!!)
            keptName != null -> offered(suggestions, keptName)
            else -> suggestions
        }.take(maxResults)
        val replaced = sure ?: named ?: auto
        if (replaced == auto && shown == result.suggestions) return result
        return result.copy(
            suggestions = shown,
            autoCorrection = replaced,
            kept = result.kept.takeIf { replaced == null },
            capitalized = sure != null || named != null,
        )
    }

    /** [word] written as the name it is, when it is one that is put in by itself; null otherwise. */
    private fun named(word: String): String? = lookup(word)?.takeIf { !it.ambiguous }?.let { written(word, it) }

    /** [named], unless the user keeps [word] in lower case ([kept]): then [word] stays as it is. */
    private fun named(word: String, kept: (String) -> Boolean): String? = named(word)?.takeIf { !kept(word.lowercase()) }

    /** [suggestions] with [form] second ([OFFERED_AT]), unless it is among the first two already. */
    private fun offered(suggestions: List<Corrector.Suggestion>, form: String): List<Corrector.Suggestion> {
        if (suggestions.take(OFFERED_AT + 1).any { it.text == form }) return suggestions
        val others = suggestions.filter { it.text != form }
        return others.take(OFFERED_AT) + Corrector.Suggestion(form, 0.0, 0.0, Corrector.Kind.CORRECTION) + others.drop(OFFERED_AT)
    }

    companion object {
        val EMPTY = ProperNouns(emptyList())

        /** Where a name that is only offered goes among the suggestions: second, always shown. */
        private const val OFFERED_AT = 1
        private const val AMBIGUOUS = "?"

        /**
         * [entry]'s form for [word] when [word] is typed in lower case, or with only its first letter
         * a capital (the start of a sentence: "Youtube" -> "YouTube"); null when [word] already is
         * the form, has capitals of its own, or has a period in it (an abbreviation: "i.e.").
         */
        internal fun written(word: String, entry: Entry): String? {
            if ('.' in word) return null
            val rest = word.drop(1)
            val plain = word.firstOrNull()?.isLowerCase() == true || rest.isNotEmpty()
            if (!plain || rest != rest.lowercase() || word == entry.form) return null
            return entry.form
        }

        fun load(reader: BufferedReader): ProperNouns = ProperNouns(
            reader.lineSequence()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
                .map { line ->
                    val parts = line.split(Regex("\\s+"))
                    Entry(parts[0], ambiguous = parts.getOrNull(1) == AMBIGUOUS)
                }
                .toList(),
        )
    }
}
