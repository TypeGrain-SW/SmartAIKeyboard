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
 *
 * The context rule (#643): a person's name that is also an ordinary word ("Роза" and "роза", a rose) is
 * marked " ?f", " ?m" (a woman's or a man's name in the nominative), " ?d" (the dative), " ?o" (another
 * case) or " ?p" (English). Right after one of the [cues] it is the person, and is put in with its
 * capital: "пришла роза" is "пришла Роза", "hi rose" is "hi Rose"; "подарил розу" stays. A cue line
 * reads `@name-after <class> <words>`: class "*" (a greeting, a relative, an address: "привет", "тётя")
 * goes with every marked form, "f" and "m" (a past-tense verb of speech or motion: "пришла", "сказал")
 * with a nominative of the same gender, whose subject it is, and with the dative, whom it is said to
 * ("позвонил Розе"); not with another case ("спросила розу" may be about a rose).
 * Marked " !" instead of " ?", a name that is one of the most frequent words ("Mark !p", "Любовь !f") is
 * put in after a cue the same way, and otherwise not even offered, so the strip keeps its words.
 *
 * Marked " ^", a name that a slip of a frequent word types more often than people mean it ("Юля ^", a
 * slip of "для", #743): no dictionary word, and no entry of this list either. [lookup], [isName] and
 * [apply] never see it; only [isCapitalOnly] does, so that a capital the user typed by hand inside a
 * sentence keeps it (see [Corrector.correct]). In lower case and at a sentence start it is the slip as before.
 * A downloaded names pack (LanguageManifest names.tsv) with " ^" lines needs a minimum app version: a
 * build before #743 reads "Юля ^" as a sure name and capitalises every slip of "для".
 */
class ProperNouns(
    entries: List<Entry>,
    cues: Map<String, Set<Char>> = emptyMap(),
    /** The forms marked " ^", in lower case (see the class). */
    private val capitalOnly: Set<String> = emptySet(),
    /** That of the names' language. */
    private val casing: Casing = Casing.PLAIN,
) {

    /**
     * One written form. [person]: the mark of a person's name that is also an ordinary word ('f', 'm',
     * 'd', 'o', 'p'; see the class), put in after a cue; null for any other entry. [offered]: false for one
     * marked " !", a very frequent word ("mark", "любовь"), never offered on the strip without a cue.
     */
    data class Entry(val form: String, val ambiguous: Boolean, val person: Char? = null, val offered: Boolean = true)

    private val byKey: Map<String, Entry> = entries.associateBy { casing.lower(it.form) }

    /** The cue classes of each word (lower case) after which a marked name is the person. */
    private val cues: Map<String, Set<Char>> = cues

    val size: Int get() = byKey.size

    /** The name [word] spells, whatever its case; null if none. */
    fun lookup(word: String): Entry? = byKey[casing.lower(word)]

    /**
     * Whether [word] (any case) is only ever written as a name: listed, and not also an ordinary word
     * ([Entry.ambiguous], "Turkey" and "turkey"). Its lower-case spelling is then no word as written (#464).
     */
    fun isName(word: String): Boolean = lookup(word)?.ambiguous == false

    /** Whether [word] (any case) is marked " ^": a name only where the user typed its capital (see the class). */
    fun isCapitalOnly(word: String): Boolean = casing.lower(word) in capitalOnly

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
    fun apply(
        result: Corrector.Result,
        maxResults: Int,
        previous: String? = null,
        kept: (String) -> Boolean,
    ): Corrector.Result {
        if (byKey.isEmpty()) return result
        val typed = result.typed
        val auto = result.autoCorrection
        // The correction is a name the user keeps in lower case: the fix goes in, the name is offered.
        val keptName = auto?.takeIf { kept(casing.lower(it)) }?.let { named(it, previous) }
        val named = auto?.takeIf { keptName == null }?.let { named(it, previous) }
        val own = if (auto == null) lookup(typed)?.takeIf { written(typed, it, casing) != null } else null
        val sure = own?.takeIf { putIn(it, previous) && !kept(casing.lower(typed)) }?.let { written(typed, it, casing) }
        val suggestions = result.suggestions.map { s -> named(s.text, previous, kept)?.let { s.copy(text = it) } ?: s }
            .distinctBy { it.text }
        val shown = when {
            sure != null -> (listOf(Corrector.Suggestion(sure, 0.0, 0.0, Corrector.Kind.CORRECTION)) + suggestions.filter { it.text != sure })
            own != null && own.offered -> offered(suggestions, written(typed, own, casing)!!)
            keptName != null -> offered(suggestions, keptName)
            else -> suggestions
        }.take(maxResults)
        val replaced = sure ?: named ?: auto
        if (replaced == auto && shown == result.suggestions) return result
        val byCue = (sure != null && own?.ambiguous == true) || (named != null && auto?.let(::lookup)?.ambiguous == true)
        return result.copy(
            suggestions = shown,
            autoCorrection = replaced,
            kept = result.kept.takeIf { replaced == null },
            capitalized = sure != null || named != null,
            nameCue = byCue,
        )
    }

    /**
     * Whether [entry] is put in by itself after [previous]: a name that is no ordinary word, or a
     * person's name that is one right after a cue of its class (see the class).
     */
    private fun putIn(entry: Entry, previous: String?): Boolean = !entry.ambiguous || afterCue(entry, previous)

    /** Whether [previous] is a cue for [entry], a person's name that is also an ordinary word (see the class). */
    internal fun afterCue(entry: Entry, previous: String?): Boolean {
        val person = entry.person ?: return false
        val classes = previous?.let { cues[casing.lower(it)] } ?: return false
        return CUE_ANY in classes || person in classes || (person == DATIVE && classes.any { it in GENDERS })
    }

    /** [word] written as the name it is, when it is one that is put in by itself after [previous]; null otherwise. */
    private fun named(word: String, previous: String?): String? =
        lookup(word)?.takeIf { putIn(it, previous) }?.let { written(word, it, casing) }

    /** [named], unless the user keeps [word] in lower case ([kept]): then [word] stays as it is. */
    private fun named(word: String, previous: String?, kept: (String) -> Boolean): String? =
        named(word, previous)?.takeIf { !kept(casing.lower(word)) }

    /**
     * The name [word], written after [previous], is put in as by itself, for text no correction runs on
     * (dictated text, #947); null when it is none, is written so already, or the user keeps it in lower case ([kept]).
     */
    fun nameOf(word: String, previous: String?, kept: (String) -> Boolean): String? = named(word, previous, kept)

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
        private const val AMBIGUOUS = '?'
        /** A person's name that is a very frequent word: put in after a cue, never offered otherwise. */
        private const val CUE_ONLY = '!'
        /** A name only where the user typed its capital (see the class). */
        private const val CAPITAL_ONLY = "^"
        /** A cue line: `@name-after <class> <words>` (see the class). */
        private const val CUE_LINE = "@name-after"
        /** The cue class that goes with every person's name. */
        private const val CUE_ANY = '*'
        /** The marks of a nominative's gender, and of the dative, which a cue of either gender takes. */
        private const val GENDERS = "fm"
        private const val DATIVE = 'd'

        /**
         * [entry]'s form for [word] when [word] is typed in lower case, or with only its first letter
         * a capital (the start of a sentence: "Youtube" -> "YouTube"); null when [word] already is
         * the form, has capitals of its own, or has a period in it (an abbreviation: "i.e.").
         */
        internal fun written(word: String, entry: Entry, casing: Casing = Casing.PLAIN): String? {
            if ('.' in word) return null
            val rest = word.drop(1)
            val plain = word.firstOrNull()?.isLowerCase() == true || rest.isNotEmpty()
            if (!plain || rest != casing.small(rest) || word == entry.form) return null
            return entry.form
        }

        fun load(reader: BufferedReader, casing: Casing = Casing.PLAIN): ProperNouns {
            val entries = ArrayList<Entry>()
            val cues = HashMap<String, MutableSet<Char>>()
            val capitalOnly = HashSet<String>()
            for (line in reader.lineSequence().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }) {
                val parts = line.split(Regex("\\s+"))
                if (parts[0] == CUE_LINE) {
                    val cls = parts.getOrNull(1)?.singleOrNull() ?: continue
                    for (word in parts.drop(2)) cues.getOrPut(casing.lower(word)) { HashSet() } += cls
                    continue
                }
                val mark = parts.getOrNull(1)
                if (mark == CAPITAL_ONLY) {
                    capitalOnly += casing.lower(parts[0])
                    continue
                }
                val ambiguous = mark?.firstOrNull() == AMBIGUOUS || mark?.firstOrNull() == CUE_ONLY
                entries += Entry(
                    parts[0], ambiguous,
                    person = mark?.getOrNull(1)?.takeIf { ambiguous },
                    offered = mark?.firstOrNull() != CUE_ONLY,
                )
            }
            return ProperNouns(entries, cues, capitalOnly, casing)
        }
    }
}
