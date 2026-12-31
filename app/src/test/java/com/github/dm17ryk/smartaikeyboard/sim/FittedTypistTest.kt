package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.sim.TypingSimulator.Slip.Kind
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fitted typist of #250 on hand-made models, and the languages the simulator types. */
class FittedTypistTest {

    private val en = SimKeyboard(TestData.letterRows("en"), TestData.shiftKey("en"))

    /** A model with one offset for every key and no slips at all. */
    private fun model(mx: Double, my: Double, sd: Double, slips: Map<SlipKind, Double> = emptyMap()): TypistModel {
        val none = Rate(0, 0, 0.0, false)
        return TypistModel(
            source = emptyMap(), keyHeight = 1.58,
            global = Offset(100, mx, my, sd, sd, 0.0), rows = emptyMap(), groups = emptyMap(), keys = emptyMap(),
            moves = emptyMap(), residual = Offset(100, 0.0, 0.0, sd, sd, 0.0), overshoot = 0.0,
            hold = emptyMap(), interval = emptyMap(), lost = emptyList(), lostGapRatio = null,
            slips = SlipKind.entries.associateWith { Rate(0, 0, slips[it] ?: 0.0, false) },
            substitutionDirections = emptyMap(),
            letterForSpace = none, spaceForLetter = none, missedSpace = none, gapPresses = none,
        )
    }

    private fun typed(m: TypistModel, sentence: String, seed: Int = 1): String {
        val strokes = TypingSimulator.strokes(sentence, en, FittedTypist(en, m, Random(seed), "en"))
        return strokes.joinToString("") {
            when (it) {
                is Stroke.Letter -> it.text
                Stroke.Space -> " "
                is Stroke.Mark -> it.text
                is Stroke.Page -> ""
            }
        }.trim()
    }

    @Test
    fun `a typist with no spread and no slips types every letter right`() {
        assertEquals("Hello world again", typed(model(0.2, 0.1, 0.001), "Hello world again"))
    }

    @Test
    fun `presses count every aimed letter and space but not what is typed exactly`() {
        val typist = FittedTypist(en, model(0.0, 0.0, 0.001), Random(1), "en")
        // 4 + 3 + 2 letters and 2 spaces; the digits and the dot are off the layout, the final space is not aimed.
        assertEquals(11, TypingSimulator.type("abcd efg h1i.", en, typist).presses)
    }

    @Test
    fun `slips per press include the slips and presses of spaces between words`() {
        val m = model(0.0, 0.0, 0.001).copy(missedSpace = Rate(1, 1, 1.0, true))
        val lang = SimLanguage.load("en")
        val t = SimRun.run(lang, 1, 3) { kb, rnd -> FittedTypist(kb, m, rnd, "en") }
        val spaces = lang.sentences.take(3).sumOf { s -> s.count { it == ' ' } }
        assertEquals(spaces, t.slips[TypingSimulator.Slip.Kind.MISSED_SPACE])
        assertEquals(lang.sentences.take(3).sumOf { s -> s.count { it == ' ' || en.center(it) != null } }, t.presses)
    }

    /** A typist that presses as told: [touches] for some aimed keys (others at their centre), [swaps] of runs. */
    private class Scripted(val kb: SimKeyboard, val touches: Map<Char, Touches>, val swaps: Map<String, String>) : SimTypist {
        override val name = "scripted"
        override fun pressKey(ch: Char) = touches[ch] ?: Touches(kb.center(ch))
        override fun pressSpace() = Touches(kb.space)
        override fun order(run: String) = swaps[run] ?: run
    }

    /** [text] typed with [touches] and [swaps] registers as [typed], with [slips]. */
    private class Press(
        val text: String, val typed: String, val slips: List<TypingSimulator.Slip.Kind>,
        val touches: Map<Char, Touches> = emptyMap(), val swaps: Map<String, String> = emptyMap(),
    )

    @Test
    fun `each press gives the slips its touches show`() {
        fun at(c: Char) = en.center(c)!!
        val rows = listOf(
            // An extra neighbour touch before or after the aimed one: one extra press, no substitution.
            Press("a", "sa", listOf(Kind.EXTRA), mapOf('a' to Touches(at('a'), before = listOf(at('s'))))),
            Press("a", "as", listOf(Kind.EXTRA), mapOf('a' to Touches(at('a'), after = listOf(at('s'))))),
            Press("a", "s", listOf(Kind.SUBSTITUTED), mapOf('a' to Touches(at('s')))),
            Press("a", "aa", listOf(Kind.DOUBLED), mapOf('a' to Touches(at('a'), after = listOf(at('a'))))),
            Press("ab", "b", listOf(Kind.LOST), mapOf('a' to Touches.LOST)),
            // A swap of two letters is one transposition, at its first letter.
            Press("all", "lal", listOf(Kind.TRANSPOSED), swaps = mapOf("all" to "lal")),
            Press("hello", "hlelo", listOf(Kind.TRANSPOSED), swaps = mapOf("hello" to "hlelo")),
        )
        for (r in rows) {
            val typed = TypingSimulator.type(r.text, en, Scripted(en, r.touches, r.swaps))
            val text = typed.strokes.joinToString("") {
                when (it) {
                    is Stroke.Letter -> it.text
                    Stroke.Space -> " "
                    is Stroke.Mark -> it.text
                    is Stroke.Page -> ""
                }
            }.trim()
            assertEquals(r.text, r.typed, text)
            assertEquals(r.text, r.slips, typed.slips.map { it.kind })
        }
        assertEquals(listOf(0, 3), TypingSimulator.swapStarts("abcdef", "bacedf"))
    }

    @Test
    fun `a typist landing a key to the right types the next key`() {
        assertEquals("wert", typed(model(1.0, 0.0, 0.001), "qwer"))
    }

    @Test
    fun `swaps and doubled presses come at the fitted rates`() {
        assertEquals("ab", FittedTypist(en, model(0.0, 0.0, 0.001, mapOf(SlipKind.TRANSPOSITION to 0.0)), Random(1), "en").order("ab"))
        assertEquals("ba", FittedTypist(en, model(0.0, 0.0, 0.001, mapOf(SlipKind.TRANSPOSITION to 1.0)), Random(1), "en").order("ab"))
        val doubling = FittedTypist(en, model(0.0, 0.0, 0.001, mapOf(SlipKind.DOUBLING to 1.0)), Random(1), "en")
        assertEquals(2, doubling.pressKey('g').points.size)
    }

    private val sure = Rate(1, 1, 1.0, true)
    private val never = Rate(0, 1, 0.0, true)
    private val noPlaces = SpacePlaces(emptyMap(), emptyMap(), emptyMap(), emptyMap())

    @Test
    fun `a letter for the space comes from the fitted places on any layout (#1132)`() {
        val m = model(0.0, 0.0, 0.001).copy(letterForSpace = sure, spacePlaces = noPlaces.copy(letterForSpace = mapOf("left1:bottom" to 1000)))
        // The key one width left of the bar's middle, in the row above it.
        for ((code, key) in mapOf("en" to 'c', "ru" to 'м')) {
            val lang = SimLanguage.load(code)
            val typist = FittedTypist(lang.keyboard(), m, Random(1), code)
            val got = TypingSimulator.type(List(300) { "оo".filter { c -> lang.keyboard().center(c) != null } }.joinToString(" "), lang.keyboard(), typist)
                .slips.filter { it.kind == Kind.LETTER_FOR_SPACE }.groupingBy { it.got }.eachCount()
            assertEquals("$code: $got", key.toString(), got.maxBy { it.value }.key)
        }
    }

    @Test
    fun `a space is missed and one too many typed after the fitted rows only (#1132)`() {
        val places = noPlaces.copy(missedAfter = mapOf("top" to sure, "middle" to never), extraAfter = mapOf("bottom" to sure, "top" to never))
        assertEquals("teas", typed(model(0.0, 0.0, 0.001).copy(spacePlaces = places), "te as"))
        assertEquals("as te", typed(model(0.0, 0.0, 0.001).copy(spacePlaces = places), "as te"))
        assertEquals("ab a", typed(model(0.0, 0.0, 0.001).copy(spacePlaces = places), "aba"))
    }

    @Test
    fun `every kind of typist types on every shape, and a wide touch misses more (#1132)`() {
        for (code in listOf("en", "ru", "he")) for (shape in SimShape.entries) {
            val lang = SimLanguage.load(code)
            val keyboard = shape.keyboard(lang)
            for (c in keyboard.letters) assertEquals("$code ${shape.id}", c, (keyboard.hit(keyboard.center(c)!!.first, keyboard.center(c)!!.second) as SimKeyboard.Hit.Key).ch)
            assertEquals("$code ${shape.id}", SimKeyboard.Hit.Space, keyboard.hit(keyboard.space.first, keyboard.space.second))
            val slips = TypistKind.entries.associateWith { kind ->
                val typist = FittedTypist(keyboard, SimTypists.model, Random(1), code, kind)
                lang.sentences.take(300).sumOf { TypingSimulator.type(it, keyboard, typist).slips.size }
            }
            assertTrue("$code ${shape.id}: $slips", slips.getValue(TypistKind.EXACT) < slips.getValue(TypistKind.OWNER))
            assertTrue("$code ${shape.id}: $slips", slips.getValue(TypistKind.OLDER) > slips.getValue(TypistKind.OWNER))
        }
    }

    @Test
    fun `a key has neighbours beside it on every shape (#1132)`() {
        for (code in listOf("en", "ru", "he")) for (shape in SimShape.entries) {
            val lang = SimLanguage.load(code)
            val keyboard = shape.keyboard(lang)
            for (row in lang.letterRows.map { r -> r.mapNotNull { it.singleOrNull()?.lowercaseChar() } }) for ((a, b) in row.zipWithNext()) {
                assertTrue("$code ${shape.id}: $a and $b", b in keyboard.neighbours(a) && a in keyboard.neighbours(b))
            }
        }
    }

    @Test
    fun `the same seed types the same touches`() {
        val m = SimTypists.model
        val a = FittedTypist(en, m, Random(5), "en")
        val b = FittedTypist(en, m, Random(5), "en")
        val text = "the quick brown fox jumps over the lazy dog"
        assertEquals(TypingSimulator.type(text, en, a).strokes, TypingSimulator.type(text, en, b).strokes)
    }

    @Test
    fun `a layout the logs do not cover uses the offsets of the key's place on the keyboard`() {
        val m = SimTypists.model
        val slot = en.slot('q')!!
        val place = m.groups[TypistModel.groupName(slot)] ?: m.rows[TypistModel.rowName(slot)] ?: m.global
        assertEquals(place, m.offsetFor(null, 'q', slot))
        assertEquals(m.keys["en:q"] ?: place, m.offsetFor("en", 'q', slot))
    }

    @Test
    fun `every simulator language has sentences to type on its layout`() {
        for (code in SimLanguage.all()) {
            val lang = SimLanguage.load(code)
            val keyboard = lang.keyboard()
            assertTrue("$code: ${lang.sentences.size} sentences", lang.sentences.size >= MIN_SENTENCES)
            val letters = lang.sentences.sumOf { s -> s.count { keyboard.center(it) != null } }
            val all = lang.sentences.sumOf { s -> s.count { it.isLetter() } }
            assertTrue("$code: $letters of $all letters are on the layout", letters >= all * MIN_ON_LAYOUT)
        }
    }

    @Test
    fun `a test-only language builds a corrector that knows its common words`() {
        for (code in SimLanguage.testOnly()) {
            val lang = SimLanguage.load(code)
            val words = lang.sentences.flatMap { TypingSimulator.words(it.lowercase()) }.map { w -> w.trim { !it.isLetter() } }
            val known = words.count { lang.corrector.isKnown(it) }
            assertTrue("$code: $known of ${words.size} words known", known >= words.size * MIN_KNOWN)
        }
    }

    private companion object {
        const val MIN_SENTENCES = 100
        const val MIN_ON_LAYOUT = 0.95
        const val MIN_KNOWN = 0.8
    }
}
