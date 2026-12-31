package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry
import com.github.dm17ryk.smartaikeyboard.engine.TabletKeys
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * #1124 evaluation, not a gate: the same typing on a tablet's keyboard before #1124 (its size, its bottom row of
 * fixed widths, a phone's key places in the corrector) and now (wider sideways, the phone's proportions, the drawn
 * places). Runs only when app/build/tablet-eval exists; writes app/build/tablet-eval.txt.
 *
 * The finger's scatter is a phone's in dp ("same") or half as much again ("loose"): how a hand scatters on a
 * tablet was not measured.
 */
class TabletKeysEvalTest {

    /** The width the keys share and the distance of two rows, in dp. */
    private class Size(val keysDp: Double, val stepDp: Double)

    private class Layout(val size: Size, val drawn: DrawnKeys, val places: KeyGeometry)

    private class Screen(val name: String, val before: Size, val now: Size, val first: Size, val sideways: Boolean)


    @Test
    fun compare() {
        assumeTrue(listOf(File("build/tablet-eval"), File("app/build/tablet-eval")).any { it.exists() })
        val report = StringBuilder()
        fun line(s: String) { println(s); report.appendLine(s) }
        line("Tablet keys (#1124): $SENTENCES sentences, seed $SEED, fitted typist; each column: before, now (a2c278e6 between them, if there)")
        line("%-4s %-10s %-6s | typos%% | fixed%% | broke%% | wrong words%%".format("lang", "screen", "finger"))
        for (lang in listOf("en", "ru", "he")) {
            val simLang = SimLanguage.load(lang)
            val rows = TestData.letterRows(lang)
            val shift = TestData.shiftKey(lang)
            val letters = rows.map { it.size }
            for (screen in SCREENS) {
                val before = screen.before.let {
                    Layout(it, DrawnKeys.phoneRows(letters, shift, BEFORE_SPACE_DP / it.keysDp, 1 - AFTER_SPACE_DP / it.keysDp), KeyGeometry.standard(rows, shift))
                }
                val now = Layout(screen.now, DrawnKeys.phoneRows(letters, shift, SPACE.spaceStart, SPACE.spaceEnd), KeyGeometry.tablet(rows, shift, SPACE))
                val layouts = mutableListOf(before, now)
                for ((finger, spread) in listOf("same" to 1.0, "loose" to 1.5)) {
                    val t = layouts.map { layout ->
                        // The simulator's units: rows are SimKeyboard.ROW_HEIGHT apart, as wide as the screen's own keys are for that.
                        val dp = SimKeyboard.ROW_HEIGHT / layout.size.stepDp
                        val keyboard = SimKeyboard(rows, shift, physicalWidth = layout.size.keysDp * dp, scatterUnit = spread * PHONE_KEY_DP * dp, drawn = layout.drawn)
                        SimRun.runOn(simLang, SEED, SENTENCES, SimTypists.fitted(simLang), keyboard,
                            TestData.corrector(lang, withContext = true).apply { useGeometry(layout.places) })
                    }
                    fun all(f: (SimTally) -> Double) = t.joinToString(" ") { "%6.2f".format(f(it)) }
                    line("%-4s %-10s %-6s | %s | %s | %s | %s".format(
                        lang, screen.name, finger, all { it.typoPct }, all { it.fixedPct }, all { it.brokenPct }, all { it.wrongAfter }))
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
        /** The bottom row's fixed keys before and after the space bar, with their gaps: 123, emoji, comma; point, Enter. */
        const val BEFORE_SPACE_DP = 132.0
        const val AFTER_SPACE_DP = 104.0
        /** Now they are shares of a phone's row of 399 dp, with an arrow key of 32 dp at each side of the space bar. */
        val SPACE = TabletKeys((BEFORE_SPACE_DP + 32) / 399, 1 - (AFTER_SPACE_DP + 32) / 399)
        val SCREENS = listOf(
            Screen("8.7 side", Size(675.0, 45.0), Size(844.0, 43.0), Size(680.0, 43.0), true),
            Screen("8.7 up", Size(589.0, 54.0), Size(589.0, 54.0), Size(589.0, 54.0), false),
            Screen("10 side", Size(810.0, 54.0), Size(1088.0, 54.0), Size(861.0, 54.0), true),
            Screen("10 up", Size(788.0, 54.0), Size(788.0, 54.0), Size(788.0, 54.0), false),
        )
    }
}
