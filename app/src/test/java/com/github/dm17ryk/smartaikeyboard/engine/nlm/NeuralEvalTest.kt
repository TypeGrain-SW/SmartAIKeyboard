package com.github.dm17ryk.smartaikeyboard.engine.nlm

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Typos
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * The neural predictions measured on the app's held-out eval sentences (#489, #495), with the code
 * the phone runs. Slow (an hour for 1000): runs only with `-PnlmEval=<positions per language>`, e.g.
 * `gradlew :app:testDebugUnitTest --tests "*NeuralEvalTest*" -PnlmEval=1000`, or one part of it with
 * `-PnlmEval=1000:recheck` (parts: next, strip, recheck, personal); the report is printed
 * and written to app/build/nlm-eval.txt. Simulated users (public Tatoeba contributors' sentences,
 * <name>_<lang>_adapt.txt / _test.txt) are read from app/build/nlm-users when that folder exists.
 */
class NeuralEvalTest {
    private val setting = System.getProperty("nlmEval").orEmpty().split(':')
    private val positions = setting[0].toIntOrNull() ?: 0
    private val parts = setting.drop(1).toSet().ifEmpty { setOf("next", "strip", "recheck", "personal") }
    private val report = StringBuilder()

    private fun line(s: String) {
        println(s)
        report.append(s).append('\n')
    }

    @Test
    fun evaluate() {
        assumeTrue("run with -PnlmEval=<positions>", positions > 0)
        for (lang in listOf("en", "ru", "he")) {
            if ("next" in parts) nextWords(lang)
            if ("strip" in parts) strip(lang)
            if ("recheck" in parts) recheck(lang)
            if ("personal" in parts) personal(lang)
        }
        File(TestData.moduleDir, "build/nlm-eval.txt").writeText(report.toString(), Charsets.UTF_8)
    }

    /** A word of an eval sentence: the text before it, its normalized form, the word before it. */
    private class Position(val before: String, val gold: String, val previous: String)

    private fun sentences(lang: String) = File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8).filter { it.isNotBlank() }

    private fun positions(lang: String): List<Position> {
        val lexicon = TestData.lexicon(lang)
        val all = ArrayList<Position>()
        for (s in sentences(lang)) {
            val tokens = s.split(' ').filter { it.isNotEmpty() }
            for (k in tokens.indices) {
                val gold = NeuralText.word(tokens[k]) ?: continue
                if (!lexicon.contains(gold)) continue
                val before = tokens.subList(0, k).joinToString(" ").let { if (it.isEmpty()) it else "$it " }
                val ctx = NeuralText.words(NeuralText.currentSentence(before))
                all += Position(before, gold, ctx.lastOrNull() ?: BigramModel.START)
            }
        }
        return all.shuffled(Random(SEED)).take(positions)
    }

    private fun predictor(lang: String) = NeuralPredictor(TestData.neuralModel(lang))

    private fun nextWords(lang: String) {
        val lexicon = TestData.lexicon(lang)
        val bigram = Bigram(lang)
        val nlm = NeuralSuggestions(predictor(lang))
        var b1 = 0; var b3 = 0; var n1 = 0; var n3 = 0
        val times = ArrayList<Long>()
        val pos = positions(lang)
        for (p in pos) {
            val top = bigram.top3(p.previous)
            if (top.firstOrNull() == p.gold) b1++
            if (p.gold in top) b3++
            val t0 = System.nanoTime()
            val words = nlm.predictor.nextWords(nlm.contextOf(p.before), 3) { lexicon.contains(it) }.map { it.word }
            times += System.nanoTime() - t0
            if (words.firstOrNull() == p.gold) n1++
            if (p.gold in words) n3++
        }
        fun pct(k: Int) = 100.0 * k / pos.size
        line("== $lang next word (n=${pos.size}): bigram top1 %.1f top3 %.1f | neural top1 %.1f top3 %.1f | %s".format(
            pct(b1), pct(b3), pct(n1), pct(n3), latency(times)))
    }

    private fun latency(ns: List<Long>): String {
        val ms = ns.map { it / 1e6 }.sorted()
        return "ms mean %.1f p50 %.1f p95 %.1f".format(ms.average(), ms[ms.size / 2], ms[(ms.size * 95) / 100])
    }

    /** The three slots the strip shows for [result], as LlmKeyboardService.renderSuggestions lays them out. */
    private fun slots(typed: String, result: Corrector.Result): List<String> {
        val onSpace = result.autoCorrection ?: result.typed
        val others = result.suggestions.map { it.text }.filter { it != onSpace && it != typed }
        return (listOf(onSpace) + (if (result.autoCorrection != null) listOf(typed) else emptyList()) + others).take(3)
    }

    /** One typo per sentence (as ContextEvalTest), and words typed half way: what the strip shows. */
    private fun strip(lang: String) {
        val corrector = TestData.corrector(lang)
        val geometry = TestData.geometry(lang)
        val lexicon = TestData.lexicon(lang)
        val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val nlm = NeuralSuggestions(predictor(lang))
        val accept = { w: String -> corrector.isKnown(w) }
        val rnd = Random(SEED)
        var n = 0; var engine = 0; var neural = 0; var middleChanged = 0
        val times = ArrayList<Long>()
        for (s in sentences(lang).take(positions)) {
            val tokens = s.split(' ').filter { it.isNotEmpty() }
            val idx = tokens.indices.filter { k -> NeuralText.word(tokens[k])?.let { it.length >= 3 && lexicon.contains(it) && it.all { c -> c in letters } } == true }
            if (idx.isEmpty()) continue
            val k = idx[rnd.nextInt(idx.size)]
            val gold = NeuralText.word(tokens[k])!!
            val typed = Typos.typo(gold, Typos.pickOp(rnd, Typos.IN_WORD_WEIGHTS), geometry, letters, rnd) ?: continue
            val before = tokens.subList(0, k).joinToString(" ").let { if (it.isEmpty()) it else "$it " }
            val previous = NeuralText.words(NeuralText.currentSentence(before)).lastOrNull() ?: BigramModel.START
            val result = corrector.correct(typed, previous)
            val t0 = System.nanoTime()
            val ranked = nlm.rerank(before, result, accept)
            times += System.nanoTime() - t0
            n++
            if (gold in slots(typed, result)) engine++
            if (gold in slots(typed, ranked)) neural++
            if (ranked.autoCorrection != result.autoCorrection) middleChanged++
        }
        line("== $lang typo strip (n=$n): gold in the 3 slots engine %.1f -> with model %.1f; middle changed %d | %s".format(
            100.0 * engine / n, 100.0 * neural / n, middleChanged, latency(times)))
        // Words typed half way (2 letters): completions.
        var m = 0; var e2 = 0; var n2 = 0
        for (p in positions(lang)) {
            if (p.gold.length < 4) continue
            val typed = p.gold.substring(0, 2)
            val result = corrector.correct(typed, p.previous)
            val ranked = nlm.rerank(p.before, result, accept)
            m++
            if (p.gold in slots(typed, result)) e2++
            if (p.gold in slots(typed, ranked)) n2++
        }
        line("== $lang 2 letters typed (n=$m): gold in the 3 slots engine %.1f -> with model %.1f".format(100.0 * e2 / m, 100.0 * n2 / m))
    }

    /** #495: one typo per sentence, every word judged by the corrector, then the whole sentence re-checked. */
    private fun recheck(lang: String) {
        val corrector = TestData.corrector(lang)
        val geometry = TestData.geometry(lang)
        val lexicon = TestData.lexicon(lang)
        val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val nlm = NeuralSuggestions(predictor(lang))
        val rnd = Random(SEED + 1)
        var words = 0; var wrongBefore = 0
        // Per margin: offers that fix a wrong word, that change a right one, that change a wrong one to another.
        val useful = IntArray(MARGINS.size); val harmful = IntArray(MARGINS.size); val neither = IntArray(MARGINS.size)
        val times = ArrayList<Long>()
        for (s in sentences(lang).take(maxOf(100, positions))) {
            val gold = NeuralText.words(s)
            if (gold.size < 3 || gold.any { !it.all { c -> c in letters } }) continue
            val idx = gold.indices.filter { gold[it].length >= 3 && lexicon.contains(gold[it]) }
            if (idx.isEmpty()) continue
            val k = idx[rnd.nextInt(idx.size)]
            val typed = gold.toMutableList()
            typed[k] = Typos.typo(gold[k], Typos.pickOp(rnd, Typos.IN_WORD_WEIGHTS), geometry, letters, rnd) ?: continue
            val committed = ArrayList<String>()
            val checked = typed.mapIndexed { i, t ->
                val r = corrector.correct(t, if (i == 0) BigramModel.START else committed[i - 1])
                val ch = NeuralSuggestions.checked(corrector, t, if (i == 0) BigramModel.START else committed[i - 1], r)
                committed += ch.committed.text
                ch
            }
            words += gold.size
            wrongBefore += gold.indices.count { committed[it] != gold[it] }
            val t0 = System.nanoTime()
            val options = nlm.recheckOptions(checked)
            times += System.nanoTime() - t0
            for ((m, margin) in MARGINS.withIndex()) {
                val offer = NeuralSuggestions.recheck(options, margin) ?: continue
                val i = offer.index
                when {
                    committed[i] != gold[i] && offer.to == gold[i] -> useful[m]++
                    committed[i] == gold[i] -> harmful[m]++
                    else -> neither[m]++
                }
            }
        }
        fun per1000(k: Int) = 1000.0 * k / words
        line("== $lang re-check (%d words, %.1f wrong per 1000 before) | per sentence %s".format(words, per1000(wrongBefore), latency(times)))
        for ((m, margin) in MARGINS.withIndex()) {
            line("   margin %.1f: offers per 1000 words useful %.2f, on a right word %.2f, neither %.2f (counts %d/%d/%d)".format(
                margin, per1000(useful[m]), per1000(harmful[m]), per1000(neither[m]), useful[m], harmful[m], neither[m]))
        }
    }

    /** Simulated users: next word with the personal layer learned from their earlier sentences. */
    private fun personal(lang: String) {
        val dir = File(TestData.moduleDir, "build/nlm-users")
        val users = dir.listFiles { f -> f.name.endsWith("_${lang}_adapt.txt") }?.sortedBy { it.name }.orEmpty()
        val lexicon = TestData.lexicon(lang)
        for (adapt in users) {
            val name = adapt.name.removeSuffix("_${lang}_adapt.txt")
            val model = PersonalModel(lang)
            for (s in adapt.readLines(Charsets.UTF_8)) {
                var prev: String? = null
                for (w in s.split(' ').filter { it.isNotEmpty() }) {
                    model.learnWord(prev, w)
                    prev = w
                }
            }
            val cache = PersonalCache().also { it.update(model) }
            val predictor = predictor(lang)
            val test = File(dir, "${name}_${lang}_test.txt").readLines(Charsets.UTF_8).filter { it.isNotBlank() }
            val pos = test.flatMap { s ->
                val w = s.split(' ').filter { it.isNotEmpty() }
                w.indices.filter { lexicon.contains(w[it]) }.map { w.subList(0, it) to w[it] }
            }.shuffled(Random(SEED)).take(positions)
            var base = 0; var mine = 0
            for ((ctx, gold) in pos) {
                if (gold in predictor.nextWords(ctx, 3) { lexicon.contains(it) }.map { it.word }) base++
                if (gold in predictor.nextWords(ctx, 3, cache) { lexicon.contains(it) || cache.probability(null, it) > 0 }.map { it.word }) mine++
            }
            line("== $lang user $name (%d adapt words, weight %.3f, n=%d): next word top3 %.1f -> personal %.1f".format(
                model.let { var c = 0.0; it.forEachWord { _, n -> c += n }; c.toInt() }, cache.weight(), pos.size,
                100.0 * base / pos.size, 100.0 * mine / pos.size))
        }
    }

    /** The app's word pairs as the prototype's baseline used them: Witten-Bell over the dictionary's counts. */
    private class Bigram(lang: String) {
        private val uni = HashMap<String, Double>()
        private val pairs = HashMap<String, HashMap<String, Int>>()
        private val totals = HashMap<String, Double>()
        private val topUni: List<String>

        init {
            var total = 0.0
            File(TestData.assetsDir, "dict/$lang.txt").forEachLine(Charsets.UTF_8) { l ->
                val t = l.indexOf('\t')
                val c = if (t > 0) l.substring(t + 1).trim().toIntOrNull() else null
                if (c != null) { uni[l.substring(0, t)] = c.toDouble(); total += c }
            }
            for (k in uni.keys) uni[k] = uni.getValue(k) / total
            topUni = uni.entries.sortedByDescending { it.value }.take(50).map { it.key }
            File(TestData.assetsDir, "dict/$lang.bigrams.txt").forEachLine(Charsets.UTF_8) { l ->
                val sp = l.indexOf(' ')
                val t = l.indexOf('\t')
                if (sp <= 0 || t <= sp) return@forEachLine
                val a = l.substring(0, sp)
                val b = l.substring(sp + 1, t)
                val c = l.substring(t + 1).trim().toIntOrNull() ?: return@forEachLine
                if (b in uni && (a == BigramModel.START || a in uni)) pairs.getOrPut(a) { HashMap() }[b] = c
            }
            for ((a, f) in pairs) totals[a] = f.values.sum().toDouble()
        }

        private fun prob(prev: String, w: String): Double {
            val f = pairs[prev] ?: return uni[w] ?: 0.0
            val tot = totals.getValue(prev)
            val types = f.size.toDouble()
            return ((f[w] ?: 0) + types * (uni[w] ?: 0.0)) / (tot + types)
        }

        fun top3(prev: String): List<String> {
            val pool = (pairs[prev]?.keys.orEmpty() + topUni).toSet()
            return pool.sortedByDescending { prob(prev, it) }.take(3)
        }
    }

    private companion object {
        const val SEED = 489
        /** The re-check margins compared ([NeuralSuggestions.Config.recheckMargin]). */
        val MARGINS = doubleArrayOf(2.0, 3.0, 4.0, 5.0, 6.0, 8.0)
    }

    @Test
    fun `the eval's strip slots are the service's`() {
        val r = Corrector.Result("teh", listOf(Corrector.Suggestion("the", 0.0, 1.0, Corrector.Kind.CORRECTION), Corrector.Suggestion("ten", -1.0, 1.0, Corrector.Kind.CORRECTION)), "the", false, -9.0)
        assertEquals(listOf("the", "teh", "ten"), slots("teh", r))
    }
}
