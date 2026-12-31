package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import org.junit.Assert.assertEquals
import org.junit.Test

/** A gershayim hit for the final kaf beside it ("של״" for "שלך"), which was never checked for its mark (#1187). */
class HebrewMarkSlipTest {

    private val corrector = TestData.corrector("he", withNames = true)
    private val geometry = TestData.geometry("he")

    /** Each letter of [typed] hit in the middle of its key, the one at [at] [share] of the way to the key of [towards]. */
    private fun strokes(typed: String, at: Int = -1, towards: Char = ' ', share: Double = 0.0) = typed.mapIndexed { i, c ->
        var dx = 0.0
        var dy = 0.0
        if (i == at) {
            val (x, y) = geometry.center(c)!!
            val (tx, ty) = geometry.center(towards)!!
            dx = (tx - x) * share / geometry.keyWidth
            dy = (ty - y) * share / geometry.keyWidth
        }
        Stroke.Letter(c.toString(), Touch(dx.toFloat(), dy.toFloat()))
    } + Stroke.Space

    private fun text(vararg words: List<Stroke>) = TypingSimulator.replay(words.toList().flatten(), corrector, true).text

    @Test
    fun `a gershayim typed for the final kaf beside it is mended`() {
        for (meant in listOf("שלך", "לך", "כך", "אותך", "עליך", "צריך")) assertEquals(meant, text(strokes(meant.dropLast(1) + "״")))
    }

    @Test
    fun `a gershayim that closes a quote stays`() {
        assertEquals("״אני אל״", text(strokes("״אני"), strokes("אל״")))
        assertEquals("\"אני אל״", text(listOf(Stroke.Mark("\"")) + strokes("אני"), strokes("אל״")))
        assertEquals("״של״", text(strokes("״של״")))
    }

    @Test
    fun `a gershayim after letters that make no word with a final kaf stays`() {
        assertEquals("גג״", text(strokes("גג״")))
        assertEquals("צה״ל", text(strokes("צה״ל")))
    }

    @Test
    fun `a word with a mark that the user added stays`() {
        val own = TestData.corrector("he").apply { addUserWord("של״", WordSource.UNDO) }
        assertEquals(null, own.slippedMark("של״"))
    }

    @Test
    fun `the user's own writing and fixes of the word with the mark count`() {
        fun with(learn: PersonalModel.() -> Unit) = TestData.corrector("he").also { it.personal = PersonalModel("he").apply(learn) }
        assertEquals("אלך", with {}.slippedMark("אל״"))
        assertEquals("the same fix by hand", "אלך", with { learnFix("אל״", "אלך") }.slippedMark("אל״"))
        assertEquals("another fix by hand", null, with { learnFix("אל״", "אל") }.slippedMark("אל״"))
        assertEquals("a word the user writes", null, with { learnWord(null, "אל״") }.slippedMark("אל״"))
    }

    @Test
    fun `a gershayim picked with the lens stays`() {
        val picked = listOf(Stroke.Letter("ש", Touch(0f, 0f)), Stroke.Letter("ל", Touch(0f, 0f)), Stroke.Letter("״", Touch(0f, 0f, picked = true)), Stroke.Space)
        assertEquals("של״", text(picked))
    }

    @Test
    fun `a word with its mark put right is not joined with the word before`() {
        assertEquals("וי הפוך", text(strokes("וי"), strokes("הפו״")))
    }
}
