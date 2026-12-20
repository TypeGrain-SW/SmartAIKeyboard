package com.github.dm17ryk.smartaikeyboard.engine.nlm

import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import java.util.Locale

/**
 * The personal layer of the neural predictions (#489): how likely a word is after the previous one
 * in the user's own text, mixed into the model's probability.
 *
 * Counts come from [PersonalModel] (the words and pairs the keyboard already learns from the
 * user's finished text, only while learning is on) plus the words of the message being typed
 * ([noteMessage], memory only). Nothing new is stored. Witten-Bell bigram over a unigram:
 *   P(w | v) = (c(v, w) + T(v) P(w)) / (c(v) + T(v)),  P(w) = c(w) / N,
 * T(v) = how many different words followed v. The mix weight grows with the amount of text:
 *   lambda = [maxWeight] * N / (N + [halfWeightWords]).
 */
class PersonalCache(
    private val maxWeight: Double = MAX_WEIGHT,
    private val halfWeightWords: Double = HALF_WEIGHT_WORDS,
) {
    private var unigram = HashMap<String, Double>()
    private var followers = HashMap<String, HashMap<String, Double>>()
    private var total = 0.0
    private var builtFrom: PersonalModel? = null
    private var builtVersion = -1L
    private var builtAt = 0L
    private val message = ArrayList<String>()

    /** Re-reads [model] when it changed and the last read is older than [minAgeMillis]. */
    @Synchronized
    fun update(model: PersonalModel?, now: Long = System.currentTimeMillis(), minAgeMillis: Long = REBUILD_MILLIS) {
        if (model === builtFrom && (model == null || model.version == builtVersion || now - builtAt < minAgeMillis)) return
        val uni = HashMap<String, Double>()
        val pairs = HashMap<String, HashMap<String, Double>>()
        model?.forEachWord { w, c -> uni.merge(w.lowercase(Locale.ROOT), c, Double::plus) }
        model?.forEachPair { a, b, c ->
            pairs.getOrPut(a.lowercase(Locale.ROOT)) { HashMap() }.merge(b.lowercase(Locale.ROOT), c, Double::plus)
        }
        unigram = uni
        followers = pairs
        total = uni.values.sum()
        builtFrom = model
        builtVersion = model?.version ?: -1L
        builtAt = now
        for (i in message.indices) add(if (i == 0) null else message[i - 1], message[i])
    }

    /** The words of the message typed so far (normalized), replacing the last ones noted. */
    @Synchronized
    fun noteMessage(words: List<String>) {
        if (words == message) return
        val keep = message.size <= words.size && words.subList(0, message.size) == message
        if (!keep) {
            for (i in message.indices) remove(if (i == 0) null else message[i - 1], message[i])
            message.clear()
        }
        for (i in message.size until words.size) {
            add(if (i == 0) null else words[i - 1], words[i])
            message += words[i]
        }
    }

    private fun add(previous: String?, word: String) = change(previous, word, 1.0)

    private fun remove(previous: String?, word: String) = change(previous, word, -1.0)

    private fun change(previous: String?, word: String, by: Double) {
        unigram.merge(word, by, Double::plus)?.let { if (it <= EPSILON) unigram.remove(word) }
        total += by
        if (previous != null) {
            val f = followers.getOrPut(previous) { HashMap() }
            f.merge(word, by, Double::plus)?.let { if (it <= EPSILON) f.remove(word) }
            if (f.isEmpty()) followers.remove(previous)
        }
    }

    /** The weight of this layer in the mix: 0 without personal text. */
    @Synchronized
    fun weight(): Double = if (total <= 0) 0.0 else maxWeight * total / (total + halfWeightWords)

    /** P([word] | [previous]) in the user's text; 0 for a word they never typed. */
    @Synchronized
    fun probability(previous: String?, word: String): Double {
        if (total <= 0) return 0.0
        val pu = (unigram[word] ?: 0.0) / total
        val f = previous?.let { followers[it] } ?: return pu
        var count = 0.0
        for (c in f.values) count += c
        val types = f.size.toDouble()
        return ((f[word] ?: 0.0) + types * pu) / (count + types)
    }

    /** The words that most often followed [previous] in the user's text, best first. */
    @Synchronized
    fun likelyAfter(previous: String?, limit: Int): List<String> {
        val f = previous?.let { followers[it] } ?: return emptyList()
        return f.entries.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    companion object {
        /** Prototype fit on Tatoeba users: about 0.05-0.1 at 1k words, 0.2-0.3 at 50k. */
        const val MAX_WEIGHT = 0.3
        const val HALF_WEIGHT_WORDS = 10_000.0
        private const val REBUILD_MILLIS = 30_000L
        private const val EPSILON = 1e-9
    }
}
