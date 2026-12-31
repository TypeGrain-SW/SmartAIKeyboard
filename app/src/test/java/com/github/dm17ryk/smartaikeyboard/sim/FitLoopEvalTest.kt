package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.sim.TypingSimulator.Slip.Kind
import java.util.Locale
import kotlin.random.Random
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Not a gate (#1132): the fit's own check. The fitted typist types, what it does is written down as Debug mode logs
 * it, and the log is fitted again: the second fit should find the typist it came from. `FIT_LOOP=<number of seeds>`.
 *
 * It is logged in two ways: as if every wrong word had been put right in the end, and as if only the words that the
 * keyboard corrects had been. A real log lies between: its typist mends some words by hand and leaves others.
 */
class FitLoopEvalTest {

    @Test
    fun `a typist fitted to its own typing (opt in)`() {
        val seeds = System.getenv("FIT_LOOP")?.toIntOrNull()
        assumeTrue("set FIT_LOOP to a number of seeds", seeds != null)
        val m = SimTypists.model
        println("LOOP the real logs: " + rates(m))
        val lang = SimLanguage.load("ru")
        for (mendAll in listOf(false, true)) {
            val events = ArrayList<Map<String, Any?>>()
            var letters = 0; var wrongKeys = 0; var words = 0; var wrongWords = 0; var t = 1_796_000_000_000L
            val toward = HashMap<String, Int>()
            for (seed in 1..seeds!!) {
                val keyboard = lang.keyboard()
                val typist = FittedTypist(keyboard, m, Random(seed), "ru")
                for (sentence in lang.sentences.take(SENTENCES)) {
                    val typed = TypingSimulator.type(sentence, keyboard, typist)
                    letters += sentence.count { keyboard.center(it) != null }
                    for (s in typed.slips) if (s.kind == Kind.SUBSTITUTED) {
                        wrongKeys++
                        val (x0, y0) = keyboard.center(s.intended)!!
                        val (x1, y1) = keyboard.center(s.got.single())!!
                        toward.merge(Moves.sector(x1 - x0, y1 - y0), 1, Int::plus)
                    }
                    for (s in typed.strokes) {
                        t += 250
                        when (s) {
                            is Stroke.Letter -> s.touch?.let { events += mapOf("e" to "key", "k" to s.text.lowercase(), "mode" to "ALPHA", "dx" to it.dx.toDouble(), "dy" to it.dy.toDouble(), "hold" to 80.0, "t" to t.toDouble()) }
                            Stroke.Space -> events += mapOf("e" to "key", "k" to "SPACE", "mode" to "ALPHA", "t" to t.toDouble())
                            else -> Unit
                        }
                    }
                    val meant = TypingSimulator.words(sentence)
                    val raw = TypingSimulator.align(meant, TypingSimulator.words(TypingSimulator.replay(typed.strokes, lang.corrector, false).text))
                    val fixed = if (mendAll) meant else
                        TypingSimulator.align(meant, TypingSimulator.words(TypingSimulator.replay(typed.strokes, lang.corrector, true).text))
                    meant.forEachIndexed { i, w ->
                        words++
                        val before = raw[i] ?: return@forEachIndexed
                        if (before != w) wrongWords++
                        val kept = fixed[i] ?: before
                        events += mapOf("e" to "word", "typed" to bare(before), "committed" to bare(kept), "corrected" to (before != kept), "t" to t.toDouble())
                    }
                    events += mapOf("e" to "text", "t" to t.toDouble())
                }
            }
            println("LOOP typed, ${if (mendAll) "every wrong word mended" else "only the keyboard's corrections"}: %d letters, wrong keys %.4f a letter, wrong words %.1f%% of %d, toward %s".format(
                Locale.ROOT, letters, wrongKeys.toDouble() / letters, 100.0 * wrongWords / words, words, toward.toSortedMap()))
            val slips = SlipFit(mapOf("ru" to lang.keyboard())).fit(listOf(events))
            val wrong = (slips.slips[SlipKind.NEIGHBOUR] ?: 0) + (slips.slips[SlipKind.OTHER_SUBSTITUTION] ?: 0)
            println("LOOP counted by the fit: wrong key %.4f a letter; of %d words %.1f%% had one slip, %.1f%% a space slip, %.1f%% more than one; toward %s".format(
                Locale.ROOT, wrong.toDouble() / slips.letters, slips.words, 100.0 * slips.slips.values.sum() / slips.words,
                100.0 * (slips.missedSpace + slips.letterForSpace + slips.spaceForLetter) / slips.words, 100.0 * slips.otherChanges / slips.words, slips.directions.toSortedMap()))
            // The touches are the same both times, and their fit is slow.
            if (!mendAll) continue
            val again = TypistFitter(mapOf("ru" to lang.keyboard())).fit(listOf(events))
            println("LOOP fitted again: " + rates(again))
            for ((k, o) in again.rows) println("LOOP   row %-7s mean %.3f, %.3f sd %.3f, %.3f; was %.3f, %.3f sd %.3f, %.3f".format(
                Locale.ROOT, k, o.mx, o.my, o.sx, o.sy, m.rows.getValue(k).mx, m.rows.getValue(k).my, m.rows.getValue(k).sx, m.rows.getValue(k).sy))
        }
        // What the fitted touches alone say: a letter's share beyond the left and the right edge of its key.
        var n = 0; var left = 0.0; var right = 0.0
        for ((k, o) in m.keys) if (k.startsWith("ru:")) { n += o.n; left += o.n * KeyNormal.cdf((-0.5 - o.mx) / o.sx); right += o.n * (1 - KeyNormal.cdf((0.5 - o.mx) / o.sx)) }
        println("LOOP touches of the fit beyond the key: left %.4f, right %.4f a letter".format(Locale.ROOT, left / n, right / n))
    }

    private companion object { const val SENTENCES = 1500 }

    /** Without the marks round a word, as the word events have it. */
    private fun bare(w: String) = w.trim { !it.isLetter() }

    private fun rates(m: TypistModel): String {
        fun r(k: SlipKind) = m.slips.getValue(k).let { it.count.toDouble() / it.of }
        val words = (m.source["words"] as Number).toInt()
        val several = (m.source["multiEditChanges"] as Number).toInt()
        val space = m.missedSpace.count + m.letterForSpace.count + m.spaceForLetter.count
        val single = m.slips.values.sumOf { it.count }
        return "wrong key %.4f a letter (neighbour %.4f), lost %.4f; of %d words %.1f%% had one slip, %.1f%% a space slip, %.1f%% more than one; toward %s; mean x %.3f sd x %.3f".format(
            Locale.ROOT, r(SlipKind.NEIGHBOUR) + r(SlipKind.OTHER_SUBSTITUTION), r(SlipKind.NEIGHBOUR), r(SlipKind.OMISSION),
            words, 100.0 * single / words, 100.0 * space / words, 100.0 * several / words, m.substitutionDirections.toSortedMap(), m.global.mx, m.global.sx)
    }
}
