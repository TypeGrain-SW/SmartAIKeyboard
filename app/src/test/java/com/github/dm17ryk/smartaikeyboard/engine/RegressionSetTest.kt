package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.engine.RegressionSet.Outcome
import com.github.dm17ryk.smartaikeyboard.engine.RegressionSet.Status
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Runs the phone regression set (#506, `src/test/resources/eval/regression`) for every language that
 * has one, prints a fixed / wrong / left line per case, and gates it:
 *
 * - a case marked `pass` that no longer passes fails the build (a once-fixed case broke);
 * - the wrong results of a language may not rise above its file's `max-wrong`;
 * - frequent clean dictionary words may not be changed more often than [MAX_CLEAN_HARM_PCT].
 *
 * The report of each language is also written to `app/build/reports/regression/regression_<lang>.txt`,
 * sorted and free of anything that varies between runs: diff the files of master and of a branch
 * (`git diff --no-index master.txt branch.txt`) to see exactly which cases moved.
 */
class RegressionSetTest {

    private val languages = RegressionSet.languages()

    @Test
    fun `every shipped language has a regression set`() {
        assertEquals(TestData.shippedLanguages.sorted(), languages.filter { it in TestData.shippedLanguages })
    }

    @Test
    fun `the files are well formed`() {
        for (lang in languages) {
            val file = RegressionSet.load(lang)
            val ids = file.cases.map { it.id }
            assertEquals("$lang: ids must be unique", ids.distinct(), ids)
            assertTrue("$lang: no cases", file.cases.isNotEmpty())
        }
    }

    @Test
    fun `report and gates`() {
        val failures = ArrayList<String>()
        for (lang in languages) {
            val file = RegressionSet.load(lang)
            val results = RegressionSet.run(file)
            val report = RegressionSet.report(file, results)
            print(report)
            writeReport("regression_$lang.txt", report)
            for (r in results) {
                if (r.case.status == Status.PASS && !r.good) {
                    failures += "$lang ${r.case.id}: a case that passed is now ${r.outcome} (${r.case.typed} -> ${r.got}; wanted ${r.case.action.tag} ${r.case.target ?: ""})"
                }
                if (r.case.status == Status.GAP && r.good) {
                    println("PROMOTE $lang ${r.case.id}: the gap of ${r.case.source} passes now; mark it pass")
                }
            }
            val wrong = results.count { it.outcome == Outcome.WRONG }
            if (wrong > file.maxWrong) {
                failures += "$lang: $wrong wrong results, more than max-wrong ${file.maxWrong}: " +
                    results.filter { it.outcome == Outcome.WRONG }.joinToString { "${it.case.id} (${it.case.typed} -> ${it.got})" }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** #615: the `learned` field needs its prefix and well-formed lower-case fixes, or the load fails. */
    @Test
    fun `a learned field is read only with its prefix and well formed fixes`() {
        assertEquals(listOf("тв" to "ты"), RegressionSet.parseLearned("learned: тв>ты", "t"))
        assertEquals(listOf("тв" to "ты", "un" to "in"), RegressionSet.parseLearned("learned: тв>ты, un>in", "t"))
        // Text of a source with a "|" in it, an empty list, a capital, a missing or repeated side.
        for (bad in listOf("тв>ты", "see #508", "learned:", "learned: тв>Ты", "learned: тв", "learned: тв>", "learned: тв>тв", "learned: тв>ты,")) {
            val failed = runCatching { RegressionSet.parseLearned(bad, "t") }.isFailure
            assertTrue("'$bad' must fail", failed)
        }
    }

    /** #550: the strip shows [RegressionSet.STRIP_ALTERNATIVES] alternatives, so a third-place target is not shown. */
    @Test
    fun `a suggest target third in the candidates counts as left`() {
        val case = RegressionSet.Case("t1", null, "tpyo", RegressionSet.Action.SUGGEST, "typo", Status.PASS, "#550")
        val third = RegressionSet.judgeSuggest(case, null, listOf("two", "tyo", "typo"), "tpyo")
        assertEquals(Outcome.LEFT, third.outcome)
        val second = RegressionSet.judgeSuggest(case, null, listOf("two", "typo", "tyo"), "tpyo")
        assertEquals(Outcome.SUGGESTED, second.outcome)
        // The typed word does not take a slot: with it first, the target in the third place of the list is shown.
        val typedFirst = RegressionSet.judgeSuggest(case, null, listOf("tpyo", "two", "typo"), "tpyo")
        assertEquals(Outcome.SUGGESTED, typedFirst.outcome)
        assertEquals(Outcome.WRONG, RegressionSet.judgeSuggest(case, "two", listOf("typo"), "tpyo").outcome)
    }

    /**
     * Frequent dictionary words, typed right, must be left alone: with no word before and at a sentence
     * start. Counts the words the corrector would put another word in for; it is the clean-word
     * harm of the language, whatever the typos do.
     */
    @Test
    fun `clean words are left alone`() {
        val failures = ArrayList<String>()
        for (lang in languages) {
            val corrector = RegressionSet.corrector(lang)
            val lexicon = TestData.lexicon(lang)
            val words = DictionaryEvalInputs.rankedWords(lexicon, lang).take(CLEAN_WORDS)
            for ((name, previous) in listOf("alone" to null, "at a start" to BigramModel.START)) {
                // A name put in with a capital ("john" -> "John") is the same word: only another word is harm.
                val changed = words.mapNotNull { w ->
                    corrector.correct(w, previous).autoCorrection?.takeUnless { it.equals(w, ignoreCase = true) }?.let { w to it }
                }
                val pct = 100.0 * changed.size / words.size
                println("CLEAN %s %-10s %d frequent words, changed %d (%.2f%%); e.g. %s".format(
                    lang, name, words.size, changed.size, pct, changed.take(8).joinToString { "${it.first} -> ${it.second}" }))
                writeReport("clean_${lang}_${name.replace(' ', '_')}.txt",changed.joinToString("\n", postfix = "\n") { "${it.first} -> ${it.second}" })
                if (pct > MAX_CLEAN_HARM_PCT) failures += "$lang $name: $pct% of frequent clean words changed (max $MAX_CLEAN_HARM_PCT)"
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private fun writeReport(fileName: String, text: String) {
        val dir = listOf(File("build"), File("app/build")).first { it.isDirectory }.resolve("reports/regression")
        dir.mkdirs()
        File(dir, fileName).writeText(text, Charsets.UTF_8)
    }

    private companion object {
        /** Most frequent dictionary words per language checked as clean words. */
        const val CLEAN_WORDS = 5000
        /** Regression guard on the share of those words changed to another word (2026-12-17: 0 alone, 0.1 to 0.5% at a start). */
        const val MAX_CLEAN_HARM_PCT = 1.0
    }
}
