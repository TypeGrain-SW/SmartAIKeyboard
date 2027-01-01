package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.ln

/**
 * The rules of a language that writes its nouns with a capital and joins them into new words (German, #1033), each
 * switched on by its pack's manifest ([LanguageRules]); no language has them by itself.
 *
 * - [capitals]: a capital inside a sentence tells no name, so a noun is corrected like any other word.
 * - [isCompound]: a word made of two or three nouns of the list is a word, though the list lacks it. A language whose
 *   nouns have no capital (Danish, Dutch, #1087) has no list of them: there any word but the commonest is a part.
 * - [spellingOf]: letters typed out on a foreign keyboard ("Maedchen", "gruen") are put right.
 *
 * The thresholds were measured on the German pack of #1009 with sentences that were never counted: of 996 unknown
 * nouns 53% are read as compounds, and of 11,588 words with one slip 10.
 */
class NounRules private constructor(
    private val lexicon: Lexicon,
    private val names: ProperNouns,
    private val bigrams: BigramModel?,
    /** [LanguageRules.nounCapitals]. */
    val capitals: Boolean,
    private val joints: List<String>?,
    private val digraphs: Map<String, String>,
    private val offeredLetters: String,
    private val casing: Casing,
) {
    private val floor = if (lexicon.size == 0) 0.0 else lexicon.floorLogProb

    /** The letters of the common words, for the words one letter away ([hasCommonNeighbour]). */
    private val letters: CharArray by lazy {
        (0 until minOf(lexicon.size, LETTER_WORDS)).flatMap { lexicon.word(it).asIterable() }.filter(Char::isLetter).distinct().toCharArray()
    }

    /** The last word asked: one press asks for the same word several times. */
    @Volatile private var last: Pair<String, Boolean>? = null

    /**
     * Whether [word] (lower case) is two or three nouns of the list in one (without [capitals], two or three words), with a joint between them or none
     * ("damenumkleide", "gewichtseinheit"). Not one that is two words with their space lost ([isJoinedPair]), nor one
     * a letter away from a common word, which is a slip of it far more often ([hasCommonNeighbour]).
     */
    fun isCompound(word: String): Boolean {
        if (joints == null || word.length !in 2 * MIN_SHORT..MAX_WORD || !word.all(Char::isLetter)) return false
        last?.let { (asked, answer) -> if (asked == word) return answer }
        val answer = parts(word, MAX_PARTS, MIN_SHORT) && !isJoinedPair(word) && !hasCommonNeighbour(word)
        last = word to answer
        return answer
    }

    /** Whether [word] is two to [most] nouns of [shortest] letters or more. */
    private fun parts(word: String, most: Int, shortest: Int): Boolean =
        (shortest..word.length - shortest).any { end ->
            val left = word.substring(0, end)
            isPart(left, FRONT_FROM) && (listOf("") + joints!!).any { joint ->
                val rest = word.substring(end)
                // "wollen" + "wohlfahrt" is no "woll-en-wohlfahrt": with its joint the first part is another word.
                rest.startsWith(joint) && (joint.isEmpty() || !capitals || !isOtherWord(left + joint)) && rest.substring(joint.length).let { right ->
                    (right.length >= shortest && isPart(right, LAST_FROM)) ||
                        // Of three parts none is short: too many words can be read so.
                        (most > 2 && left.length >= MIN_PART && right.length >= 2 * MIN_PART && parts(right, most - 1, MIN_PART))
                }
            }
        }

    /**
     * A noun of the list, not among its rarest words; a short one ("tür") only when it is common and no ordinary word too.
     * Without [capitals] a word that is no name, a short one only when it is common. The words before the place [from] of the
     * list are no parts: the commonest ones stand beside a lost space ("ikkemere").
     */
    private fun isPart(word: String, from: Int): Boolean {
        if (!capitals) return (lexicon.rank(word) ?: return false) in from until (if (word.length >= MIN_PART) Int.MAX_VALUE else SHORT_RANK) && !names.isName(word)
        val name = names.lookup(word) ?: return false
        val logProb = lexicon.logProb(word) ?: return false
        return if (word.length >= MIN_PART) logProb >= floor + PART_LEAD else !name.ambiguous && logProb >= floor + SHORT_LEAD
    }

    /** A word of the list that is no noun. */
    private fun isOtherWord(word: String): Boolean = lexicon.contains(word) && !names.isName(word)

    /** Whether [word] is two words the word pairs have together ("halbenjahr"): the space between them was lost. */
    private fun isJoinedPair(word: String): Boolean = bigrams != null && (1 until word.length).any { i ->
        val left = lexicon.rank(word.substring(0, i))
        val right = if (left == null) null else lexicon.rank(word.substring(i))
        left != null && right != null && bigrams.hasPair(left, right)
    }

    /** Whether a common word is [word] with one letter changed, left out, put in, or swapped with the next. */
    private fun hasCommonNeighbour(word: String): Boolean {
        fun common(w: String) = if (capitals) lexicon.logProb(w).let { it != null && it >= floor + NEIGHBOUR_LEAD } else lexicon.rank(w).let { it != null && it < NEIGHBOUR_RANK }
        return (0..word.length).any { i ->
            val before = word.substring(0, i)
            val after = word.substring(i)
            letters.any { common(before + it + after) } || after.isNotEmpty() && (
                common(before + after.substring(1)) || letters.any { it != after[0] && common(before + it + after.substring(1)) } ||
                    after.length > 1 && common(before + after[1] + after[0] + after.substring(2)))
        }
    }

    /**
     * The word [word] (lower case) stands for with its letters typed out: "maedchen" is "mädchen" ([LanguageRules.digraphs]).
     * Null when there is none, or when [word] is a word itself that is not far rarer than it ("mueller", "neue"). A
     * word of the list never gets one of the [offeredLetters] so: "weiss" is right in Switzerland ([withOffer]).
     */
    fun spellingOf(word: String): String? {
        val (text, logProb) = best(word) ?: return null
        val own = lexicon.logProb(word) ?: return text.takeIf { logProb >= floor + SPELLING_LEAD }
        return text.takeIf { logProb >= own + LISTED_LEAD && !hasOfferedLetter(it) }
    }

    /**
     * Whether [text] is the word [typed] of the list with one of the [offeredLetters] for letters typed out ("weiß" for
     * "weiss"): both are right, so it is only offered, whatever the words around it say.
     */
    fun onlyOffers(typed: String, text: String): Boolean {
        val word = casing.lower(typed)
        val other = casing.lower(text)
        return other.count { it in offeredLetters } > word.count { it in offeredLetters } && typedOut(other) == typedOut(word) && lexicon.contains(word)
    }

    /** [word] with its letters typed out ("weiß" as "weiss"). */
    private fun typedOut(word: String): String = digraphs.entries.fold(word) { text, (typed, letter) -> text.replace(letter, typed) }

    /** [result] with the spelling [spellingOf] holds back offered second ("weiß" for "weiss"), and never put in ([onlyOffers]). */
    fun withOffer(result: Corrector.Result): Corrector.Result {
        val fix = result.autoCorrection
        return if (fix == null || !onlyOffers(result.typed, fix)) offered(result)
        else offered(result.copy(autoCorrection = null, kept = result.kept ?: Corrector.Kept.OFFERED, capitalized = false))
    }

    private fun offered(result: Corrector.Result): Corrector.Result {
        val word = casing.lower(result.typed)
        val own = (if (digraphs.isEmpty()) null else lexicon.logProb(word)) ?: return result
        val (spelling, logProb) = best(word) ?: return result
        if (!hasOfferedLetter(spelling) || logProb < own + OFFER_LEAD) return result
        val text = Corrector.matchCase(result.typed, spelling, casing)
        if (text == result.typed || text == casing.upper(result.typed)) return result
        val others = result.suggestions.filterNot { it.text.equals(text, ignoreCase = true) }
        val offer = Corrector.Suggestion(text, logProb, 0.0, Corrector.Kind.CORRECTION)
        return result.copy(
            suggestions = (others.take(OFFERED_AT) + offer + others.drop(OFFERED_AT)).take(maxOf(result.suggestions.size, OFFERED_AT + 1)),
            kept = if (result.autoCorrection == null) result.kept ?: Corrector.Kept.OFFERED else result.kept,
        )
    }

    private fun hasOfferedLetter(word: String): Boolean = word.any { it in offeredLetters }

    /** The commonest word of the list that [word] is with some of its [digraphs] read as their letter. */
    private fun best(word: String): Pair<String, Double>? {
        if (word.length > MAX_WORD || digraphs.keys.none { it in word }) return null
        var found: Pair<String, Double>? = null
        fun read(at: Int, made: String, changes: Int) {
            if (at == word.length) {
                val logProb = (if (changes == 0) null else lexicon.logProb(made)) ?: return
                if (found.let { it == null || logProb > it.second }) found = made to logProb
                return
            }
            if (changes < MAX_CHANGES) for ((typed, letter) in digraphs) {
                if (word.startsWith(typed, at)) read(at + typed.length, made + letter, changes + 1)
            }
            read(at + 1, made + word[at], changes)
        }
        read(0, "", 0)
        return found
    }

    companion object {
        /** The rules [rules] switch on for a language of these lists; null when it has none of them. */
        fun of(rules: LanguageRules, lexicon: Lexicon, names: ProperNouns, bigrams: BigramModel?, casing: Casing = Casing.PLAIN): NounRules? =
            if (!rules.nounCapitals && rules.compoundJoints == null && rules.digraphs.isEmpty()) null
            else NounRules(lexicon, names, bigrams, rules.nounCapitals, rules.compoundJoints, rules.digraphs, rules.offeredLetters, casing)

        private const val MAX_PARTS = 3
        private const val MIN_PART = 4
        private const val MIN_SHORT = 3
        /** No longer word is looked at: [best] goes one call deeper with each letter. */
        private const val MAX_WORD = 40
        private const val LETTER_WORDS = 3000
        private const val MAX_CHANGES = 3
        private const val OFFERED_AT = 1

        /** How many times as common as the rarest word of the list: a part, a short part, and a word whose slip this may be. */
        private val PART_LEAD = ln(5.0)
        private val SHORT_LEAD = ln(100.0)
        private val NEIGHBOUR_LEAD = ln(20.0)

        /**
         * The same without [capitals], by the place in the list, whose rarest words are not as rare in every language: where a
         * part before another and the last part begin, and the end for a short part and for a word whose slip this may be.
         * Chosen for Danish, Norwegian, Swedish and Dutch on sentences never counted, and measured on others (#1087).
         */
        private const val FRONT_FROM = 1_000
        private const val LAST_FROM = 200
        private const val SHORT_RANK = 5_000
        private const val NEIGHBOUR_RANK = 30_000

        /** The same for the right spelling of a word the list lacks: a rare one may be another word. */
        private val SPELLING_LEAD = ln(10.0)

        /** How many times as common as a listed word its other spelling is to go in for it ("koenig": 299, "mueller": 111). */
        private val LISTED_LEAD = ln(150.0)

        /** The same for a spelling that is only offered. */
        private val OFFER_LEAD = ln(10.0)
    }
}