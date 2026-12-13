package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A missed space with a slip in one of the two words (#293), and an unknown word replaced only by
 * a candidate that leads keeping it clearly (#384).
 */
class SplitCorrectionTest {

    private val ru = TestData.corrector("ru")
    private val en = TestData.corrector("en")
    private val he = TestData.corrector("he")

    private fun assertAuto(c: Corrector, expected: String?, typed: String, previous: String? = null) {
        val r = c.correct(typed, previous)
        assertEquals("$previous $typed: $r", expected, r.autoCorrection)
    }

    @Test
    fun `a missed space and one slip in one of the words are both put right`() {
        assertAuto(ru, "Это эльфы", "Жтоэльфы", BigramModel.START) // ж for э
        assertAuto(ru, "Для телефона", "Длятелефога", BigramModel.START) // г for н
        assertAuto(ru, "сюда быстрый", "сюдабысьрый", "поставь") // ь for т
        assertAuto(en, "of the", "ofthw")
        assertAuto(en, "hello world", "hellloworld") // a key pressed twice
        assertAuto(en, "hello world", "hellowrold") // two letters swapped
        assertAuto(he, "תודה רבה", "תודנרבה") // נ for ה
    }

    @Test
    fun `a split with a slip is offered behind a doubtful split (#397)`() {
        // "реди для" (м typed for the space) has a very rare half: it is only offered, and the
        // split with the slip ("д" for "ж") comes right after it instead of nothing.
        val r = ru.correct("редимдля")
        assertEquals(r.toString(), listOf("реди для", "режим для"), r.suggestions.take(2).map { it.text })
        assertNull(r.toString(), r.autoCorrection)
    }

    @Test
    fun `a split with a rare half and no pair evidence is offered, not made (#397)`() {
        // "лесные" is below one in a million and the pair is not in the pair data.
        val r = ru.correct("лесныедители")
        assertEquals(r.toString(), "лесные жители", r.suggestions.first().text)
        assertNull(r.toString(), r.autoCorrection)
    }

    @Test
    fun `a word one slip away is not turned into a split`() {
        assertAuto(en, "hello", "hrllo")
        assertAuto(en, "about", "abour")
        assertAuto(ru, "привет", "привкт")
        assertAuto(ru, "сегодня", "сегодгя")
        assertAuto(he, "תודה", "תודנ")
    }

    @Test
    fun `a long unknown word is not broken into a word and a word with a slip`() {
        assertAuto(ru, null, "чернорабочим") // not "верно рабочим"
        assertAuto(he, null, "אנימטור") // not "אני מטורף" or "אני מכור"
    }

    @Test
    fun `an unknown word barely behind a correction stays as typed (#384)`() {
        // "виппер" leads keeping "виспер" by 0.33, short of [Corrector.Config.unknownWordLead].
        val r = ru.correct("виспер")
        assertEquals(r.toString(), "виппер", r.suggestions.first().text)
        assertNull(r.toString(), r.autoCorrection)
    }

    @Test
    fun `a long unknown word whose tail is a short dictionary word stays as typed (#384)`() {
        // "березово" + "му": the split scores just under the word as typed. However bold the
        // setting, it is only offered.
        val lexicon = Lexicon.build(mapOf("березово" to 1L, "му" to 1L, "а" to 113000L))
        val c = Corrector(lexicon, TestData.geometry("ru"))
        c.strength = 1.5
        val r = c.correct("березовому")
        val split = r.suggestions.first { it.kind == Corrector.Kind.SPLIT }
        assertTrue(r.toString(), !r.typedIsKnown && split.score < r.typedScore)
        assertNull(r.toString(), r.autoCorrection)
    }

    @Test
    fun `an unknown word is replaced only by a clear lead (#384)`() {
        // "виспер" -> "виппер" led keeping the word by 0.12, and replaced it.
        val lexicon = Lexicon.build(mapOf("виппер" to 1L, "а" to 1000000L))
        val geometry = TestData.geometry("ru")
        val typed = "виспер"
        val model = CharModel.train(lexicon.words())
        val candidate = Corrector(lexicon, geometry).correct(typed).suggestions.first()
        // The out-of-dictionary prior that puts the typed word 0.12 under the correction.
        val config = Corrector.Config(oovLogPrior = candidate.score - 0.12 - model.logProb(typed))
        val c = Corrector(lexicon, geometry, config, model)
        val r = c.correct(typed)
        assertEquals("виппер", r.suggestions.first().text)
        assertEquals(0.12, r.suggestions.first().score - r.typedScore, 0.001)
        assertNull(r.toString(), r.autoCorrection)
        // A clear lead still replaces it.
        val clear = Corrector(lexicon, geometry, config.copy(oovLogPrior = config.oovLogPrior - 3.0), model)
        assertEquals("виппер", clear.correct(typed).autoCorrection)
    }
}
