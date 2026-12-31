package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
import kotlin.math.sqrt
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * #1123 evaluation, not a gate: the same typist, sentences and seeds on the standard letter rows and on the split
 * keyboard, whose typed keys report the half they are on. Runs only when app/build/split-eval exists; writes
 * app/build/split-eval.txt: for each variant the mean over the seeds and its standard error. -Dsplit.seeds=N,
 * -Dsplit.langs and -Dsplit.variants (comma lists) narrow or widen the run. The typist's scatter is in the key widths of each layout, so the two differ only in
 * where the keys are. "split, old places": the split keyboard with a corrector that takes its keys for the standard ones.
 */
class SplitEvalTest {

    private class Variant(val name: String, val keyboard: KeyGeometry.SplitPlaces?, val corrector: KeyGeometry.SplitPlaces?)

    @Test
    fun compare() {
        assumeTrue(File(TestData.moduleDir, "build/split-eval").exists())
        val report = StringBuilder()
        fun line(s: String) { println(s); report.appendLine(s) }
        val seeds = List(System.getProperty("split.seeds")?.toInt() ?: SEEDS) { FIRST_SEED + it }
        val langs = System.getProperty("split.langs")?.split(',') ?: listOf("en", "ru", "he")
        val only = System.getProperty("split.variants")?.split(',')
        line("Split keyboard (#1123): $SENTENCES sentences, ${seeds.size} seeds from $FIRST_SEED, the fitted typist; mean ± standard error")
        line("%-4s %-20s %13s %13s %13s".format("lang", "keys", "wrong before", "wrong after", "broke%"))
        val doubled = KeyGeometry.SplitPlaces(GAP_PER_HALF, doubleMiddle = true)
        val single = doubled.copy(doubleMiddle = false)
        val variants = listOf(
            Variant("standard", null, null), Variant("split", doubled, doubled),
            Variant("split, no doubles", single, single), Variant("split, old places", doubled, null),
        ).filter { only == null || it.name in only }
        for (lang in langs) {
            val simLang = SimLanguage.load(lang)
            val rows = TestData.letterRows(lang)
            val shift = TestData.shiftKey(lang)
            for (v in variants) {
                val corrector = TestData.corrector(lang, withContext = true)
                corrector.useGeometry(v.corrector?.let { KeyGeometry.split(rows, shift, it) } ?: KeyGeometry.standard(rows, shift))
                val keyboard = SimKeyboard(rows, shift, split = v.keyboard)
                // The same sentences for every seed and variant. No offsets of single keys: measured on the standard keyboard only.
                val runs = seeds.map { seed ->
                    SimRun.runOn(simLang, seed, SENTENCES, { kb, rnd -> FittedTypist(kb, SimTypists.model, rnd, null) }, keyboard, corrector)
                }
                fun stat(of: (SimTally) -> Double): String {
                    val x = runs.map(of)
                    val mean = x.average()
                    val error = if (x.size < 2) 0.0 else sqrt(x.sumOf { (it - mean) * (it - mean) } / (x.size - 1) / x.size)
                    return "%6.2f ± %.2f".format(mean, error)
                }
                line("%-4s %-20s %13s %13s %13s".format(lang, v.name, stat { it.wrongBefore }, stat { it.wrongAfter }, stat { it.brokenPct }))
            }
        }
        line("wrong before/after = words wrong in percent without and with correction; broke% = right words the correction changed")
        File(TestData.moduleDir, "build/split-eval.txt").writeText(report.toString(), Charsets.UTF_8)
    }

    private companion object {
        const val SENTENCES = 150
        const val SEEDS = 10
        const val FIRST_SEED = 98
        /** The gap of 30 % of the row, in widths of a half (35 %). */
        const val GAP_PER_HALF = 0.857
    }
}
