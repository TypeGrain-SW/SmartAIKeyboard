package com.github.dm17ryk.smartaikeyboard.engine

import java.text.Normalizer
import java.util.Locale

/**
 * Languages with the same letters, typed on one page (#980): English and Spanish, Russian and Ukrainian. Each has its own
 * [Corrector]; here their answers for one word become one.
 *
 * - The languages of the last words tell which one leads ([Reading.lead]). It is asked first, and alone when it knows the word.
 * - A word that is right in one of them is never made a word of another ([Reading.isRightIn]).
 * - A word that none knows is searched in each, and the best answer counts: how likely the correction is, less how
 *   far its language is from that of the last words.
 *
 * [parts]: the language of the page first, then the others as the user ordered them; only those whose words are at hand.
 */
class SharedLetters(private val parts: List<Part>, private val rules: Rules = Rules()) {

    /**
     * A language and its [corrector]. [ownPage]: it has another page than the one on the screen (Ukrainian beside
     * Russian); [fits]: whether that page can write a letter of it. A word with a letter that does not fit is only offered.
     */
    class Part(val lang: String, val corrector: Corrector, val ownPage: Boolean = false, val fits: (Char) -> Boolean = { true }) {
        /** [word] in the small letters of this language; [plain]: those by the plain rules (#1100). */
        internal fun lower(word: String, plain: String): String = corrector.casing.lower(word, plain)
    }

    /** All in the natural logarithm of a probability, as the scores of a [Corrector.Suggestion]. */
    class Rules(
        /** What each further word back tells of the language, of what the one after it tells. */
        val decay: Double = 0.5,
        /** The most that one word before tells for a language. */
        val wordCap: Double = 6.0,
        /** The most that all the words before tell against one. */
        val cap: Double = 6.0,
        /** A language after the first one of the page. */
        val order: Double = 0.5,
        /** A language that has a page of its own. */
        val ownPage: Double = 2.0,
        /** How common a word of a list counts that the list does not have. */
        val missing: Double = -17.0,
        /** How much rarer than the correction a word may be and still be a right one, not a stray one of a long list. */
        val rarer: Double = 5.0,
        /** A word this common is always a right one: "dont" in French, whatever English would make of it. */
        val common: Double = -10.5,
        /** By how much the best correction must lead those of the other languages. */
        val margin: Double = 0.7,
    )

    /** What one word gets: the [result], and the language [part] it is from. */
    class Answer(val result: Corrector.Result, val part: Part, from: Corrector.Result = result) {
        /** [result] with the words and scores of [part] alone, for what its corrector reads later: the strip's are of all languages. */
        val own: Corrector.Result = if (from === result) result else from.copy(
            autoCorrection = result.autoCorrection, typedIsKnown = result.typedIsKnown, kept = result.kept, capitalized = result.capitalized, nameCue = result.nameCue,
        )
    }

    /**
     * What stands before the word: the word right before it ([previous], as [Corrector.correct] takes it), the word a name
     * is read after ([cue]), the words of the sentence and all the last [words], the nearest first. [chosen]: the page was
     * switched just now, so the word is meant in its language. [langs]: the languages of the words of the sentence, as far as
     * known: one of a language that takes no part here ("link" between Russian words) is no word of these.
     */
    fun reading(previous: String?, cue: String?, sentence: List<String>, words: List<String>, chosen: Boolean = false, langs: List<String?> = emptyList()) =
        Reading(previous, cue, sentence, words, chosen, langs)

    inner class Reading internal constructor(
        private val previous: String?, private val cue: String?, sentence: List<String>, words: List<String>, chosen: Boolean, langs: List<String?>,
    ) {
        /** How far each language is from that of the last words. */
        private val behind: DoubleArray = run {
            val told = DoubleArray(parts.size)
            var weight = 1.0
            for (word in words) {
                val common = commonness(word) ?: continue
                val most = common.max()
                for (i in parts.indices) told[i] += weight * maxOf(common[i] - most, -rules.wordCap)
                weight *= rules.decay
            }
            val most = told.max()
            DoubleArray(parts.size) { i ->
                if (chosen) { if (i == 0) 0.0 else rules.cap }
                else minOf(most - told[i], rules.cap) + (if (i == 0) 0.0 else rules.order) + (if (parts[i].ownPage) rules.ownPage else 0.0)
            }
        }

        private val order: List<Int> = parts.indices.sortedBy { behind[it] }

        /** The language that is asked first. */
        val lead: Part get() = parts[order[0]]

        /** The word each language is read after: the word before when it is of that language or of none, else the last one of its own in the sentence. */
        private val said: List<String?> = parts.indices.map { i ->
            val of = sentence.mapIndexed { at, word -> commonness(word)?.let { c -> i.takeIf { c[i] == c.max() } ?: -1 } ?: if (isOutside(langs.getOrNull(at))) -1 else i }
            if (of.isEmpty() || of[0] == i) null else of.indexOf(i).takeIf { it >= 0 }?.let(sentence::get)
        }

        /**
         * Whether [text], which the language that leads would make of the [typed] word or halves later on, may go in: the page
         * has its letters, and what was typed is not right in another language already ([isRightIn]).
         */
        fun mayPutIn(text: String, typed: List<String>): Boolean = typed.size == 1 && sameLetters(text, typed[0]) ||
            fitsPage(lead, text, typed.joinToString("")) && !typed.all { word -> word.lowercase(Locale.ROOT).let { plain -> order.drop(1).any { i -> parts[i].lower(word, plain).let { parts[i].corrector.isKnown(it) && isRightIn(i, it, text) } } } }

        /** [typed] with a period is a short form of any of the languages, and stays ([Corrector.keepsAtPeriod]). */
        fun keepsAtPeriod(typed: String, ownCapital: Boolean): Boolean = parts.any { it.corrector.keepsAtPeriod(typed, ownCapital) }

        /** The language of the page. */
        val page: Part get() = parts[0]

        /** The word the language of [part] was read after instead of the word before, as [Corrector.correct] takes it. */
        fun saidIn(part: Part): String? = said[parts.indexOf(part)]

        /** [word], unknown to the language that leads, is a word of another one. */
        fun isElsewhere(word: String): Boolean {
            val plain = word.lowercase(Locale.ROOT)
            return !lead.corrector.isKnown(lead.lower(word, plain)) && order.drop(1).any { parts[it].corrector.isKnown(parts[it].lower(word, plain)) }
        }

        fun correct(typed: String, touches: List<Touch?>? = null, autoCapital: Boolean = false, ownCapital: Boolean = false): Answer {
            fun ask(i: Int) = parts[i].corrector.correct(typed, previous, touches, autoCapital, cue, ownCapital, said[i])
            val plain = typed.lowercase(Locale.ROOT)
            fun lower(i: Int) = parts[i].lower(typed, plain)
            val first = ask(order[0])
            val fix = first.autoCorrection
            // The usual word: known, and it stays. No other language is searched.
            if (first.typedIsKnown && (fix == null || sameLetters(fix, typed))) return Answer(first, lead)
            val owners = order.drop(1).filter { parts[it].corrector.isKnown(lower(it)) }.sortedByDescending { (parts[it].corrector.logProbOf(lower(it)) ?: rules.missing) - behind[it] }
            // A stray of one language is no reason to change a right word of a third.
            val owner = owners.firstOrNull { fix == null || isRightIn(it, lower(it), fix) }
            if (owner != null) {
                val part = parts[owner]
                val own = ask(owner)
                if (first.typedIsKnown) return Answer(kept(first, first.suggestions), part, own)
                // The strip still offers what the language that leads would have made of it.
                val offered = merged(typed, listOf(order[0] to first, owner to own))
                // Its own capital ("haus" is "Haus") is no other word.
                val written = own.autoCorrection?.takeIf { sameLetters(it, typed) }
                return Answer(if (written != null) own.copy(suggestions = offered) else kept(own, offered), part, own)
            }
            if (first.typedIsKnown || owners.isNotEmpty()) {
                if (fix == null || fitsPage(lead, fix, typed)) return Answer(first, lead)
                return Answer(first.copy(autoCorrection = null, kept = Corrector.Kept.OFFERED, capitalized = false, nameCue = false), lead)
            }
            return bestOf(typed, order.map { it to ask(it) })
        }

        /**
         * [lower] is a right word in the language [i], so it is not made [fix]: the user taught it there, it is one of the
         * common words, or not far rarer than the correction. A long list has strays too: "teh" and "dia" (día) stand in
         * lists where they are no words, and those do not hold a correction up.
         */
        private fun isRightIn(i: Int, lower: String, fix: String): Boolean {
            val of = parts[i].corrector
            if (of.isOwnWord(lower)) return true
            val typed = of.logProbOf(lower) ?: return true // a prefix and a word, say: right by the language's rules
            val meant = lead.corrector.casing.lower(fix).split(' ').minOf { lead.corrector.logProbOf(it) ?: rules.missing }
            return typed >= rules.common || typed - behind[i] >= meant - rules.rarer
        }

        /**
         * What a suggestion of the language [i] counts in the choice. The word that language puts in counts as the best of its
         * words, also when a table or a rule chose it ("don't" for "dont") and its own score is low.
         */
        private fun score(i: Int, r: Corrector.Result, s: Corrector.Suggestion): Double {
            if (!isFix(r, s)) return s.score - behind[i]
            val best = r.suggestions.filter { !it.offeredOnly && it.kind != Corrector.Kind.COMPLETION }.maxOfOrNull { it.score } ?: s.score
            return maxOf(best, s.score) + AHEAD - behind[i]
        }

        /** The suggestions of all [results]: [typed] with its accents, then the best first, no more of them than one language gives. */
        private fun merged(typed: String, results: List<Pair<Int, Corrector.Result>>): List<Corrector.Suggestion> =
            results.flatMap { (i, r) -> r.candidates().filter { counts(r, it) }.map { score(i, r, it) to it } }
                .sortedWith(compareByDescending<Pair<Double, Corrector.Suggestion>> { onlyMarksDiffer(it.second.text, typed) }.thenByDescending { it.first })
                .map { it.second }.distinctBy { it.text.lowercase(Locale.ROOT) }.take(results.maxOf { (_, r) -> r.suggestions.count { counts(r, it) } })
                .let { list -> results.flatMap { (_, r) -> r.suggestions.filterNot { counts(r, it) } }.firstOrNull()?.let { list.take(1) + it + list.drop(1) } ?: list }

        /** The answer for a word that no language knows, from the [results] of all, the leading one first. */
        private fun bestOf(typed: String, results: List<Pair<Int, Corrector.Result>>): Answer {
            val suggestions = merged(typed, results)
            class Fix(val at: Int, val result: Corrector.Result, val text: String, val score: Double)
            val fixes = results.mapNotNull { (i, r) ->
                val text = r.autoCorrection?.takeIf { fitsPage(parts[i], it, typed) } ?: return@mapNotNull null
                val shown = r.candidates().firstOrNull { isFix(r, it) } // none: a rule wrote it, and the list does not have it
                Fix(i, r, text, score(i, r, shown ?: Corrector.Suggestion(text, rules.missing, 0.0, Corrector.Kind.CORRECTION)))
            }
            // "manana" is "mañana" with the accents left out, however near "banana" is: such a word goes before all others,
            // and when its language only offers it, no other language's word goes in.
            val twins = results.filter { (_, r) -> r.suggestions.any { it.kind != Corrector.Kind.COMPLETION && onlyMarksDiffer(it.text, typed) } }.map { it.first }
            val best = (if (twins.isEmpty()) fixes else fixes.filter { onlyMarksDiffer(it.text, typed) || it.at in twins }).maxByOrNull { it.score }
                ?: return results[0].let { (i, r) -> Answer(r.copy(suggestions = suggestions, autoCorrection = null, kept = r.kept ?: Corrector.Kept.OFFERED, capitalized = false, nameCue = false), parts[i], r) }
            val rival = results.filter { it.first != best.at }.flatMap { (i, r) ->
                r.suggestions.filter { counts(r, it) && it.kind != Corrector.Kind.COMPLETION && !it.text.equals(best.text, ignoreCase = true) }.map { score(i, r, it) }
            }.maxOrNull()
            if (rival != null && !onlyMarksDiffer(best.text, typed) && best.score - rival < rules.margin) {
                return Answer(best.result.copy(suggestions = suggestions, autoCorrection = null, kept = Corrector.Kept.MARGIN, capitalized = false, nameCue = false), parts[best.at], best.result)
            }
            val listed = suggestions.any { it.text.equals(best.text, ignoreCase = true) }
            return Answer(best.result.copy(suggestions = suggestions, unlisted = if (listed) null else best.result.candidates().firstOrNull { it.text.equals(best.text, ignoreCase = true) }), parts[best.at], best.result)
        }
    }

    private fun kept(result: Corrector.Result, suggestions: List<Corrector.Suggestion>) = result.copy(
        suggestions = suggestions, autoCorrection = null, typedIsKnown = true, kept = Corrector.Kept.OTHER_LANGUAGE, capitalized = false, nameCue = false, unlisted = null,
    )

    private fun isOutside(lang: String?) = lang != null && parts.none { it.lang == lang }

    /** How common [word] is in each language; null when none has it. */
    private fun commonness(word: String): DoubleArray? {
        val plain = word.lowercase(Locale.ROOT)
        val found = parts.map { it.corrector.logProbOf(it.lower(word, plain)) }
        if (found.all { it == null }) return null
        return DoubleArray(parts.size) { maxOf(found[it] ?: rules.missing, rules.missing) }
    }

    /** The page can write [text]: its letters have a key, are a key's letter with an accent, or stand in [typed]. */
    private fun fitsPage(part: Part, text: String, typed: String): Boolean {
        if (!part.ownPage) return true
        return part.corrector.casing.lower(text).all { c -> !c.isLetter() || part.fits(c) || part.fits(base(c)) || typed.contains(c, ignoreCase = true) }
    }

    private companion object {
        fun base(c: Char): Char = if (c < '\u0080') c else Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0]

        fun plain(word: String) = word.lowercase(Locale.ROOT).map(::base)

        /** "manana" and "mañana". */
        fun onlyMarksDiffer(a: String, b: String) = a.length == b.length && !sameLetters(a, b) && plain(a) == plain(b)

        /** Puts the word a language puts in before its next best one. */
        const val AHEAD = 1e-6

        /** [s] is the word the language of [r] puts in. */
        fun isFix(r: Corrector.Result, s: Corrector.Suggestion) = s.text.equals(r.autoCorrection, ignoreCase = true)

        /** Not a short form offered beside the words ("thu." for "thu"): that has a place on the strip, second, and no score. */
        fun counts(r: Corrector.Result, s: Corrector.Suggestion) = !s.offeredOnly || isFix(r, s)

        fun sameLetters(a: String, b: String) = a.equals(b, ignoreCase = true)
    }
}
