package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.sim.TypingSimulator.Slip.Kind
import java.util.Locale
import java.util.TreeMap
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Not a gate (#1132): the other language's words of the mixed messages, by the kind of slip each got, and how many
 * were mended: in the message, and the same presses again elsewhere ([Place]).
 * `MIXED_SLIPS=<number of seeds>` in the environment; the first three are the gate's.
 */
class MixedSlipsEvalTest {

    /** Where the presses of a word are typed again: what stands before it, typed exactly. */
    private enum class Place(val label: String) {
        ALONE("alone"),
        /** After a word of its own language. */
        OWN("after an own word"),
        /** After a word of the main language and the switch of the page, as in the message. */
        SWITCHED("after a main word"),
        /** The same, the keyboard not knowing of the other language (#978). */
        SWITCHED_BLIND("same, no guess"),
        /** After a word of the main language, a switch, and a word of its own language. */
        SECOND("second own word"),
    }

    private class Count {
        var words = 0; var mended = 0; var left = 0; var unknown = 0
        val at = IntArray(Place.entries.size)
        val examples = ArrayList<String>()
    }

    @Test
    fun `slips and mended words by kind (opt in)`() {
        val seeds = System.getenv("MIXED_SLIPS")?.toIntOrNull()
        assumeTrue("set MIXED_SLIPS to a number of seeds", seeds != null)
        for (pair in MixedPair.ALL) for (set in MixedMessages.SETS) {
            val messages = MixedMessages.load(set, pair)
            for ((name, fit) in listOf("old" to SimTypists.modelOf20261211, "new" to SimTypists.model)) {
                val counts = TreeMap<String, Count>()
                var typed = 0
                val lang = SimLanguage.load(pair.other)
                val keyboard = lang.keyboard()
                MixedRun.run(pair, messages, PageHabit.AT_ONCE, 977 until 977 + seeds!!, fit = fit) { w ->
                    if (w.word.lang != pair.other) return@run
                    typed++
                    if (w.before == w.word.text) return@run
                    val prefix = w.word.parts.size > 1
                    val mended = w.after == w.word.text
                    val again = if (prefix) emptyList() else Place.entries.filter { again(w.strokes, it, pair) == w.word.text }
                    for (key in listOf((if (prefix) "prefix, " else "") + kindOf(w.slips, keyboard), if (prefix) "~all, prefix" else "~all")) {
                        val c = counts.getOrPut(key, ::Count)
                        c.words++
                        if (mended) c.mended++ else if (w.after == w.before) c.left++
                        if (!lang.corrector.isKnown(w.word.parts.last().text.trim { !it.isLetter() }.lowercase())) c.unknown++
                        again.forEach { c.at[it.ordinal]++ }
                        if (!mended && (prefix || Place.ALONE in again)) c.examples += "${w.word.text}: ${w.before} > ${w.after}"
                    }
                }
                println("SLIPS $set ${pair.id}, $name fit: $typed words of ${pair.other}")
                for ((kind, c) in counts) println("SLIPS   %-26s wrong %4d | mended %4d | left as typed %4d | unknown word %3d | %s".format(
                    Locale.ROOT, kind, c.words, c.mended, c.left, c.unknown, Place.entries.joinToString(" | ") { "${it.label} ${c.at[it.ordinal]}" }))
                for (all in listOf("~all", "~all, prefix")) println("SLIPS   $all, not mended here: " + counts[all]?.examples.orEmpty().shuffled(kotlin.random.Random(1)).take(14).joinToString("; "))
            }
        }
    }

    /** What the presses [own] of one word give at [place]: a space hit among them stays, only the one that ends the word is typed anew. */
    private fun again(own: List<Stroke>, place: Place, pair: MixedPair): String {
        fun exact(text: String) = text.map { Stroke.Letter(it.toString(), null) } + Stroke.Space
        val main = listOf(Stroke.Page(pair.main)) + exact(if (pair.main == "ru") "это" else "זה") + Stroke.Page(pair.other)
        val before = when (place) {
            Place.ALONE -> emptyList()
            Place.OWN -> exact("my")
            Place.SWITCHED, Place.SWITCHED_BLIND -> main
            Place.SECOND -> main + exact("my")
        }
        val presses = own.filterNot { it is Stroke.Page }
        val strokes = before + (if (presses.lastOrNull() == Stroke.Space) presses.dropLast(1) else presses) + Stroke.Space
        return TypingSimulator.replay(
            strokes, pair.other, true, { if (place == Place.SWITCHED_BLIND) null else MixedLanguages.seenFrom(it, pair, SimLanguage.load(it).corrector) },
        ) { SimLanguage.load(it).corrector }.text.split(' ').drop(before.count { it == Stroke.Space }).joinToString(" ").trimEnd()
    }

    private fun kindOf(slips: List<TypingSimulator.Slip>, keyboard: SimKeyboard): String = when (slips.size) {
        0 -> "no slip of its own"
        1 -> slips.single().let { s ->
            when (s.kind) {
                Kind.SUBSTITUTED -> if (keyboard.center(s.intended) == null) "in the prefix" else if (s.got.single() in keyboard.neighbours(s.intended)) "neighbour" else "far"
                Kind.LOST, Kind.OFF -> "lost"
                Kind.DOUBLED, Kind.EXTRA -> if (" " in s.got) "space" else "extra"
                Kind.TRANSPOSED -> "swapped"
                Kind.SPACE_FOR_LETTER, Kind.LETTER_FOR_SPACE, Kind.MISSED_SPACE -> "space"
            }
        }
        else -> "two or more"
    }
}
