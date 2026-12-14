package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Ignore
import org.junit.Test

/**
 * A missed space with a slip in one of the two words (#293, and in a frequent pair #414), and an
 * unknown word replaced only by a candidate that leads keeping it clearly (#384).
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
    fun `a split with a slip does not cut the lead a correction needs after another script (#293)`() {
        // "devastated but" and "pick voice" came close enough behind to keep the words as typed.
        val noContext = TestData.corrector("en", withContext = false)
        assertAuto(noContext, "devastated buy", "devastatedbuy", "про")
        assertAuto(noContext, "puck voice", "puckvoice", "про")
    }

    @Test
    fun `a frequent pair glued with a slip in a word of two letters is put right (#414)`() {
        // ь next to т: "тоесть" is in the misspellings table (#404), which already reaches this one.
        assertAuto(ru, "То есть", "Ьоесть", BigramModel.START)
        // The same from the pair data alone, with no table: p for o, ח for ל.
        assertAuto(en, "to the", "tpthe")
        assertAuto(en, "to the", "tpthe", BigramModel.START)
        assertAuto(he, "לא יודע", "חאיודע", BigramModel.START)
    }

    @Test
    fun `a far key in a frequent glued pair is offered first, not put in (#414)`() {
        // а for я is no neighbour key: "хотя бы" was not even offered, "охота бы" was.
        val r = ru.correct("хотабы", BigramModel.START)
        assertEquals(r.toString(), "хотя бы", r.suggestions.first().text)
        assertNull(r.toString(), r.autoCorrection)
    }

    @Ignore(
        "Open (#414): the far key and the split together cost 4.1, more than any correction of a " +
            "6-letter word may cost (Config.autoMaxCost 3.0), and \"хотя бы\" leads keeping the typed " +
            "word by 2.7 at the start of a sentence and 0.4 with no word before, far from the 7.5 a " +
            "far key needs on its own (Config.farSubLead). It is offered first instead.",
    )
    @Test
    fun `a far key in a frequent glued pair is put right (#414)`() {
        assertAuto(ru, "хотя бы", "хотабы", BigramModel.START)
    }

    @Ignore(
        "Open (#414): two missed spaces and a lost letter. At the start of a sentence \"в общем без\" " +
            "would score about -31.0 (log P -20.2, cost 3.6) and \"вообще без\" (a lost letter and one " +
            "missed space) scores -21.9: in the pair data \"в общем\" is followed by a comma, so " +
            "log P(без | общем) is -8.9. \"вобще\" is also a known misspelling of \"вообще\".",
    )
    @Test
    fun `two missed spaces in a frequent pair and a word are put back (#414)`() {
        assertAuto(ru, "в общем без", "вобщебез", BigramModel.START)
    }

    @Test
    fun `words near a frequent pair stay as typed (#414)`() {
        // A rare word with a far key from "по тебе" and "на той": offered at most, never put in.
        assertAuto(ru, null, "потехе", BigramModel.START)
        assertAuto(ru, null, "фатой", BigramModel.START)
        // Dictionary words one slip from a glued frequent pair ("то есть", "to the").
        assertAuto(ru, null, "поесть", BigramModel.START)
        assertAuto(ru, null, "тесть", BigramModel.START)
        assertAuto(en, null, "tithe")
    }

    @Ignore(
        "Open question (#384): \"виппер\" leads keeping \"виспер\" by 0.32 here (0.12 on the phone). " +
            "Every lead that keeps it costs fixed typos in the corrector eval ([Corrector.Config.unknownWordLead]).",
    )
    @Test
    fun `an unknown word barely behind a correction stays as typed (#384)`() {
        val r = ru.correct("виспер")
        assertEquals(r.toString(), "виппер", r.suggestions.first().text)
        assertNull(r.toString(), r.autoCorrection)
    }

    @Test
    fun `however bold the setting, an unknown word is replaced only by a candidate that beats it (#384)`() {
        // On Strong the bar was lowered under the typed word's own score: a candidate scoring
        // under the word as typed replaced it.
        val lexicon = Lexicon.build(mapOf("виппер" to 1L, "а" to 1000000L))
        val geometry = TestData.geometry("ru")
        val typed = "виспер"
        val model = CharModel.train(lexicon.words())
        val candidate = Corrector(lexicon, geometry).correct(typed).suggestions.first()
        // The out-of-dictionary prior that puts the typed word 0.12 above the correction.
        val config = Corrector.Config(oovLogPrior = candidate.score + 0.12 - model.logProb(typed))
        val strong = Corrector(lexicon, geometry, config, model).apply { strength = 1.5 }
        val r = strong.correct(typed)
        assertEquals("виппер", r.suggestions.first().text)
        assertEquals(-0.12, r.suggestions.first().score - r.typedScore, 0.001)
        assertNull(r.toString(), r.autoCorrection)
        // A correction that beats the typed word still replaces it.
        val ahead = Corrector(lexicon, geometry, config.copy(oovLogPrior = config.oovLogPrior - 0.5), model)
            .apply { strength = 1.5 }
        assertEquals("виппер", ahead.correct(typed).autoCorrection)
    }
}
