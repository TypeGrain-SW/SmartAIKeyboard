package com.github.dm17ryk.smartaikeyboard.engine

import java.io.Reader
import java.util.Locale

/**
 * The rude words of one language (#907): swearing, slurs and crude names the keyboard does not offer by
 * itself, unless an adult asked for them ([Corrector.offerRude]) or the user writes them often. Unlike the
 * user's Never suggest list ([BlockedWords]) they are learned like any word, and one typed stays as typed.
 *
 * Read from assets/rude/<lang>.txt ([LanguageEntry.RUDE]), one entry a line: a word, a stem ("stem*": every
 * word that starts so, since the keyboard also makes up forms the dictionary lacks), or either after a "!":
 * not rude, though a stem covers it. Words compare as [BlockedWords.key] has them (any case, "ё" as "е"),
 * also with one of the language's attached prefixes before them ([LanguageRules.wordPrefixes]: Hebrew's "ה").
 */
class RudeWords private constructor(
    private val words: Set<String>,
    private val stems: Set<String>,
    private val fineWords: Set<String>,
    private val fineStems: Set<String>,
    private val prefixes: List<String>,
) {
    val isEmpty: Boolean get() = words.isEmpty() && stems.isEmpty()

    private val stemLengths: IntRange = lengths(stems)
    private val fineLengths: IntRange = lengths(fineStems)

    /** Whether the one word [word] is rude. */
    operator fun contains(word: String): Boolean {
        if (isEmpty) return false
        val key = BlockedWords.key(word)
        val readings = listOf(key) + prefixes.mapNotNull { p -> key.takeIf { it.startsWith(p) }?.drop(p.length)?.takeIf { it.length >= MIN_AFTER_PREFIX } }
        if (readings.any { it in fineWords || startsWithOne(it, fineStems, fineLengths) }) return false
        return readings.any { it in words || startsWithOne(it, stems, stemLengths) }
    }

    /**
     * The rude words in [text] as written there, in lower case: the text itself when it is one word,
     * otherwise its words, and the parts of a compound ("kiss-ass"). A compound that is not rude by the
     * list ("!hell-bent*") has none. Run on every suggestion of every key press: one word is one look-up.
     */
    fun rudeIn(text: String): List<String> {
        if (isEmpty) return emptyList()
        if (text.all { it.isLetterOrDigit() }) return if (text in this) listOf(text.lowercase(Locale.ROOT)) else emptyList()
        return text.split(' ').flatMap { word ->
            when {
                word.isEmpty() || isFine(word) -> emptyList()
                word in this -> listOf(word.lowercase(Locale.ROOT))
                else -> PART.findAll(word).map { it.value }.filter { it in this }.map { it.lowercase(Locale.ROOT) }.toList()
            }
        }
    }

    private fun isFine(word: String): Boolean {
        val key = BlockedWords.key(word)
        return key in fineWords || startsWithOne(key, fineStems, fineLengths)
    }

    override fun toString(): String = "RudeWords(${words.size} words, ${stems.size} stems)"

    companion object {
        val EMPTY = RudeWords(emptySet(), emptySet(), emptySet(), emptySet(), emptyList())

        /** A letter or two after a prefix are no word of the list, only the end of another word. */
        private const val MIN_AFTER_PREFIX = 3
        private const val COMMENT = '#'
        private const val FINE = '!'
        private const val ANY_ENDING = '*'
        private val PART = Regex("""[\p{L}\p{M}\p{N}]+""")

        /** The list in [reader]; [prefixes] are the language's attached ones ([LanguageRules.wordPrefixes]). The caller closes it. */
        fun load(reader: Reader, prefixes: List<String> = emptyList()): RudeWords {
            val entries = reader.readLines().map(String::trim).filter { it.isNotEmpty() && it[0] != COMMENT }
            val (fine, rude) = entries.partition { it[0] == FINE }
            fun stemsOf(lines: List<String>) = lines.filter { it.last() == ANY_ENDING }.mapTo(HashSet()) { BlockedWords.key(it) }
            fun wordsOf(lines: List<String>) = lines.filter { it.last() != ANY_ENDING }.mapTo(HashSet()) { BlockedWords.key(it) }
            return RudeWords(wordsOf(rude), stemsOf(rude), wordsOf(fine), stemsOf(fine), prefixes)
        }

        private fun lengths(stems: Set<String>): IntRange =
            if (stems.isEmpty()) IntRange.EMPTY else stems.minOf { it.length }..stems.maxOf { it.length }

        private fun startsWithOne(key: String, stems: Set<String>, lengths: IntRange): Boolean =
            (lengths.first..minOf(lengths.last, key.length)).any { key.substring(0, it) in stems }
    }
}
