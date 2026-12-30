package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry
import com.github.dm17ryk.smartaikeyboard.engine.TabletKeys
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * #1124 evaluation, not a gate: the same typing on a tablet's keys, corrected with a phone's key places (as
 * before) and with the places the tablet draws. Runs only when app/build/tablet-eval exists; writes
 * app/build/tablet-eval.txt.
 *
 * The finger's scatter is a phone's in dp ("same") or half as much again ("loose"): how a hand scatters on a
 * tablet was not measured.
 */
class TabletKeysEvalTest {

    /** The width the keys share and the distance of two rows, in dp, as the keyboard draws them. */
    private class Screen(val name: String, val keysDp: Double, val stepDp: Double, val cells: Int)

    @Test
    fun compare() {
        assumeTrue(listOf(File("build/tablet-eval"), File("app/build/tablet-eval")).any { it.exists() })
        val report = StringBuilder()
        fun line(s: String) { println(s); report.appendLine(s) }
        line("Tablet keys (#1124): $SENTENCES sentences, seed $SEED, fitted typist; places: a phone's, the tablet's")
        line("%-4s %-10s %-6s %7s | %-13s | %-13s | %s".format("lang", "screen", "finger", "typos%", "fixed%", "broke%", "wrong words%"))
        for (lang in listOf("en", "ru", "he")) {
            val simLang = SimLanguage.load(lang)
            val rows = TestData.letterRows(lang)
            val shift = TestData.shiftKey(lang)
            for (screen in SCREENS) {
                val keys = TabletKeys(shift, screen.cells)
                // The simulator's units: rows are SimKeyboard.ROW_HEIGHT apart, as wide as the screen's own keys are for that.
                val dp = SimKeyboard.ROW_HEIGHT / screen.stepDp
                for ((finger, spread) in listOf("same" to 1.0, "loose" to 1.5)) {
                    val unit = spread * PHONE_KEY_DP * dp
                    val keyboard = SimKeyboard(rows, shift, physicalWidth = screen.keysDp * dp, scatterUnit = unit, tablet = keys)
                    val places = listOf(KeyGeometry.standard(rows, shift), KeyGeometry.tablet(rows, shift, keys))
                    val t = places.map {
                        SimRun.runOn(simLang, SEED, SENTENCES, SimTypists.fitted(simLang), keyboard,
                            TestData.corrector(lang, withContext = true).apply { useGeometry(it) })
                    }
                    fun all(f: (SimTally) -> Double) = t.joinToString(" ") { "%6.2f".format(f(it)) }
                    line("%-4s %-10s %-6s %7.2f | %s | %s | %s".format(
                        lang, screen.name, finger, t[0].typoPct, all { it.fixedPct }, all { it.brokenPct }, all { it.wrongAfter }))
                }
            }
        }
        File(TestData.moduleDir, "build/tablet-eval.txt").writeText(report.toString(), Charsets.UTF_8)
    }

    private companion object {
        const val SEED = 1124
        const val SENTENCES = 150
        /** A phone's letter key, 411 dp / 10. */
        const val PHONE_KEY_DP = 41.0
        val SCREENS = listOf(
            Screen("8.7 side", 680.0, 43.0, 10), Screen("8.7 up", 589.0, 54.0, 0),
            Screen("10 side", 867.0, 54.0, 10), Screen("10 up", 788.0, 54.0, 0),
        )
    }
}
