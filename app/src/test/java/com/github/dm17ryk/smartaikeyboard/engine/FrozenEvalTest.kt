package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import com.github.dm17ryk.smartaikeyboard.engine.Typos.Op

/**
 * The FROZEN split (#550), for judging a release only: DO NOT tune [Corrector.Config], the dictionary or
 * any rule against these lines; use the tuning evals ([CorrectorEvalTest], [ContextEvalTest],
 * [RegressionSetTest]) for that. See [FrozenEval] for what the cases are and why they are files.
 *
 * To make the files again, on purpose (a new split after a number here has steered a change):
 * `FROZEN_REGEN=1 FROZEN_SEED=<a new seed> ./gradlew :app:testDebugUnitTest --tests "*FrozenEvalTest.regenerate*"`;
 * commit the files. The seed must differ from every seed of [FrozenEval.SPENT_SEEDS], or a spent split comes
 * back; add it there in the same commit.
 */
class FrozenEvalTest {

    private class Tally {
        var fixed = 0; var wrong = 0; var missed = 0; var top3 = 0
        val total get() = fixed + wrong + missed
        fun pct(n: Int) = if (total == 0) "  -  " else "%5.1f".format(100.0 * n / total)
    }

    private class Report(val fixedPct: Double, val wrongPct: Double, val harmPct: Double, val typos: Int, val rare: Int)

    @Test
    fun `frozen split (#550)`() {
        for (lang in LANGUAGES) {
            val r = evaluate(lang)
            println("FROZEN %s: fixed %.1f wrong %.1f harm %.1f (%d typos, %d rare words; judge a release only, never tune on it)".format(
                lang, r.fixedPct, r.wrongPct, r.harmPct, r.typos, r.rare))
            assertTrue("FROZEN $lang: fixed ${r.fixedPct}", r.fixedPct >= MIN_FIXED_PCT)
            assertTrue("FROZEN $lang: harm ${r.harmPct}", r.harmPct <= MAX_HARM_PCT)
            assertTrue("FROZEN $lang: wrong ${r.wrongPct}", r.wrongPct <= MAX_WRONG_PCT)
        }
    }

    @Test
    fun `the frozen files are there and well formed`() {
        for (lang in LANGUAGES) {
            val cases = FrozenEval.load(lang)
            assertTrue("$lang: ${cases.typos.size} typos", cases.typos.size >= MIN_TYPOS)
            assertTrue("$lang: ${cases.rare.size} rare words", cases.rare.size >= MIN_RARE)
            assertEquals("$lang: rare words are listed once", cases.rare.size, cases.rare.toSet().size)
            for (op in Op.entries) assertTrue("$lang: no $op typo", cases.typos.any { it.op == op })
        }
    }

    /**
     * #550: no input of the frozen split is an input of another eval. The words of the held-out
     * sentences (every eval that types sentences reads them), the held-out rare words, the
     * regression set and the words the dictionary-sampled evals draw ([DictionaryEvalInputs]) are out; and the eval resource folder holds only the files this accounts for, so
     * a new eval input file cannot slip in without this test failing.
     */
    @Test
    fun `no frozen input is read by another eval`() {
        for (lang in LANGUAGES) {
            val clash = FrozenEval.wordsOf(FrozenEval.load(lang)).intersect(FrozenEval.consumedWords(lang))
            assertTrue("$lang: frozen words that another eval reads: ${clash.take(20)}", clash.isEmpty())
        }
        val dir = File(TestData.resourceDir, "eval")
        val files = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).invariantSeparatorsPath }.toSortedSet()
        val known = sortedSetOf("NOTICE.txt") +
            LANGUAGES.flatMap { listOf("sentences_$it.txt", "heldout_$it.txt", "regression/regression_$it.txt", "frozen/frozen_$it.txt") } +
            FrozenEval.NAME_EVAL_LANGUAGES.flatMap { lang -> FrozenEval.NAME_EVAL_FILES.map { "names/${it}_$lang.txt" } } +
            FrozenEval.MIXED_FILES.map { "mixed/$it.txt" } + FrozenEval.TERMS_FILE.removePrefix("eval/")
        assertEquals("eval inputs: a new file must be added to FrozenEval.consumedWords and to this list", known.toSortedSet(), files)
    }

    /** A frozen typo the corrector now knows as a word would leave the sample silently; it must fail instead. */
    @Test
    fun `every frozen typo is still unknown`() {
        for (lang in LANGUAGES) {
            val cases = FrozenEval.load(lang)
            requireNone(lang, "typos are known words", FrozenEval.knownTypos(cases, frozenCorrector(lang, cases)))
        }
    }

    /** Harm counts only words the frozen dictionary lacks under the real recognition rules (prefixes included). */
    @Test
    fun `every frozen rare word is unknown without its entry`() {
        for (lang in LANGUAGES) {
            val cases = FrozenEval.load(lang)
            requireNone(lang, "rare words are still known without their entry", FrozenEval.knownRareWords(cases, frozenCorrector(lang, cases)))
        }
    }

    /**
     * Opt-in: makes the frozen files from the dictionary as it is, with a new seed. Skipped unless the
     * environment has FROZEN_REGEN=1; then FROZEN_SEED must be a seed no committed split used.
     */
    @Test
    fun `regenerate the frozen cases (opt in)`() {
        assumeTrue("set FROZEN_REGEN=1 to make the frozen files again", System.getenv("FROZEN_REGEN") == "1")
        val seed = FrozenEval.newSplitSeed(System.getenv("FROZEN_SEED"), FrozenEval.SPENT_SEEDS + LANGUAGES.map(FrozenEval::seedOf))
        for (lang in LANGUAGES) {
            FrozenEval.file(lang).apply { parentFile.mkdirs() }.writeText(FrozenEval.generate(lang, seed), Charsets.UTF_8)
        }
    }

    /** Each file records the seed it was made with, so a new split can be told to use another (Codex on #562). */
    @Test
    fun `every frozen file records its seed`() {
        val seeds = LANGUAGES.map(FrozenEval::seedOf)
        assertEquals("all languages of a split share one seed: $seeds", 1, seeds.toSet().size)
    }

    /** The seed of the files is the last spent one, so every older seed stays spent (#752 review). */
    @Test
    fun `every spent seed is kept`() {
        assertEquals(FrozenEval.SPENT_SEEDS.last(), FrozenEval.seedOf(LANGUAGES.first()))
        assertEquals("a seed is listed once", FrozenEval.SPENT_SEEDS.size, FrozenEval.SPENT_SEEDS.toSet().size)
        assertTrue(FrozenEval.FIRST_SEED in FrozenEval.SPENT_SEEDS)
        for (old in FrozenEval.SPENT_SEEDS) {
            assertFails { FrozenEval.newSplitSeed(old.toString(), FrozenEval.SPENT_SEEDS) }
        }
    }

    @Test
    fun `a new split needs a new seed`() {
        val spent = listOf(FrozenEval.FIRST_SEED)
        assertEquals(42, FrozenEval.newSplitSeed("42", spent))
        assertFails { FrozenEval.newSplitSeed(null, spent) }
        assertFails { FrozenEval.newSplitSeed("not a number", spent) }
        assertFails { FrozenEval.newSplitSeed(FrozenEval.FIRST_SEED.toString(), spent) }
    }

    private fun assertFails(block: () -> Unit) {
        val failed = try { block(); false } catch (_: IllegalArgumentException) { true }
        assertTrue("expected IllegalArgumentException", failed)
    }

    private fun evaluate(lang: String): Report {
        val cases = FrozenEval.load(lang)
        // A dictionary that lacks the rare words: they are the valid words it does not know.
        val corrector = frozenCorrector(lang, cases)
        // Every case is scored: a case whose premise broke fails here, it never leaves the sample.
        requireNone(lang, "typos are known words", FrozenEval.knownTypos(cases, corrector))
        requireNone(lang, "rare words are still known without their entry", FrozenEval.knownRareWords(cases, corrector))
        val byOp = Op.entries.associateWith { Tally() }
        val wrongExamples = ArrayList<String>()
        for (t in cases.typos) {
            val tally = byOp.getValue(t.op)
            if (t.op == Op.EXTRA_SPACE) {
                val (left, right) = t.typed.split('+', limit = 2)
                when (val merged = corrector.tryMerge(left, right)) {
                    t.expected -> tally.fixed++
                    null -> tally.missed++
                    else -> { tally.wrong++; wrongExamples += "${t.typed} -> $merged (${t.expected})" }
                }
                continue
            }
            val result = corrector.correct(t.typed)
            if (result.suggestions.take(3).any { it.text == t.expected } || result.autoCorrection == t.expected) tally.top3++
            when (result.autoCorrection) {
                t.expected -> tally.fixed++
                null -> tally.missed++
                else -> { tally.wrong++; if (wrongExamples.size < 400) wrongExamples += "${t.typed} -> ${result.autoCorrection} (${t.expected})" }
            }
        }
        val changed = cases.rare.mapNotNull { w -> corrector.correct(w).autoCorrection?.let { w to it } }
        val all = Tally().apply { byOp.values.forEach { fixed += it.fixed; wrong += it.wrong; missed += it.missed; top3 += it.top3 } }
        val harmPct = 100.0 * changed.size / cases.rare.size
        println("===== FROZEN $lang  (dictionary without the rare words, ${cases.typos.size} typos, ${cases.rare.size} rare words)")
        println("%-20s %6s %6s %6s %6s %6s".format("error", "n", "fixed", "wrong", "missed", "top3"))
        (byOp.entries.map { it.key.name to it.value } + ("ALL" to all)).forEach { (name, t) ->
            println("%-20s %6d %6s %6s %6s %6s".format("FROZEN $name", t.total, t.pct(t.fixed), t.pct(t.wrong), t.pct(t.missed), t.pct(t.top3)))
        }
        println("FROZEN HARM: %.1f%% of valid rare words were changed".format(harmPct))
        println("FROZEN HARM SPLIT: %d of %d valid rare words split".format(changed.count { ' ' in it.second }, cases.rare.size))
        println("  FROZEN wrong examples: " + wrongExamples.shuffled(Random(1)).take(15))
        println("  FROZEN harm examples:  " + changed.map { (w, it) -> "$w -> $it" }.shuffled(Random(1)).take(15))
        return Report(100.0 * all.fixed / all.total, 100.0 * all.wrong / all.total, harmPct, cases.typos.size, cases.rare.size)
    }

    /**
     * Fails when a case's premise no longer holds (the dictionary or the recognition rules moved): it is
     * never skipped, as a skip would change the sample, not the score.
     */
    private fun requireNone(lang: String, what: String, broken: List<String>) {
        if (broken.isEmpty()) return
        throw AssertionError("FROZEN $lang: ${broken.size} $what, e.g. ${broken.take(8)}. The frozen cases no longer fit " +
            "the dictionary; make a new split on purpose with FROZEN_REGEN=1 and a new FROZEN_SEED (see the class doc) and commit the files.")
    }

    private companion object {
        /** The corrector each language's cases are scored with: the dictionary without the rare words. */
        private val frozenCorrectors = HashMap<Pair<String, List<String>>, Corrector>()
        fun frozenCorrector(lang: String, cases: FrozenEval.Cases): Corrector =
            frozenCorrectors.getOrPut(lang to cases.rare) { TestData.correctorWithout(lang, cases.rare.toSet()) }

        val LANGUAGES = listOf("en", "ru", "he")
        const val MIN_TYPOS = 1000
        const val MIN_RARE = 300
        /** Loose guards: the split judges a release, it is not a target. */
        const val MIN_FIXED_PCT = 30.0
        const val MAX_HARM_PCT = 40.0
        const val MAX_WRONG_PCT = 15.0
    }
}
