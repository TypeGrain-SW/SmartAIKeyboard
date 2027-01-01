package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.sim.TypingSimulator.Slip
import com.github.dm17ryk.smartaikeyboard.sim.TypingSimulator.Slip.Kind
import java.io.File
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.random.Random
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Not a gate (#1132): which kinds of slips leave the most words wrong after correction, in each language alone, on the
 * phone upright. `SLIP_COST=<number of seeds>`; `SLIP_COST_FIT=<file>` types with another fit than the committed one.
 * A word with one slip counts under its kind, one with more under "two or more"; a slip at a space under "space", for
 * the words on both its sides.
 */
class SlipCostEvalTest {

    private class Cost {
        var wrong = 0; var after = 0; var asTyped = 0
        val words = HashMap<String, Int>()
    }

    @Test
    fun `what each kind of slip costs (opt in)`() {
        val seeds = System.getenv("SLIP_COST")?.toIntOrNull()
        assumeTrue("set SLIP_COST to a number of seeds", seeds != null)
        val fit = System.getenv("SLIP_COST_FIT")?.let { TypistModel.read(File(it)) } ?: SimTypists.model
        // The dictionaries are read one after another: their cache is not made for threads.
        val langs = TestData.shippedLanguages.sorted().map { code -> SimLanguage.load(code).also { it.corrector } }
        val pool = Executors.newFixedThreadPool(langs.size)
        try {
            pool.invokeAll(langs.map { lang -> Callable { count(lang, fit, 98 until 98 + seeds!!) } }).forEach { println(it.get()) }
        } finally { pool.shutdownNow() }
    }

    private fun count(lang: SimLanguage, fit: TypistModel, seeds: Iterable<Int>): String {
        val costs = HashMap<String, Cost>()
        var words = 0
        val keyboard = lang.keyboard()
        for (seed in seeds) {
            val typist = SimTypists.fitted(lang, fit = fit)(keyboard, Random(seed))
            for (sentence in lang.sentences) {
                val typed = TypingSimulator.type(sentence, keyboard, typist)
                val meant = TypingSimulator.words(sentence)
                val before = TypingSimulator.align(meant, TypingSimulator.words(TypingSimulator.replay(typed.strokes, lang.corrector, false).text))
                val after = TypingSimulator.align(meant, TypingSimulator.words(TypingSimulator.replay(typed.strokes, lang.corrector, true).text))
                val slips = HashMap<Int, MutableList<Slip>>()
                for (s in typed.slips) {
                    slips.getOrPut(s.word) { ArrayList() } += s
                    if (s.intended == ' ') slips.getOrPut(s.word - 1) { ArrayList() } += s
                }
                meant.forEachIndexed { i, word ->
                    words++
                    if (before[i] == word && after[i] == word) return@forEachIndexed
                    val c = costs.getOrPut(if (before[i] == word) "typed right, changed" else kindOf(slips[i].orEmpty(), word, keyboard), ::Cost)
                    if (before[i] != word) c.wrong++
                    if (after[i] == word) return@forEachIndexed
                    c.after++
                    if (after[i] == before[i]) c.asTyped++
                    c.words.merge(word.trim { !it.isLetter() }.lowercase(), 1, Int::plus)
                }
            }
        }
        val all = costs.values.sumOf { it.after }
        return buildString {
            appendLine("COST ${lang.code}: $words words, wrong before %.1f%%, after %.1f%% ($all)".format(Locale.ROOT, 100.0 * costs.values.sumOf { it.wrong } / words, 100.0 * all / words))
            for ((kind, c) in costs.entries.sortedByDescending { it.value.after }) appendLine(
                "COST ${lang.code} | %s | wrong %d | still wrong %d | %.0f%% of all | left as typed %d | %s".format(
                    Locale.ROOT, kind, c.wrong, c.after, 100.0 * c.after / all, c.asTyped,
                    c.words.entries.sortedWith(compareBy({ -it.value }, { it.key })).take(8).joinToString(", ") { "${it.key} ${it.value}" }))
        }
    }

    private fun kindOf(slips: List<Slip>, word: String, keyboard: SimKeyboard): String {
        val length = if (word.count { it.isLetter() } <= SHORT) "short word" else "longer word"
        return when {
            slips.isEmpty() -> "no slip of its own"
            slips.any { it.intended == ' ' || " " in it.got } -> "space"
            slips.size > 1 -> if (slips.all { it.kind == Kind.SUBSTITUTED }) "two or more wrong keys" else "two or more slips, not all wrong keys"
            else -> slips.single().let { s ->
                when (s.kind) {
                    Kind.SUBSTITUTED -> if (s.got.single() in keyboard.neighbours(s.intended)) "wrong key beside, $length" else "wrong key further off"
                    Kind.LOST, Kind.OFF -> "lost press, $length"
                    Kind.DOUBLED, Kind.EXTRA -> "extra press"
                    Kind.TRANSPOSED -> "two swapped"
                    Kind.SPACE_FOR_LETTER, Kind.LETTER_FOR_SPACE, Kind.MISSED_SPACE -> "space"
                }
            }
        }
    }

    /** Letters of a short word: a slip leaves hardly anything to know it by. */
    private companion object { const val SHORT = 3 }
}