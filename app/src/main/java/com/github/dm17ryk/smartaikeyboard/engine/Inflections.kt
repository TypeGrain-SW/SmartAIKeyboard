package com.github.dm17ryk.smartaikeyboard.engine

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ln

/**
 * Forms of a word that the dictionary is missing (#284).
 *
 * The dictionary is a frequency list cut at a minimum count, so it keeps the common forms of a
 * rare word and drops the others: it has "хризантемы" (57) but not "хризантема". Without this the
 * corrector can read a typo of the missing form, or even the form typed right, only as the form the
 * dictionary has, whatever ending was typed.
 *
 * The dictionary itself shows how its words change their endings: most words that end in "мы" have a
 * form in "ма" too ("темы", "тема"), most English words in "rs" one without the "s" ("players",
 * "player"), while hardly any word in "rs" has one in "rd". [reliability] measures that for any two
 * endings after a letter; [unseenLogProb] turns it into the probability of an unseen form. Nothing
 * here knows a language: the endings are whatever the dictionary's words do.
 */
internal class Inflections(
    private val lexicon: Lexicon,
    /** The language's final letter forms and the letter of each ([LanguageRules.finalForms]). */
    finalForms: Map<Char, Char> = emptyMap(),
) {

    /** Each letter with a final form -> that form (Hebrew כ -> ך). */
    private val toFinal: Map<Char, Char> = finalForms.entries.associate { (final, regular) -> regular to final }

    /** Each final form -> its letter (Hebrew ך -> כ). */
    private val toRegular: Map<Char, Char> = finalForms

    /** Word ids by their last letter and by their last two letters (the keys). */
    private val byEnding: Map<String, IntArray>

    /** [reliability] of each rule asked for; a rule is worked out once. */
    private val reliabilities = ConcurrentHashMap<String, Double>()

    /** Log-probability of the rarest dictionary word: every form the dictionary lacks is rarer. */
    private val floorLogProb: Double = if (lexicon.size == 0) 0.0 else lexicon.logProb(lexicon.size - 1)

    init {
        val lists = HashMap<String, IntList>()
        for (id in 0 until lexicon.size) {
            val word = lexicon.word(id)
            lists.getOrPut(word.takeLast(1)) { IntList() }.add(id)
            if (word.length >= 2) lists.getOrPut(word.takeLast(2)) { IntList() }.add(id)
        }
        byEnding = lists.mapValues { it.value.toArray() }
    }

    /**
     * Of the dictionary's words made of a stem ending in [last] and the ending [from], the share
     * that also has the form with the ending [to] (each word read with a stem of [MIN_STEM] letters
     * or more; the [MAX_WORDS] most common of them): 0.6 means 6 in 10 of those words show both
     * forms. 0 when fewer than [MIN_WORDS] words end so, too few to tell.
     */
    fun reliability(last: Char, from: String, to: String): Double {
        val regular = regularLetter(last)
        return reliabilities.getOrPut("$regular$from\u0000$to") { measure(regular, from, to) }
    }

    private fun measure(last: Char, from: String, to: String): Double {
        val suffix = join(last.toString(), from)
        val words = byEnding[suffix.takeLast(2)] ?: return 0.0
        var seen = 0
        var both = 0
        // Ids are frequency ranks: the most common words ending so are the ones counted.
        for (id in words) {
            val word = lexicon.word(id)
            val stemLength = word.length - from.length
            if (stemLength < MIN_STEM || !word.endsWith(suffix)) continue
            seen++
            if (lexicon.contains(join(word.substring(0, stemLength), to))) both++
            if (seen == MAX_WORDS) break
        }
        return if (seen < MIN_WORDS) 0.0 else both.toDouble() / seen
    }

    /**
     * Log-probability of a form the dictionary lacks, of a word whose other form has [seenLogProb],
     * by a rule of [reliability]. It is rarer than every dictionary word (it was cut), and the more
     * common the form that was kept, the less likely its sibling was cut: each step of the kept form
     * above the rarest word takes as much off the missing one.
     */
    fun unseenLogProb(seenLogProb: Double, reliability: Double): Double =
        floorLogProb + ln(reliability) - maxOf(0.0, seenLogProb - floorLogProb)

    /** A small growable list of ints, to group the word ids without boxing them. */
    private class IntList {
        private var items = IntArray(4)
        private var size = 0

        fun add(value: Int) {
            if (size == items.size) items = items.copyOf(size * 2)
            items[size++] = value
        }

        fun toArray(): IntArray = items.copyOf(size)
    }

    companion object {
        /** Shortest stem an ending is changed on: shorter words are too easily another word. */
        const val MIN_STEM = 3

        /** Fewest dictionary words ending in a stem letter and an ending before a rule about them counts. */
        private const val MIN_WORDS = 20

        /** Most words a rule is measured on, so that a new rule costs little while typing. */
        private const val MAX_WORDS = 1000
    }

    private fun regularLetter(ch: Char): Char = toRegular[ch] ?: ch

    /**
     * [stem] with [ending], the letter where they meet written as it is at the end of a word or
     * inside one ([LanguageRules.finalForms]): Hebrew "מלכ" + "" -> "מלך", "מלך" + "ים" -> "מלכים".
     */
    fun join(stem: String, ending: String): String {
        if (stem.isEmpty()) return ending
        val last = stem.last()
        val letter = if (ending.isEmpty()) toFinal[last] ?: last else regularLetter(last)
        return if (letter == last) stem + ending else stem.dropLast(1) + letter + ending
    }
}
