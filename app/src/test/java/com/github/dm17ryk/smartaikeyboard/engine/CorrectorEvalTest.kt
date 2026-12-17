package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.dm17ryk.smartaikeyboard.engine.Typos.Op
import com.github.dm17ryk.smartaikeyboard.engine.Typos.pickOp
import com.github.dm17ryk.smartaikeyboard.engine.Typos.typo

/**
 * Offline quality evaluation of the corrector.
 *
 * Benefit: frequent words are typed with one synthetic, geometry-based error and we check what
 * the space key would commit. Harm: rare but valid words that are not in the dictionary
 * (src/test/resources/eval/heldout_*.txt) must not be changed.
 *
 * The report is printed to stdout (see the test report); the asserts only guard against regressions.
 */
class CorrectorEvalTest {

    private class Tally {
        var fixed = 0; var wrong = 0; var missed = 0; var top3 = 0; var realWord = 0
        val total get() = fixed + wrong + missed
        fun pct(n: Int) = if (total == 0) "  -  " else "%5.1f".format(100.0 * n / total)
    }

    data class LangReport(val lang: String, val fixedPct: Double, val wrongPct: Double, val harmPct: Double)

    @Test
    fun evaluate() {
        val reports = listOf("en", "ru", "he").map { evaluate(it, Corrector.Config(), verbose = true) }
        for (r in reports) {
            assertTrue("${r.lang}: fixed ${r.fixedPct}", r.fixedPct >= MIN_FIXED_PCT)
            assertTrue("${r.lang}: harm ${r.harmPct}", r.harmPct <= MAX_HARM_PCT)
        }
    }

    /**
     * The Russian typos and rare words with the personal model of a tester (#475) as it loads: learned
     * while word swaps, completions and letters typed through the cursor counted as missed typos, so its
     * boldness is at the cap, one-letter words are "fixed" into other ones, and letters far apart on the
     * keyboard are learned as confusions. Printed next to the run with no personal model, with what the
     * corrector makes of the words that model learned to replace.
     */
    @Test
    fun `a polluted personal model (#475)`() {
        val plain = evaluate("ru", Corrector.Config(), verbose = false)
        val polluted = evaluate("ru", Corrector.Config(), verbose = false, personal = ::pollutedModel)
        println("POLLUTED ru: fixed %.1f wrong %.1f harm %.1f; without a personal model: fixed %.1f wrong %.1f harm %.1f".format(
            polluted.fixedPct, polluted.wrongPct, polluted.harmPct, plain.fixedPct, plain.wrongPct, plain.harmPct))
        val ru = TestData.corrector("ru").also { it.personal = pollutedModel() }
        val probes = listOf("т", "в", "о", "п", "ю", "е", "но", "ну", "на", "мен", "толь", "ьоль").map { typed ->
            "$typed -> " + listOf(BigramModel.START, "и", null).joinToString("/") { ru.correct(typed, it).autoCorrection ?: "=" }
        }
        println("POLLUTED ru probes (after a sentence end / after \"и\" / unknown context): $probes")
    }

    /** The tester's model of #475 in the saved form, as it loads. */
    private fun pollutedModel(): PersonalModel = PersonalModel.load("ru", POLLUTED.reader().buffered())

    /**
     * Parameter sweep, run only when app/build/sweep.txt exists. Each line: `oovLogPrior alpha missCost [splitCost]`.
     * Prints one fixed/wrong/harm row per language and setting.
     */
    @Test
    fun sweep() {
        val file = listOf(File("build/sweep.txt"), File("app/build/sweep.txt")).firstOrNull { it.isFile }
        org.junit.Assume.assumeTrue(file != null)
        val settings = file!!.readLines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
            val v = line.split(' ').map(String::toDouble)
            val base = Corrector.Config(oovLogPrior = v[0], alpha = v[1], missCost = v[2])
            if (v.size > 3) base.copy(splitCost = v[3]) else base
        }
        for (lang in listOf("en", "ru", "he")) for (cfg in settings) {
            val r = evaluate(lang, cfg, verbose = false, samples = SWEEP_SAMPLES)
            println("SWEEP %s oov=%5.1f alpha=%.1f miss=%.1f split=%.1f  fixed=%5.1f wrong=%5.1f harm=%5.1f".format(
                lang, cfg.oovLogPrior, cfg.alpha, cfg.missCost, cfg.splitCost, r.fixedPct, r.wrongPct, r.harmPct))
        }
    }

    /**
     * The same typos and rare words, each typed right after a word in another script (#195): an
     * English word after a Russian one, a Russian or Hebrew word after an English one. An English
     * correction there needs [Corrector.Config.otherScriptLead], so fewer typos are fixed and fewer
     * rare words changed; the report shows both. A Russian or Hebrew word after an English term is
     * an ordinary word of the text: its results must equal those with no word before.
     */
    @Test
    fun `after a word in another script`() {
        for ((lang, previous) in OTHER_SCRIPT_BEFORE) {
            val r = evaluate(lang, Corrector.Config(), verbose = true, previous = previous)
            if (lang == "en") {
                assertTrue("${r.lang}: fixed ${r.fixedPct}", r.fixedPct >= MIN_FIXED_OTHER_SCRIPT_PCT)
                assertTrue("${r.lang}: harm ${r.harmPct}", r.harmPct <= MAX_HARM_OTHER_SCRIPT_PCT)
            } else {
                assertEquals(evaluate(lang, Corrector.Config(), verbose = false), r)
            }
        }
    }

    /**
     * Word pairs of the held-out sentences typed with the space between them missed (#293), in
     * their context (the word before them): once with both words right, once with one in-word slip
     * in one of them. Counts the pairs put back (fixed), the ones turned into something else
     * (wrong) and the ones left as typed (kept).
     */
    @Test
    fun `glued word pairs`() {
        val word = Regex("\\p{L}+")
        for (lang in listOf("en", "ru", "he")) {
            val corrector = TestData.corrector(lang)
            val geometry = TestData.geometry(lang)
            val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
            val rnd = Random(SEED)
            val exact = Tally()
            val slipped = Tally()
            // The pairs with a word of two letters, counted again on their own (#384); the loop below
            // skips one-letter words, which [oneLetterPairs] counts.
            val shortExact = Tally()
            val shortSlipped = Tally()
            fun count(tally: Tally, typed: String, expected: String, previous: String) {
                when (corrector.correct(typed, previous).autoCorrection) {
                    expected -> tally.fixed++
                    null -> tally.missed++
                    else -> tally.wrong++
                }
            }
            for (line in File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8)) {
                val words = word.findAll(line.lowercase()).map { it.value }.toList()
                for (i in 0 until words.lastIndex) {
                    val (left, right) = words[i] to words[i + 1]
                    if (minOf(left.length, right.length) < 2 || corrector.isKnown(left + right)) continue
                    val editLeft = rnd.nextBoolean()
                    val slip = typo(if (editLeft) left else right, pickOp(rnd, Typos.IN_WORD_WEIGHTS), geometry, letters, rnd)
                        ?: continue
                    val typed = if (editLeft) slip + right else left + slip
                    if (corrector.isKnown(typed)) continue
                    val previous = words.getOrNull(i - 1) ?: BigramModel.START
                    count(exact, left + right, "$left $right", previous)
                    count(slipped, typed, "$left $right", previous)
                    if (minOf(Corrector.letterCount(left), Corrector.letterCount(right)) <= Corrector.MAX_SHORT_HALF) {
                        count(shortExact, left + right, "$left $right", previous)
                        count(shortSlipped, typed, "$left $right", previous)
                    }
                    if (exact.total == GLUED_PAIRS) break
                }
                if (exact.total == GLUED_PAIRS) break
            }
            println("GLUED %s %d pairs: exact fixed %s wrong %s kept %s; one slip fixed %s wrong %s kept %s".format(
                lang, exact.total, exact.pct(exact.fixed), exact.pct(exact.wrong), exact.pct(exact.missed),
                slipped.pct(slipped.fixed), slipped.pct(slipped.wrong), slipped.pct(slipped.missed)))
            println("GLUED %s %d with a word of two letters: exact fixed %d wrong %d; one slip fixed %d wrong %d".format(
                lang, shortExact.total, shortExact.fixed, shortExact.wrong, shortSlipped.fixed, shortSlipped.wrong))
            val slipFixedPct = 100.0 * slipped.fixed / slipped.total
            assertTrue("$lang: glued pairs with a slip fixed $slipFixedPct%", slipFixedPct >= MIN_GLUED_SLIP_FIXED_PCT)
            oneLetterPairs(lang, corrector, ::count)
        }
    }

    /**
     * Word pairs of the held-out sentences with a word of one letter ("в доме", "a cat"), which
     * [`glued word pairs`] leaves out, typed with the space missed (#384): once both words right,
     * once with one in-word slip in the longer word. Its own random numbers leave the other
     * figures as they were.
     */
    private fun oneLetterPairs(lang: String, corrector: Corrector, count: (Tally, String, String, String) -> Unit) {
        val word = Regex("\\p{L}+")
        val geometry = TestData.geometry(lang)
        val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val rnd = Random(SEED + 1)
        val exact = Tally()
        val slipped = Tally()
        for (line in File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8)) {
            val words = word.findAll(line.lowercase()).map { it.value }.toList()
            for (i in 0 until words.lastIndex) {
                val (left, right) = words[i] to words[i + 1]
                val (leftLetters, rightLetters) = Corrector.letterCount(left) to Corrector.letterCount(right)
                if (minOf(leftLetters, rightLetters) != 1 || maxOf(leftLetters, rightLetters) < 2) continue
                if (corrector.isKnown(left + right)) continue
                val editLeft = leftLetters > rightLetters
                val slip = typo(if (editLeft) left else right, pickOp(rnd, Typos.IN_WORD_WEIGHTS), geometry, letters, rnd)
                    ?: continue
                val typed = if (editLeft) slip + right else left + slip
                if (corrector.isKnown(typed)) continue
                val previous = words.getOrNull(i - 1) ?: BigramModel.START
                count(exact, left + right, "$left $right", previous)
                count(slipped, typed, "$left $right", previous)
                if (exact.total == ONE_LETTER_PAIRS) break
            }
            if (exact.total == ONE_LETTER_PAIRS) break
        }
        println("GLUED %s %d with a word of one letter: exact fixed %d wrong %d kept %d; one slip fixed %d wrong %d kept %d".format(
            lang, exact.total, exact.fixed, exact.wrong, exact.missed, slipped.fixed, slipped.wrong, slipped.missed))
    }

    /** [previous]: the word typed before each typo and rare word; null for none. [personal]: makes the personal model to use. */
    private fun evaluate(
        lang: String,
        config: Corrector.Config,
        verbose: Boolean,
        samples: Int = SAMPLES,
        previous: String? = null,
        personal: (() -> PersonalModel)? = null,
    ): LangReport {
        val lexicon = TestData.lexicon(lang)
        val geometry = TestData.geometry(lang)
        val corrector = TestData.corrector(lang, config, withContext = false).also { c -> personal?.let { c.personal = it() } }
        val rnd = Random(SEED)
        val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val pool = (0 until minOf(POOL_SIZE, lexicon.size)).map(lexicon::word)
            .filter { w -> w.length >= 3 && w.all { it in letters } }
        val common = pool.take(2000)

        val byOp = Op.entries.associateWith { Tally() }
        val wrongExamples = ArrayList<String>()
        val timesUs = ArrayList<Long>()
        repeat(samples) {
            val intended = pool[rnd.nextInt(pool.size)]
            val op = pickOp(rnd)
            val tally = byOp.getValue(op)
            when (op) {
                Op.EXTRA_SPACE -> {
                    val cut = 1 + rnd.nextInt(intended.length - 1)
                    val merged = corrector.tryMerge(intended.substring(0, cut), intended.substring(cut))
                    when (merged) {
                        intended -> tally.fixed++
                        null -> tally.missed++
                        else -> { tally.wrong++; wrongExamples += "${intended.substring(0, cut)}|${intended.substring(cut)} -> $merged ($intended)" }
                    }
                }
                else -> {
                    val second = common[rnd.nextInt(common.size)]
                    val expected = if (op == Op.MISSING_SPACE) "$intended $second" else intended
                    val typed = if (op == Op.MISSING_SPACE) intended + second else typo(intended, op, geometry, letters, rnd)
                    if (typed == null || corrector.isKnown(typed)) { tally.realWord++; return@repeat }
                    val t0 = System.nanoTime()
                    val result = corrector.correct(typed, previous)
                    timesUs += (System.nanoTime() - t0) / 1000
                    if (result.suggestions.take(3).any { it.text == expected } || result.autoCorrection == expected) tally.top3++
                    when (result.autoCorrection) {
                        expected -> tally.fixed++
                        null -> tally.missed++
                        else -> { tally.wrong++; if (wrongExamples.size < 400) wrongExamples += "$typed -> ${result.autoCorrection} ($expected)" }
                    }
                }
            }
        }

        val heldout = File(TestData.resourceDir, "eval/heldout_$lang.txt").readLines(Charsets.UTF_8)
            .filter { w -> w.isNotBlank() && !corrector.isKnown(w) }.take(samples)
        val changed = heldout.mapNotNull { w -> corrector.correct(w, previous).autoCorrection?.let { w to it } }
        val harmed = changed.map { (w, it) -> "$w -> $it" }
        // A rare word split into two, one of them of one or two letters (#384): a long word whose
        // ending happens to be a short dictionary word.
        val splitShort = changed.count { (_, it) -> ' ' in it && it.split(' ').any { half -> Corrector.letterCount(half) <= Corrector.MAX_SHORT_HALF } }

        val all = Tally().apply {
            byOp.values.forEach { fixed += it.fixed; wrong += it.wrong; missed += it.missed; top3 += it.top3; realWord += it.realWord }
        }
        val harmPct = 100.0 * harmed.size / heldout.size
        val report = LangReport(lang, 100.0 * all.fixed / all.total, 100.0 * all.wrong / all.total, harmPct)
        if (!verbose) return report
        val after = previous?.let { " after \"$it\"" } ?: ""
        println("===== $lang$after  (dictionary ${lexicon.size} words, $samples typos, ${heldout.size} held-out rare words)")
        println("%-14s %6s %6s %6s %6s %6s".format("error", "n", "fixed", "wrong", "missed", "top3"))
        (byOp.entries.map { it.key.name to it.value } + ("ALL" to all)).forEach { (name, t) ->
            println("%-14s %6d %6s %6s %6s %6s".format(name, t.total, t.pct(t.fixed), t.pct(t.wrong), t.pct(t.missed), t.pct(t.top3)))
        }
        println("typos that produced another valid word (need context, skipped): ${all.realWord}")
        timesUs.sort()
        println("SPEED: correct() avg %.2f ms, p50 %.2f ms, p95 %.2f ms, p99 %.2f ms, max %.2f ms".format(
            timesUs.average() / 1000, timesUs[timesUs.size / 2] / 1000.0, timesUs[timesUs.size * 95 / 100] / 1000.0,
            timesUs[timesUs.size * 99 / 100] / 1000.0, timesUs.last() / 1000.0))
        println("HARM: %.1f%% of valid rare words were changed".format(harmPct))
        println("HARM SPLIT: %d of %d valid rare words split, %d with a word of one or two letters".format(
            changed.count { ' ' in it.second }, heldout.size, splitShort))
        println("  wrong examples: " + wrongExamples.shuffled(Random(1)).take(15))
        println("  harm examples:  " + harmed.shuffled(Random(1)).take(15))
        return report
    }

    private companion object {
        const val SEED = 7
        const val SAMPLES = 3000
        /** Word pairs per language in [`glued word pairs`]. */
        const val GLUED_PAIRS = 500
        /** Regression guard: 2026-12-14, 49% (he) to 63% (ru) of glued pairs with a slip split right. */
        const val MIN_GLUED_SLIP_FIXED_PCT = 40.0
        const val SWEEP_SAMPLES = 700
        /** Word pairs per language with a word of one letter ([oneLetterPairs], #384). */
        const val ONE_LETTER_PAIRS = 300
        const val POOL_SIZE = 20000
        // Regression guards, a few points around the tuned baseline (alpha 3, oov prior 4).
        const val MIN_FIXED_PCT = 45.0
        const val MAX_HARM_PCT = 20.0
        // After a word in another script fewer English typos are fixed by design (2026-12-10: 52%)
        // and far fewer rare words changed (6.0%).
        const val MIN_FIXED_OTHER_SCRIPT_PCT = 40.0
        const val MAX_HARM_OTHER_SCRIPT_PCT = 10.0
        /** A word in another script for each language's typos to follow. */
        val OTHER_SCRIPT_BEFORE = listOf("en" to "про", "ru" to "about", "he" to "about")

        /**
         * A personal model like the tester's of #475, in the saved form: boldness at its cap; fixes
         * that are word swaps (one-letter ones made twice, so trusted), prefix completions and two
         * real typos; confusions the tester's model has, most of letters far apart, and two more of
         * neighbouring keys.
         */
        val POLLUTED = listOf(
            "personal-model v1",
            "b\t1.5",
            "f\tт\tи\t2.0", "f\tо\tи\t2.0", "f\tю\tи\t1.0", "f\tв\tи\t2.0", "f\tп\tи\t2.0", "f\tи\tа\t1.0",
            "f\tи\tя\t1.0", "f\tе\tк\t1.0", "f\tно\tне\t1.0", "f\tну\tн\t1.0", "f\tтоль\tтолько\t6.0",
            "f\tмен\tменя\t1.0", "f\tслад\tсладких\t3.0", "f\tакку\tаккуратно\t1.0", "f\tве\tвсе\t1.0",
            "f\tут\tутро\t1.0", "f\tна\tнас\t1.0", "f\tпривкт\tпривет\t2.0", "f\tкоччит\tкосячит\t1.0",
            "c\tви\t3.0", "c\tпи\t2.0", "c\tти\t2.0", "c\tюи\t1.0", "c\tои\t2.0", "c\tиа\t1.0",
            "c\tия\t1.0", "c\tек\t1.0", "c\tто\t1.0", "c\tке\t2.0", "c\tыв\t1.0",
        ).joinToString("\n", postfix = "\n")
    }
}
