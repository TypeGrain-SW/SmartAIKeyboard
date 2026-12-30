package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * #1123 evaluation, not a gate: the same typist, sentences and seeds on the standard letter rows and on the split
 * keyboard, whose typed keys report the half they are on. Runs only when app/build/split-eval exists; writes
 * app/build/split-eval.txt. The typist's scatter is in the key widths of each layout, so the two differ only in
 * where the keys are. "split, old places": the split keyboard with a corrector that takes its keys for the standard ones.
 */
class SplitEvalTest {

    private class Variant(val name: String, val keyboard: KeyGeometry.SplitPlaces?, val corrector: KeyGeometry.SplitPlaces?)

    @Test
    fun compare() {
        assumeTrue(File(TestData.moduleDir, "build/split-eval").exists())
        val report = StringBuilder()
        fun line(s: String) { println(s); report.appendLine(s) }
        line("Split keyboard (#1123): $SENTENCES sentences, seeds $SEEDS, the fitted typist")
        line("%-4s %-20s %7s %7s %7s %8s %8s".format("lang", "keys", "typos%", "fixed%", "broke%", "wrong>%", "wrong<%"))
        val doubled = KeyGeometry.SplitPlaces(GAP_PER_HALF, doubleMiddle = true)
        val single = doubled.copy(doubleMiddle = false)
        val variants = listOf(
            Variant("standard", null, null), Variant("split", doubled, doubled),
            Variant("split, no doubles", single, single), Variant("split, old places", doubled, null),
        )
        for (lang in listOf("en", "ru", "he")) {
            val simLang = SimLanguage.load(lang)
            val rows = TestData.letterRows(lang)
            val shift = TestData.shiftKey(lang)
            for (v in variants) {
                val corrector = TestData.corrector(lang, withContext = true)
                corrector.useGeometry(v.corrector?.let { KeyGeometry.split(rows, shift, it) } ?: KeyGeometry.standard(rows, shift))
                val keyboard = SimKeyboard(rows, shift, split = v.keyboard)
                val runs = SEEDS.map { seed ->
                    // No offsets of single keys: they were measured on the standard keyboard only.
                    SimRun.runOn(simLang, seed, SENTENCES, { kb, rnd -> FittedTypist(kb, SimTypists.model, rnd, null) }, keyboard, corrector)
                }
                fun mean(of: (SimTally) -> Double) = runs.map(of).average()
                line("%-4s %-20s %7.2f %7.2f %7.2f %8.2f %8.2f".format(
                    lang, v.name, mean { it.typoPct }, mean { it.fixedPct }, mean { it.brokenPct }, mean { it.wrongBefore }, mean { it.wrongAfter }))
            }
        }
        line("typos% = words typed wrong; fixed% of them; broke% = right words changed; wrong>/<% = wrong words before and after correction")
        File(TestData.moduleDir, "build/split-eval.txt").writeText(report.toString(), Charsets.UTF_8)
    }

    private companion object {
        const val SENTENCES = 150
        val SEEDS = listOf(98, 99, 100)
        /** The gap of 30 % of the row, in widths of a half (35 %). */
        const val GAP_PER_HALF = 0.857
    }
}
