package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.ime.AutocorrectSession
import com.github.dm17ryk.smartaikeyboard.ime.FinalEditLearner
import com.github.dm17ryk.smartaikeyboard.ime.TextTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    fun `the mark inside an abbreviation neither opens nor closes a quote`() {
        assertEquals("״צה״ל בא אל״", text(strokes("״צה״ל"), strokes("בא"), strokes("אל״")))
        assertEquals("צה״ל אמר שלך", text(strokes("צה״ל"), strokes("אמר"), strokes("של״")))
        assertEquals("״כן״ וגם שלך", text(strokes("״כן״"), strokes("וגם"), strokes("של״")))
        assertEquals("\"צה״ל בא אל״", text(listOf(Stroke.Mark("\"")) + strokes("צה״ל"), strokes("בא"), strokes("אל״")))
    }

    @Test
    fun `a quote longer than what is read keeps its closing mark`() {
        val long = List(50) { strokes("שלום") }
        val out = text(strokes("״שלום"), *long.toTypedArray(), strokes("אל״"))
        assertEquals("אל״", out.substringAfterLast(' '))
    }

    @Test
    fun `a withheld word is neither offered nor put in`() {
        val own = TestData.corrector("he").apply { blocked = BlockedWords.of(listOf("שלך")) }
        assertEquals(null, own.slippedMark("של״"))
        val result = own.correct("של״")
        assertEquals(null, result.autoCorrection)
        assertTrue("${result.suggestions}", result.suggestions.none { it.text == "שלך" })
    }

    @Test
    fun `with the gentle setting it is only offered`() {
        val own = TestData.corrector("he").apply { strength = -1.5 }
        val result = own.correct("של״")
        assertEquals(null, result.autoCorrection)
        assertEquals(listOf("שלך"), result.suggestions.map { it.text })
        assertEquals("של״", TypingSimulator.replay(strokes("של״"), own, true).text)
    }

    /** An editor with the cursor at the end. */
    private class Editor : TextTarget {
        val text = StringBuilder()
        private var composing = -1
        private fun clear() { if (composing >= 0) text.setLength(composing); composing = -1 }
        override fun setComposing(text: CharSequence) { clear(); composing = if (text.isEmpty()) -1 else this.text.length; this.text.append(text) }
        override fun commit(text: CharSequence) { clear(); this.text.append(text) }
        override fun finishComposing() { composing = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.substring(maxOf(0, text.length - count))
    }

    private val editor = Editor()
    private val session = AutocorrectSession(editor) { corrector }.apply { learningEnabled = false }

    private fun type(strokes: List<Stroke>) = strokes.forEach {
        when (it) {
            is Stroke.Letter -> session.onLetter(it.text, it.touch)
            Stroke.Space -> session.onSpace()
            is Stroke.Mark -> session.onSeparator(it.text)
            is Stroke.Page -> error("one page")
        }
    }

    /** What the strip highlights for [word], typed and not yet finished. */
    private fun onStrip(word: String) = session.correctionOnSpace(corrector.correct(word, session.contextWord(), session.currentTouches()))

    @Test
    fun `the strip highlights only what Space puts in`() {
        type(strokes("של״").dropLast(1))
        assertEquals("שלך", onStrip("של״"))
        type(listOf(Stroke.Space) + strokes("״אני") + strokes("אל״").dropLast(1))
        assertEquals("a quote is open", null, onStrip("אל״"))
    }

    @Test
    fun `the strip does not highlight a mark picked with the lens`() {
        type(listOf(Stroke.Letter("ש", Touch(0f, 0f)), Stroke.Letter("ל", Touch(0f, 0f)), Stroke.Letter("״", Touch(0f, 0f, picked = true))))
        assertEquals(null, onStrip("של״"))
    }

    @Test
    fun `a mend the user undid is neither highlighted nor made again`() {
        // The learner remembers what was undone, set up as the service sets it up.
        corrector.personal = PersonalModel("he")
        val learner = FinalEditLearner { corrector }
        session.learningEnabled = true
        session.onCommitted = { learner.onCommitted(it) }
        session.onUndone = { restored, learned, after -> learner.onUndone(restored, learned, after) }
        session.rejectedHere = learner::rejectedHere
        session.onTakenBack = learner::takenBack
        type(strokes("של״"))
        assertEquals("שלך ", editor.text.toString())
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("של״", editor.text.toString().trimEnd())
        type(listOf(Stroke.Space) + strokes("של״").dropLast(1))
        assertEquals(null, onStrip("של״"))
        type(listOf(Stroke.Space))
        assertEquals("של״", editor.text.toString().trim().substringAfterLast(' '))
    }

    @Test
    fun `punctuation follows the same rule, and a field without correction keeps the mark`() {
        type(strokes("״אני") + strokes("אל״").dropLast(1) + Stroke.Mark("."))
        assertEquals("״אני אל״.", editor.text.toString())
        session.correctionEnabled = false
        type(listOf(Stroke.Space) + strokes("של״"))
        assertEquals("של״", editor.text.toString().trim().substringAfterLast(' '))
    }

    @Test
    fun `in a mail address the mark stays`() {
        editor.text.append("dana@")
        type(strokes("של״"))
        assertEquals("dana@של״ ", editor.text.toString())
    }

    @Test
    fun `a quote opened after a prefix, a colon, a hyphen or a bracket keeps its closing mark`() {
        for (before in listOf("ב״ספר", "ה״חברים", "אמר:״אני", "ב-״ספר", "(״אני", "מנכ״לית", "״כן״ וגם ״אני", "״ -אני")) {
            for (end in listOf(Stroke.Space, Stroke.Mark("."))) {
                editor.text.setLength(0)
                editor.text.append("$before ")
                type(strokes("אל״").dropLast(1) + end)
                assertEquals(before, "אל״", editor.text.toString().removePrefix("$before ").dropLast(1))
            }
        }
    }

    @Test
    fun `a quote that was closed does not keep the next word from its mend`() {
        for (before in listOf("ב״ספר״", "אמר:״אני״,", "״כן״-", "ד״ר", "(״כן״)")) {
            editor.text.setLength(0)
            editor.text.append("$before ")
            type(strokes("של״"))
            assertEquals("$before שלך ", editor.text.toString())
        }
    }

    /** The learner, set up as the service sets it up, and the words the session told it of. */
    private fun withLearner(): Pair<FinalEditLearner, MutableList<String>> {
        corrector.personal = PersonalModel("he")
        val learner = FinalEditLearner { corrector }
        val told = ArrayList<String>()
        session.learningEnabled = true
        session.onCommitted = { told += it.typed; learner.onCommitted(it) }
        session.onUndone = { restored, learned, after -> learner.onUndone(restored, learned, after) }
        session.rejectedHere = learner::rejectedHere
        session.onTakenBack = learner::takenBack
        return learner to told
    }

    /** [count] messages of the word with its mark, each sent: the editor is then empty, and it is another field. */
    private fun sendThree(learner: FinalEditLearner) = repeat(3) {
        type(strokes("של״"))
        assertEquals("של״ ", editor.text.toString())
        learner.finish(editor.text.toString())
        editor.text.setLength(0)
        session.reset()
        learner.newField()
    }

    private fun leftAloneThenMended(leave: () -> Unit, mend: () -> Unit) {
        val (learner, told) = withLearner()
        leave()
        sendThree(learner)
        assertEquals("not journaled", emptyList<String>(), told)
        assertEquals(0.0, corrector.personal!!.wordCount("של״"), 0.0)
        assertTrue(corrector.personal!!.entries().none { "של״" in it.toString() })
        mend()
        type(strokes("של״"))
        assertEquals("שלך ", editor.text.toString())
    }

    @Test
    fun `left alone with the gentle setting, it is not learned`() = leftAloneThenMended({ corrector.strength = -1.5 }) { corrector.strength = 0.0 }

    @Test
    fun `left alone with automatic correction off, it is not learned`() = leftAloneThenMended({ session.autoCorrectEnabled = false }) { session.autoCorrectEnabled = true }

    @Test
    fun `left alone for any other reason, it is not learned`() {
        var rejected = false
        leftAloneThenMended({
            val learner = session.rejectedHere
            session.rejectedHere = { typed, fix -> rejected && typed == "של״" || learner(typed, fix) }
            rejected = true
        }) { rejected = false }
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
