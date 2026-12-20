package com.github.dm17ryk.smartaikeyboard.engine.nlm

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * Word-level predictions from a [NeuralModel] (#489, #495): the next word after the words of the
 * sentence so far, completions of a word being typed, and the probability of a word or of a whole
 * sentence for re-checking.
 *
 * Words are runs of pieces: a word starts with a "▁" piece and ends where the next piece starts
 * a new word or the sentence ends. A word's log-probability includes that end.
 *
 * Not thread-safe (it keeps the last context's state to reuse it): one predictor per worker.
 */
class NeuralPredictor(val model: NeuralModel, private val config: Config = Config()) {
    data class Config(
        /** Partial words kept per step of the search. */
        val beam: Int = 8,
        /** Most pieces in a predicted word. */
        val maxPieces: Int = 4,
        /** Most pieces of context fed to the model (the latest ones). */
        val contextPieces: Int = 40,
    )

    data class Prediction(val word: String, val logProb: Double)

    private val tokenizer = model.tokenizer

    /** The last context's pieces and their state, reused while the next context extends them. */
    private var lastIds = IntArray(0)
    private var lastCache: NeuralModel.Cache? = null
    private var lastHidden: FloatArray? = null

    /** Model steps run so far (each one piece through the model), for the latency counters. */
    var steps = 0L
        private set

    /** Pieces of the context [words] (normalized), after BOS, cut to the latest [Config.contextPieces]. */
    fun contextIds(words: List<String>): IntArray {
        val ids = tokenizer.encode(words.joinToString(" "))
        val all = IntArray(ids.size + 1)
        all[0] = PieceTokenizer.BOS
        ids.copyInto(all, 1)
        return if (all.size > config.contextPieces) all.copyOfRange(all.size - config.contextPieces, all.size) else all
    }

    private class Beam(val text: String, val score: Double, val cache: NeuralModel.Cache?, val logProbs: FloatArray)

    /**
     * The most likely next words after [context] (the sentence's words so far), best first; at most
     * [limit] of them, only those [accept] takes. With [personal], its probabilities are mixed in.
     */
    fun nextWords(
        context: List<String>,
        limit: Int,
        personal: PersonalCache? = null,
        accept: (String) -> Boolean = { true },
    ): List<Prediction> {
        val found = search(context, prefix = "")
        val pool = LinkedHashMap<String, Double>()
        for (p in found) pool[p.word] = p.logProb
        val previous = context.lastOrNull()
        val lambda = personal?.weight() ?: 0.0
        if (personal != null && lambda > 0) {
            for (w in personal.likelyAfter(previous, PERSONAL_CANDIDATES)) pool.putIfAbsent(w, UNSEEN_LOG_PROB)
        }
        return pool.entries
            .map { (w, lp) -> Prediction(w, if (lambda > 0) mix(lp, personal!!.probability(previous, w), lambda) else lp) }
            .filter { accept(it.word) }
            .sortedByDescending { it.logProb }
            .take(limit)
    }

    /**
     * Words starting with [prefix] (normalized, typed so far) after [context], best first, longer than
     * the prefix; at most [limit], only those [accept] takes.
     */
    fun completions(
        context: List<String>,
        prefix: String,
        limit: Int,
        personal: PersonalCache? = null,
        accept: (String) -> Boolean = { true },
    ): List<Prediction> {
        if (prefix.isEmpty()) return nextWords(context, limit, personal, accept)
        val previous = context.lastOrNull()
        val lambda = personal?.weight() ?: 0.0
        return search(context, prefix)
            .filter { it.word.length > prefix.length && accept(it.word) }
            .map { if (lambda > 0) Prediction(it.word, mix(it.logProb, personal!!.probability(previous, it.word), lambda)) else it }
            .sortedByDescending { it.logProb }
            .take(limit)
    }

    /** log P([word] and the end of it | [context]). */
    fun wordLogProb(context: List<String>, word: String): Double {
        val ids = tokenizer.encode(word)
        if (ids.isEmpty()) return UNSEEN_LOG_PROB
        val (cache, hidden) = prefixState(contextIds(context)) ?: return UNSEEN_LOG_PROB
        if (cache.length + ids.size > model.maxLen) return UNSEEN_LOG_PROB
        val own = model.follow(cache, ids.size)
        var lp = model.logProbs(hidden)
        var sum = 0.0
        for (id in ids) {
            sum += lp[id]
            lp = model.logProbs(model.step(own, id).also { steps++ })
        }
        return sum + endOfWord(lp)
    }

    /**
     * log P(all of [words] then the sentence's end | [left]): the evidence a whole sentence gives for
     * one of its words (#495), [left] the words before the ones scored.
     */
    fun continuationLogProb(left: List<String>, words: List<String>): Double {
        val ids = tokenizer.encode(words.joinToString(" "))
        val (cache, hidden) = prefixState(contextIds(left)) ?: return UNSEEN_LOG_PROB
        val room = model.maxLen - cache.length
        if (ids.size > room) return UNSEEN_LOG_PROB
        val own = model.follow(cache, ids.size)
        var lp = model.logProbs(hidden)
        var sum = 0.0
        for (id in ids) {
            sum += lp[id]
            lp = model.logProbs(model.step(own, id).also { steps++ })
        }
        return sum + lp[PieceTokenizer.EOS]
    }

    /** The beam search over pieces; words whose text is consistent with [prefix]. */
    private fun search(context: List<String>, prefix: String): List<Prediction> {
        val (cache, hidden) = prefixState(contextIds(context)) ?: return emptyList()
        val maxPieces = config.maxPieces + if (prefix.isEmpty()) 0 else EXTRA_PIECES_FOR_PREFIX
        val room = model.maxLen - cache.length
        val depth = minOf(maxPieces, room)
        var beams = listOf(Beam("", 0.0, null, model.logProbs(hidden)))
        val done = HashMap<String, Double>()
        for (step in 0..depth) {
            if (step > 0) {
                for (b in beams) {
                    if (b.text.length < prefix.length || b.text.isEmpty()) continue
                    val s = b.score + endOfWord(b.logProbs)
                    if (s > (done[b.text] ?: Double.NEGATIVE_INFINITY)) done[b.text] = s
                }
            }
            if (step == depth) break
            beams = expand(beams, cache, step, prefix)
            if (beams.isEmpty()) break
        }
        return done.entries.sortedByDescending { it.value }.map { Prediction(it.key, it.value) }
    }

    private class Option(val beam: Beam, val piece: Int, val text: String, val score: Double)

    private fun expand(beams: List<Beam>, prefixCache: NeuralModel.Cache, step: Int, prefix: String): List<Beam> {
        val options = ArrayList<Option>()
        for (b in beams) {
            val best = ArrayList<Option>(config.beam + 1)
            val lp = b.logProbs
            for (id in lp.indices) {
                val allowed = if (step == 0) id in startSet else tokenizer.continues[id]
                if (!allowed) continue
                val score = b.score + lp[id]
                if (best.size == config.beam && score <= best.last().score) continue
                val piece = tokenizer.pieces[id]
                val text = b.text + (if (step == 0) piece.substring(1) else piece)
                if (prefix.isNotEmpty() && !consistent(text, prefix)) continue
                insert(best, Option(b, id, text, score), config.beam)
            }
            options += best
        }
        options.sortByDescending { it.score }
        return options.take(config.beam).map { o ->
            val parent = o.beam.cache
            val own = parent?.copy(1) ?: model.follow(prefixCache, config.maxPieces + EXTRA_PIECES_FOR_PREFIX + 1)
            val h = model.step(own, o.piece).also { steps++ }
            Beam(o.text, o.score, own, model.logProbs(h))
        }
    }

    private val startSet: Set<Int> = tokenizer.wordStarts.filter { it != PieceTokenizer.EOS }.toHashSet()

    /** log of the probability that the word ends here: the next piece starts a word or ends the sentence. */
    private fun endOfWord(lp: FloatArray): Double {
        var max = Float.NEGATIVE_INFINITY
        for (id in tokenizer.wordStarts) if (lp[id] > max) max = lp[id]
        var sum = 0.0
        for (id in tokenizer.wordStarts) sum += exp((lp[id] - max).toDouble())
        return max + ln(sum)
    }

    /** The state after [ids], reusing the last context's when [ids] extends it. */
    private fun prefixState(ids: IntArray): Pair<NeuralModel.Cache, FloatArray>? {
        if (ids.isEmpty() || ids.size >= model.maxLen) return null
        val cache = lastCache
        val hidden = lastHidden
        if (cache != null && hidden != null && ids.contentEquals(lastIds)) return cache to hidden
        val extend = cache != null && ids.size > lastIds.size && ids.size <= cache.capacity &&
            ids.copyOfRange(0, lastIds.size).contentEquals(lastIds)
        val c = if (extend) cache!! else model.newCache(model.maxLen)
        var h: FloatArray? = if (extend) hidden else null
        for (i in c.size until ids.size) h = model.step(c, ids[i]).also { steps++ }
        lastIds = ids
        lastCache = c
        lastHidden = h
        return c to h!!
    }

    companion object {
        /** The model's log-probability of a word its search did not find (as the prototype). */
        const val UNSEEN_LOG_PROB = -50.0
        private const val PERSONAL_CANDIDATES = 10
        private const val EXTRA_PIECES_FOR_PREFIX = 2

        /** log(lambda P_personal + (1 - lambda) P_model). */
        fun mix(modelLogProb: Double, personal: Double, lambda: Double): Double {
            val p = lambda * personal + (1 - lambda) * exp(modelLogProb)
            return if (p > 0) ln(p) else modelLogProb + ln(max(1e-12, 1 - lambda))
        }

        /** Whether one of [text] and [prefix] starts the other. */
        internal fun consistent(text: String, prefix: String): Boolean =
            if (text.length <= prefix.length) prefix.startsWith(text) else text.startsWith(prefix)

        private fun insert(best: ArrayList<Option>, o: Option, size: Int) {
            var i = best.size
            while (i > 0 && best[i - 1].score < o.score) i--
            best.add(i, o)
            if (best.size > size) best.removeAt(best.size - 1)
        }
    }
}
