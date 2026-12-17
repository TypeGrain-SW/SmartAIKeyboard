package com.github.dm17ryk.smartaikeyboard.engine.nlm

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import java.util.Locale

/**
 * What the neural model adds to the suggestion strip (#489), from the text before the cursor:
 * - [nextWords]: the next word when no word is being typed;
 * - [rerank]: the corrector's alternatives for a typed word ordered by the model, and the model's
 *   own completions of it. What Space commits ([Corrector.Result.autoCorrection]) never changes:
 *   the corrector and its safety rules keep the final say;
 * - [recheck] (#495): at the end of a sentence, a word the rest of the sentence argues against.
 *
 * One instance per language, used from one worker thread at a time.
 */
class NeuralSuggestions(
    val predictor: NeuralPredictor,
    val personal: PersonalCache = PersonalCache(),
    private val config: Config = Config(),
) {
    data class Config(
        /** The corrector's weight of a letter edit ([Corrector.Config.alpha]). */
        val alpha: Double = Corrector.Config().alpha,
        /** The corrector's penalty of a completion ([Corrector.Config.completionPenalty]). */
        val completionPenalty: Double = Corrector.Config().completionPenalty,
        /** How many of the corrector's alternatives the model scores. */
        val rerankCount: Int = 6,
        /** How many completions of the model join them. */
        val completions: Int = 2,
        /** Re-check (#495): weight of the model's evidence over the corrector's own context score. */
        val recheckWeight: Double = 0.75,
        /**
         * Re-check: how far the model's evidence must lead before the strip offers the other word.
         * NeuralEvalTest's sweep on 1000 sentences a language with one typo each (useful / on a right
         * word per 1000 words), 3 -> 5: en 10.4/1.7 -> 7.6/0.6, ru 8.2/2.9 -> 5.4/1.4, he 40.9/7.4 -> 30.6/4.7.
         */
        val recheckMargin: Double = 5.0,
        /** Re-check: candidates per word. */
        val recheckCandidates: Int = 6,
        /** Re-check: an option scored this much below the committed word by the corrector is not tried. */
        val recheckMaxDeficit: Double = 12.0,
    )

    /** The words of the sentence the cursor is in, before it (normalized). */
    fun contextOf(textBefore: CharSequence): List<String> = NeuralText.words(NeuralText.currentSentence(textBefore))

    /**
     * Up to [limit] words likely to come next after [textBefore] (no word being typed), best first,
     * only those [accept] takes. With [remember] (learning is on), the words of the message so far
     * join the personal layer, in memory only; without it, the ones noted before are forgotten.
     */
    fun nextWords(textBefore: CharSequence, limit: Int, remember: Boolean, accept: (String) -> Boolean): List<String> {
        personal.noteMessage(if (remember) NeuralText.words(textBefore) else emptyList())
        return predictor.nextWords(contextOf(textBefore), limit, personal, accept).map { it.word }
    }

    /**
     * [result] for the word typed after [textBefore] with its alternatives in the model's order and
     * up to [Config.completions] of the model's completions of it ([accept]ed words only). Every key
     * is the model's log-probability less the corrector's cost of the edit, the corrector's own
     * context score taken out: the model replaces the word-pair model in the order of alternatives.
     */
    fun rerank(textBefore: CharSequence, result: Corrector.Result, accept: (String) -> Boolean): Corrector.Result {
        val typed = NeuralText.word(result.typed) ?: return result
        val context = contextOf(textBefore)
        val head = result.suggestions.take(config.rerankCount)
        val keyed = ArrayList<Pair<Corrector.Suggestion, Double>>(head.size + config.completions)
        for (s in head) {
            val w = NeuralText.word(s.text)
            val key = if (w == null) Double.NEGATIVE_INFINITY else predictor.wordLogProb(context, w) - penalty(s)
            keyed += s to key
        }
        val present = result.suggestions.mapTo(HashSet()) { it.text.lowercase(Locale.ROOT) }
        present += result.typed.lowercase(Locale.ROOT)
        for (p in predictor.completions(context, typed, config.completions, personal) { it !in present && accept(it) }) {
            val text = sameCase(result.typed, p.word)
            keyed += Corrector.Suggestion(text, p.logProb - config.completionPenalty, 0.0, Corrector.Kind.COMPLETION) to
                p.logProb - config.completionPenalty
        }
        // Stable: alternatives the model cannot read keep the corrector's order after the others.
        val ordered = keyed.sortedByDescending { it.second }.map { it.first }
        return result.copy(suggestions = ordered + result.suggestions.drop(config.rerankCount))
    }

    private fun penalty(s: Corrector.Suggestion): Double =
        config.alpha * s.cost + if (s.kind == Corrector.Kind.COMPLETION) config.completionPenalty else 0.0

    /**
     * One word of a finished sentence for [recheck]: what was committed and the corrector's other
     * readings of what was typed, as its [Corrector.Suggestion]s (score = its context score less the
     * edit's cost; the committed word as typed has cost 0).
     */
    data class Checked(val committed: Corrector.Suggestion, val options: List<Corrector.Suggestion>)

    /**
     * A word the re-check may offer to change: [index] in the sentence, from [from] to [to]; [lead]
     * and [evidence] (X) as [recheck] says.
     */
    data class Offer(val index: Int, val from: String, val to: String, val lead: Double, val evidence: Double = 0.0)

    /**
     * #495: the word of a finished sentence the rest of it argues against most, or null. For an
     * option a of word i, with c the committed word:
     *   r(x) = E(x) - lp(x),  E(x) = log P(x, the rest of the sentence, its end | the words before),
     *   lp(x) = the corrector's own context score of x (score + edit cost),
     *   X = w (r(a) - r(c)),  lead = s(a) - s(c) + X  (s: the corrector's scores).
     * Offered when lead > 0 and X >= [Config.recheckMargin]: the model replaces the corrector's
     * word-pair evidence with the whole sentence's. Only offered on the strip, never applied.
     */
    fun recheck(words: List<Checked>): Offer? = recheck(recheckOptions(words), config.recheckMargin)

    /**
     * Every option [recheck] weighs for [words], with its lead and evidence, whatever the margin: an
     * evaluation sets the margin from them.
     */
    fun recheckOptions(words: List<Checked>): List<Offer> {
        // A word may read as several to the model ("don't" -> "don", "t"): only one-word ones change.
        val parts = words.map { NeuralText.words(it.committed.text) }
        val plain = parts.flatten()
        if (plain.size < 2) return emptyList()
        val all = ArrayList<Offer>()
        var at = 0
        for (i in words.indices) {
            val start = at
            at += parts[i].size
            if (parts[i].size != 1) continue
            val c = words[i].committed
            val options = words[i].options
                .filter { it.text.lowercase(Locale.ROOT) != plain[start] && it.score - c.score > -config.recheckMaxDeficit }
                .take(config.recheckCandidates)
            if (options.isEmpty()) continue
            val left = plain.subList(0, start)
            val right = plain.subList(start + 1, plain.size)
            val committed = predictor.continuationLogProb(left, listOf(plain[start]) + right) - (c.score + penalty(c))
            for (o in options) {
                val a = NeuralText.word(o.text) ?: continue
                val residual = predictor.continuationLogProb(left, listOf(a) + right) - (o.score + penalty(o))
                val x = config.recheckWeight * (residual - committed)
                all += Offer(i, c.text, sameCase(c.text, o.text), o.score - c.score + x, x)
            }
        }
        return all
    }

    companion object {
        /** The offer of [options] with the best lead, of those with a lead over 0 and evidence of at least [margin]. */
        fun recheck(options: List<Offer>, margin: Double): Offer? =
            options.filter { it.lead > 0 && it.evidence >= margin }.maxByOrNull { it.lead }

        /**
         * [typed]'s word for [recheck], from the corrector's [result] for it after [previous]: the word
         * in the text, [committed] (by default what Space commits), with its score, and the other
         * readings. A word that is none of the corrector's readings (the user picked or edited it)
         * keeps its place but gets no options: the re-check never argues with a choice the user made.
         */
        fun checked(
            corrector: Corrector,
            typed: String,
            previous: String?,
            result: Corrector.Result,
            committed: String = result.autoCorrection ?: typed,
        ): Checked {
            val own = result.suggestions.firstOrNull { it.text == committed }
            if (own != null) return Checked(own, result.suggestions.filter { it.text != committed })
            val asTyped = committed == typed
            val score = corrector.contextScore(committed, previous) ?: result.typedScore
            val options = if (asTyped) result.suggestions else emptyList()
            return Checked(Corrector.Suggestion(committed, score, 0.0, Corrector.Kind.TYPED), options)
        }
        /** [word] written in the case of [like]: capitalized or all capitals as it is. */
        fun sameCase(like: String, word: String): String = when {
            like.length > 1 && like.all { !it.isLetter() || it.isUpperCase() } -> word.uppercase(Locale.ROOT)
            like.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar { it.titlecase(Locale.ROOT) }
            else -> word
        }
    }
}
