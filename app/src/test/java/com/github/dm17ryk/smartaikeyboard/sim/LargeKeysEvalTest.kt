package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.Abbreviations
import com.github.dm17ryk.smartaikeyboard.engine.CharModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Typos
import com.github.dm17ryk.smartaikeyboard.layout.LargeKeysLayout
import com.github.dm17ryk.smartaikeyboard.layout.LargeKeysLayout.Arrangement
import java.io.File
import kotlin.random.Random
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * #387 evaluation, not a gate: the corrector and the typing simulator on today's letter rows and on the
 * Large keys arrangements. Runs only when app/build/largekeys-eval exists; writes app/build/largekeys-eval.txt.
 *
 * Fair comparison: every geometry keeps today's physical keyboard (its width in today's key widths, rows
 * 1.35 of today's key widths apart, Shift and Delete as wide as the last row's letters, as the view
 * draws them), and the typists' scatter stays in today's key widths, so wider keys mean fewer slips.
 * The corrector gets the same geometry in its own units (the widest row's key width).
 */
class LargeKeysEvalTest {

    private data class Variant(val name: String, val rows: List<List<String>>, val engineModel: Boolean = false)

    @Test
    fun compare() {
        assumeTrue(listOf(File("build/largekeys-eval"), File("app/build/largekeys-eval")).any { it.exists() })
        val report = StringBuilder()
        fun line(s: String) { println(s); report.appendLine(s) }
        line("Large keys (#387) engine comparison: sim $SENTENCES sentences seed $SEED; corrector eval $SAMPLES typos seed $EVAL_SEED")
        line("%-4s %-15s %-12s %8s | %-7s %6s %7s %6s %7s %7s %7s | %6s %6s %6s".format(
            "lang", "geometry", "rows", "keyGain", "typist", "slip%", "typos%", "fixed%", "broke%", "wrong>%", "wrong<%", "fix", "wrong", "harm"))
        for (lang in LANGS) {
            val spec = TestData.spec(lang)
            val shift = spec.cased
            val today = spec.rows.drop(1).map { row -> row.keys.map { it.label } }
            val variants = listOf(Variant("today (engine)", today, engineModel = true), Variant("today", today)) +
                Arrangement.entries.map { a -> Variant(NAMES.getValue(a), LargeKeysLayout.reflow(spec, a).rows.map { r -> r.keys.map { it.label } }) }
            val todayWidth = widest(today)
            val edge = LargeKeysLayout.edgeKeys(shift)
            val todayMin = LargeKeysLayout.keyShares(today.map { it.size }, edge).min()
            val simLang = SimLanguage.load(lang)
            for (v in variants) {
                val keyboard = if (v.engineModel) SimKeyboard(v.rows, shift)
                else SimKeyboard(v.rows, shift, physicalWidth = todayWidth, edgeKeysAsLetters = true, scatterUnit = 1.0)
                val geometry = if (v.engineModel) TestData.geometry(lang)
                // The app's own geometry for the large keys layout; on today's rows it only draws Shift and Delete as the view does.
                else KeyGeometry.large(v.rows, shift, standardKeysAcross = todayWidth.toInt())
                val withContext = corrector(lang, geometry, withContext = true)
                val eval = evaluate(lang, geometry, corrector(lang, geometry, withContext = false))
                val gain = LargeKeysLayout.keyShares(v.rows.map { it.size }, edge).min() / todayMin - 1
                val typists = listOf<Pair<String, TypistFactory>>(
                    FittedTypist.NAME to { kb, rnd -> FittedTypist(kb, SimTypists.model, rnd, if (v.engineModel) lang else null) },
                    TypistProfile.NORMAL.name to SimTypists.guessed(TypistProfile.NORMAL),
                )
                for ((i, typist) in typists.withIndex()) {
                    val t = SimRun.runOn(simLang, SEED, SENTENCES, typist.second, keyboard, withContext)
                    val slips = t.slips.filterKeys { it in KEY_SLIPS }.values.sum()
                    val left = if (i == 0) "%-4s %-15s %-12s %+7.0f%%".format(lang, v.name, v.rows.joinToString("/") { it.size.toString() }, 100 * gain)
                    else "%-4s %-15s %-12s %8s".format("", "", "", "")
                    val right = if (i == 0) "%6.1f %6.1f %6.1f".format(eval[0], eval[1], eval[2]) else ""
                    line("%s | %-7s %6.2f %7.1f %6.1f %7.2f %7.1f %7.1f | %s".format(
                        left, typist.first, t.pct(slips, t.presses), t.typoPct, t.fixedPct, t.brokenPct, t.wrongBefore, t.wrongAfter, right))
                }
            }
        }
        line("slip% = presses that hit another key, the space bar, Shift/Delete or nothing (substituted, space for letter, letter for space, off)")
        line("fix/wrong/harm = CorrectorEvalTest style: synthetic typos made with that geometry, % fixed / wrongly changed; harm = rare valid words changed")
        File(TestData.moduleDir, "build/largekeys-eval.txt").writeText(report.toString(), Charsets.UTF_8)
    }

    private fun widest(rows: List<List<String>>) = rows.maxOf { row -> row.count { it.length == 1 } }.toDouble()

    private val charModels = HashMap<String, CharModel>()

    private fun corrector(lang: String, geometry: KeyGeometry, withContext: Boolean) = Corrector(
        lexicon = TestData.lexicon(lang),
        geometry = geometry,
        charModel = charModels.getOrPut(lang) { Languages.charModel(TestData.lexicon(lang), TestData.misspellings(lang)) },
        wordPrefixes = Languages.wordPrefixes(lang),
        isPlausibleSpelling = { Languages.isPlausibleSpelling(lang, it) },
        bigrams = if (withContext) TestData.bigrams(lang) else null,
        abbreviations = Abbreviations.EMPTY,
        hyphenParticles = Languages.hyphenParticles(lang),
        misspellings = TestData.misspellings(lang),
    )

    /** CorrectorEvalTest's evaluate, on [geometry]: fixed %, wrong %, harm %. */
    private fun evaluate(lang: String, geometry: KeyGeometry, corrector: Corrector): DoubleArray {
        val lexicon = TestData.lexicon(lang)
        val rnd = Random(EVAL_SEED)
        val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val pool = (0 until minOf(20000, lexicon.size)).map(lexicon::word).filter { w -> w.length >= 3 && w.all { it in letters } }
        val common = pool.take(2000)
        var fixed = 0; var wrong = 0; var missed = 0
        repeat(SAMPLES) {
            val intended = pool[rnd.nextInt(pool.size)]
            val op = Typos.pickOp(rnd)
            if (op == Typos.Op.EXTRA_SPACE) {
                val cut = 1 + rnd.nextInt(intended.length - 1)
                when (corrector.tryMerge(intended.substring(0, cut), intended.substring(cut))) {
                    intended -> fixed++
                    null -> missed++
                    else -> wrong++
                }
                return@repeat
            }
            val second = common[rnd.nextInt(common.size)]
            val expected = if (op == Typos.Op.MISSING_SPACE) "$intended $second" else intended
            val typed = if (op == Typos.Op.MISSING_SPACE) intended + second else Typos.typo(intended, op, geometry, letters, rnd)
            if (typed == null || corrector.isKnown(typed)) return@repeat
            when (corrector.correct(typed, null).autoCorrection) {
                expected -> fixed++
                null -> missed++
                else -> wrong++
            }
        }
        val heldout = File(TestData.resourceDir, "eval/heldout_$lang.txt").readLines(Charsets.UTF_8)
            .filter { w -> w.isNotBlank() && !corrector.isKnown(w) }.take(SAMPLES)
        val harmed = heldout.count { w -> corrector.correct(w, null).autoCorrection != null }
        val total = (fixed + wrong + missed).toDouble()
        return doubleArrayOf(100 * fixed / total, 100 * wrong / total, 100.0 * harmed / heldout.size)
    }

    private companion object {
        val LANGS = listOf("en", "ru", "he")
        const val SEED = 98
        const val SENTENCES = 150
        const val EVAL_SEED = 7
        const val SAMPLES = 3000
        val NAMES = mapOf(Arrangement.EVEN to "A even", Arrangement.ROWS to "B rows", Arrangement.EVEN_WIDTH to "C even width")
        val KEY_SLIPS = setOf(
            TypingSimulator.Slip.Kind.SUBSTITUTED, TypingSimulator.Slip.Kind.SPACE_FOR_LETTER,
            TypingSimulator.Slip.Kind.LETTER_FOR_SPACE, TypingSimulator.Slip.Kind.OFF,
        )
    }
}
