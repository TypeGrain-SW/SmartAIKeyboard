package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.ln

/**
 * Particles a language attaches with a hyphen to a pronoun or adverb: Russian "-то", "-либо",
 * "-нибудь" after the word and "кое-" before it ("кто-то", "кое-что").
 */
data class HyphenParticles(val suffixes: List<String>, val prefixes: List<String>) {
    companion object {
        val NONE = HyphenParticles(emptyList(), emptyList())
    }
}

/**
 * The hyphenated words of a dictionary (#177), for typing them back when the hyphen was left out
 * ("ктото") or a space typed in its place ("кто то").
 *
 * A hyphenated word is only ever produced when the dictionary prefers it over the same letters
 * written as one word: "кто-то" (71353) over "ктото" (38), but never "так-же" (57) over "также"
 * (31756). Words the dictionary does not list are never produced, with one exception: a particle
 * ([HyphenParticles]) on a base the dictionary writes with two particles ("чьего-нибудь" and
 * "чьего-либо" make "чьего" a base, so "чьегото" becomes "чьего-то"), and only when the input is not
 * itself a common word. Letters that are also a far more common word with one stray key ("ahere":
 * "here") are not put back on their own ([isStrayLetter], #586).
 *
 * Stammered words ("н-нет", "w-will", "красное-красное") are never put together from their letters.
 * [rules] null: the language gets no hyphens back (Hebrew has no maqaf for now); nothing is found.
 * [strayLetterGap]: see [isStrayLetter].
 */
internal class Hyphens(
    private val lexicon: Lexicon,
    rules: HyphenParticles?,
    private val strayLetterGap: Double = Corrector.Config().let { it.alpha * (it.extraCost - it.hyphenMissCost) },
) {

    /** False for a language whose hyphens are not put back. */
    val enabled: Boolean = rules != null

    private val particles = rules ?: HyphenParticles.NONE

    /**
     * Letters of a preferred hyphenated word without its hyphens -> the word's id ("ктото" -> the id
     * of "кто-то"). An id, not the word: a mapped dictionary (#644) makes each word asked for a
     * String of its own, which this would keep.
     */
    private val byLetters = HashMap<String, Int>()

    /**
     * Indefinite pronouns and adverbs: words the dictionary writes with two particles or more ("кто"
     * from "кто-то" and "кто-нибудь", "что" from "что-то" and "кое-что"). The emphatic "-то" goes on
     * any word ("это-то"), which makes no base: "это то" stays two words.
     */
    private val bases: Set<String>

    /**
     * Words the dictionary writes with only one particle, by how much more often (log) it has them without it (#1018),
     * up to [SOME_WITH_PARTICLE]: "вообще" 1.5 times, "почему" 143 times. Read only where a letter of the particle is
     * lost ([ofJoinedCut]).
     */
    private val withOneParticle: Map<String, Double>

    init {
        val particleCount = HashMap<String, Int>()
        val gaps = HashMap<String, Double>()
        // Letters a stray-key reading took from their most frequent hyphenated word: no rarer one stands in.
        val stray = HashSet<String>()
        // Ids are frequency ranks, so the first word met for some letters is the most frequent one.
        for (id in 0 until if (enabled) lexicon.size else 0) {
            val word = lexicon.word(id)
            val parts = partsOf(word) ?: continue
            val letters = parts.joinToString("")
            if (letters.length >= MIN_LETTERS && isPreferred(word) && letters !in byLetters && letters !in stray) {
                if (isStrayLetter(word, parts, letters)) stray += letters else byLetters[letters] = id
            }
            if (parts.size != 2) continue
            val (first, second) = parts
            if (second in particles.suffixes && isBase(first)) {
                particleCount.merge(first, 1, Int::plus)
                val gap = (lexicon.logProb(first) ?: 0.0) - (lexicon.logProb(word) ?: Double.NEGATIVE_INFINITY)
                if (gap <= SOME_WITH_PARTICLE) gaps.merge(first, gap, ::minOf)
            }
            if (first in particles.prefixes && isBase(second)) particleCount.merge(second, 1, Int::plus)
        }
        bases = particleCount.filterValues { it >= MIN_PARTICLES }.keys
        withOneParticle = gaps - bases
    }

    /**
     * The hyphenated word [parts] spell when joined by hyphens ("кто", "то" -> "кто-то"), when the
     * dictionary lists it and prefers it to the parts written as one word; null otherwise.
     */
    fun ofParts(parts: List<String>): String? {
        if (!enabled || parts.size < 2) return null
        val word = parts.joinToString("-")
        return word.takeIf { partsOf(it) != null && lexicon.contains(it) && isPreferred(it) }
    }

    /**
     * The hyphenated word [typed] (lower case, no hyphen) stands for: a dictionary word with the
     * same letters ("изза" -> "из-за"), or a particle on a known base ("чьегото" -> "чьего-то").
     */
    fun ofJoined(typed: String): String? {
        if (typed.length < MIN_LETTERS || !typed.all(Char::isLetter)) return null
        byLetters[typed]?.let { return lexicon.word(it) }
        for (suffix in particles.suffixes) {
            val base = typed.removeSuffix(suffix)
            if (base.length == typed.length || base !in bases) continue
            particleForm("$base-$suffix", typed, base)?.let { return it }
        }
        for (prefix in particles.prefixes) {
            val base = typed.removePrefix(prefix)
            if (base.length == typed.length || base !in bases) continue
            particleForm("$prefix-$base", typed, base)?.let { return it }
        }
        return null
    }

    /**
     * The hyphenated word [typed] (lower case, no hyphen, no dictionary word) stands for with the last
     * letter of its particle lost: "какт" -> "как-то" (#895). Only a word the dictionary has.
     */
    fun ofJoinedCut(typed: String): String? {
        if (typed.length < MIN_LETTERS || lexicon.contains(typed)) return null
        for (suffix in particles.suffixes) {
            val cut = suffix.dropLast(1)
            val base = typed.removeSuffix(cut)
            if (cut.isEmpty() || base.length == typed.length || base !in bases && base !in withOneParticle) continue
            "$base-$suffix".takeIf { lexicon.contains(it) && isPreferred(it) }?.let { return it }
        }
        return null
    }

    /**
     * Whether a word of [ofJoinedCut] made of [base] is mostly the one meant: [base] takes particles ([bases]), or stands
     * with this one at least once for [OFTEN_WITH_PARTICLE] times without it ("вообще", "наконец"). Not "почему" and
     * "том", 140 times as common alone: there a stray last key is about as likely.
     */
    fun isOftenWithParticle(base: String): Boolean = base in bases || (withOneParticle[base] ?: Double.MAX_VALUE) <= OFTEN_WITH_PARTICLE

    /**
     * The hyphenated word [typed] (lower case, no hyphen, no dictionary word) stands for with the first letter of its
     * particle doubled: "почемутто" -> "почему-то" (#1018). The same words as with the letter once ([ofJoined]); not
     * where the letters before the particle are a word with that letter ("тутто" is "тут-то", not "ту-то").
     */
    fun ofJoinedDoubled(typed: String): String? {
        if (typed.length <= MIN_LETTERS || lexicon.contains(typed)) return null
        for (suffix in particles.suffixes) {
            val base = typed.removeSuffix(suffix)
            if (base.length == typed.length || base.lastOrNull() != suffix.first() || lexicon.contains(base)) continue
            ofJoined(base.dropLast(1) + suffix)?.takeIf { it == "${base.dropLast(1)}-$suffix" }?.let { return it }
        }
        return null
    }

    /** [parts] are a base and a particle that goes on it with a hyphen: "что", "то" or "кое", "что". */
    fun isParticleForm(parts: List<String>): Boolean {
        val (first, second) = parts.takeIf { it.size == 2 } ?: return false
        return second in particles.suffixes && first in bases || first in particles.prefixes && second in bases
    }

    /**
     * Whether the dictionary has [word] twice with a hyphen, once at least for [OFTEN_TWICE] times it stands alone (#818):
     * "вот-вот" (94 times), "win-win" (101), "סוף-סוף" (18), not the repetitions of subtitles ("привет-привет", 881).
     */
    fun isOftenTwice(word: String): Boolean {
        val twice = lexicon.logProb("$word-$word") ?: return false
        return (lexicon.logProb(word) ?: return false) - twice <= OFTEN_TWICE
    }

    /**
     * Whether [parts] are a word and the emphatic particle it seldom takes (#818): "меня-то" stands once for 2,800 times
     * "меня" and "так-то" once for 383, against 1.5 for "вообще-то". Not a base ([bases]), nor a particle that is hardly
     * a word of its own ("нибудь").
     */
    fun isRareEmphatic(parts: List<String>): Boolean {
        val (first, second) = parts.takeIf { it.size == 2 } ?: return false
        return second in particles.suffixes && first !in withOneParticle && !isSpaceMisspelling(parts, "$first-$second")
    }

    /**
     * [parts] typed apart can only be the hyphenated [word]: a particle written apart ("кто то",
     * "кое что"), or a part the dictionary has on its own [BOUND_RATIO] times less often than
     * inside [word] ("русски" 61 against "по-русски" 478).
     */
    fun isSpaceMisspelling(parts: List<String>, word: String): Boolean {
        if (isParticleForm(parts)) return true
        val wordLogProb = lexicon.logProb(word) ?: return false
        return parts.any { part -> (lexicon.logProb(part) ?: return true) + BOUND_RATIO < wordLogProb }
    }

    /**
     * A hyphenated dictionary word that loses to the same letters written as one word: the dictionary
     * has the joined spelling [PREFERRED_MARGIN] times more often ("так-же" 57 against "также"
     * 31756), so it is a subtitle typo and never offered. A word about as common as its joined
     * spelling ("e-mail" 8903 and "email" 6010) is a fine spelling and is offered as before.
     */
    fun isDominated(word: String): Boolean {
        if (!enabled || word.indexOf('-') <= 0) return false
        val hyphenated = lexicon.logProb(word) ?: return false
        val joined = lexicon.logProb(word.replace("-", "")) ?: return false
        return joined - hyphenated >= PREFERRED_MARGIN
    }

    /**
     * [form] for [typed] made of a particle and [base]: not when the dictionary has [form] and
     * prefers the joined spelling, nor when [typed] is a word of its own about as common as
     * [base] ("зато" is "за" + "то", and a word).
     */
    private fun particleForm(form: String, typed: String, base: String): String? {
        if (lexicon.contains(form)) return form.takeIf { isPreferred(it) }
        val typedLogProb = lexicon.logProb(typed) ?: return form
        val baseLogProb = lexicon.logProb(base) ?: return null
        return form.takeIf { typedLogProb + RARE_GAP < baseLogProb }
    }

    /** The dictionary has [word] (hyphenated) clearly more often than its letters written as one word. */
    private fun isPreferred(word: String): Boolean {
        val hyphenated = lexicon.logProb(word) ?: return false
        val joined = lexicon.logProb(word.replace("-", "")) ?: return true
        return hyphenated - joined >= PREFERRED_MARGIN
    }

    /**
     * Whether the [letters] of the hyphenated [word] read better as another dictionary word with one
     * stray key (#586): a part of one letter whose removal leaves a word ("ahere" is "a-here", 25 in
     * the subtitles, but also "here", 3138591, with an "a" pressed first; "ican" is "i-can" or "i
     * can"). That reading wins when the other word is more common than [word] by more than
     * [strayLetterGap] (log): the corrector's price of an extra letter with no neighbouring key to
     * explain it over that of a hyphen left out, 164 times at the usual costs. Then [word] is not put
     * back on its own, ahead of everything else: it is one candidate among the others (the search
     * finds it at [Corrector.Config.hyphenMissCost]), scored as usual. "t-shirt" (5219, "shirt"
     * 30183) and "в-третьих" (380, "третьих" 201) still are. The word pair data split hyphenated
     * words into their parts, so this is judged without the word before. Letters the dictionary has
     * as a word of their own ("xray") are judged as that word ([Corrector]'s real-word bar), not as
     * a typo of another, so the word for them stays.
     */
    private fun isStrayLetter(word: String, parts: List<String>, letters: String): Boolean {
        if (lexicon.contains(letters)) return false
        val wordLogProb = lexicon.logProb(word) ?: return false
        return parts.indices.any { i ->
            if (parts[i].length != 1) return@any false
            val rest = parts.filterIndexed { j, _ -> j != i }
            val restLogProb = lexicon.logProb(rest.joinToString("")) ?: lexicon.logProb(rest.joinToString("-"))
            restLogProb != null && restLogProb - wordLogProb > strayLetterGap
        }
    }

    private fun isBase(word: String) = word.length >= MIN_BASE && lexicon.contains(word)

    companion object {
        /** Shortest input (in letters) that is read as a hyphenated word typed without its hyphen. */
        private const val MIN_LETTERS = 4
        /** Shortest base a particle is put on ("кто", "где"; not "а" of "а-то"). */
        private const val MIN_BASE = 2
        /** Particles a word must take in the dictionary to be a base ([bases]). */
        private const val MIN_PARTICLES = 2
        /** See [isOftenTwice]: 120 times. */
        private val OFTEN_TWICE = ln(120.0)
        /** See [isOftenWithParticle]: 20 times. */
        private val OFTEN_WITH_PARTICLE = ln(20.0)
        /** The most a word stands without its particle for once with it to be in [withOneParticle] (200 times). */
        private val SOME_WITH_PARTICLE = ln(200.0)
        /**
         * How much more often the dictionary must have one spelling than the other to prefer it:
         * three times ("email" 6010 and "e-mail" 8903 are both fine spellings: each stays as typed,
         * and both are offered).
         */
        private val PREFERRED_MARGIN = ln(3.0)
        /** A typed word this much rarer than its base reads as a typo for the particle form (1000 times). */
        private val RARE_GAP = ln(1000.0)
        /** A part this much rarer on its own than inside its hyphenated word is not a word apart (5 times). */
        private val BOUND_RATIO = ln(5.0)

        /**
         * The letter groups of a hyphenated word ("кто-то" -> [кто, то]); null for anything else,
         * and for a stammer or a drawn-out sound, where a group starts with the one before ("н-нет",
         * "хе-хе") or only repeats its last letter ("что-о").
         */
        fun partsOf(word: String): List<String>? {
            if (word.indexOf('-') <= 0) return null
            val parts = word.split('-')
            if (parts.any { p -> p.isEmpty() || !p.all(Char::isLetter) }) return null
            return parts.takeIf { p -> p.zipWithNext().none { (a, b) -> b.startsWith(a) || b.all { it == a.last() } } }
        }
    }
}
