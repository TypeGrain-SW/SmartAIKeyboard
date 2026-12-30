package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.LetterPlaces
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.ProperNouns
import com.github.dm17ryk.smartaikeyboard.engine.ScriptNormalizer
import com.github.dm17ryk.smartaikeyboard.engine.SharedLetters
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Turkish
import com.github.dm17ryk.smartaikeyboard.engine.WordLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two languages typed on one page (#980): English as shipped, and "es", a small made-up list on the English page. Wired as
 * the keyboard wires the session; with [Keyboard.both] off only the page's own corrector answers, as before.
 */
class SharedLettersSessionTest {
    private class Editor : TextTarget {
        val text = StringBuilder()
        private var composingStart = -1
        override fun setComposing(text: CharSequence) {
            clear()
            composingStart = if (text.isEmpty()) -1 else this.text.length
            this.text.append(text)
        }
        override fun commit(text: CharSequence) { clear(); this.text.append(text) }
        override fun finishComposing() { composingStart = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.takeLast(count)
        override fun textAfter(count: Int): CharSequence = ""
        override fun composeBefore(count: Int, text: CharSequence) {
            composingStart = maxOf(0, this.text.length - count)
            setComposing(text)
        }
        private fun clear() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
    }

    private val english = TestData.corrector("en", withAbbreviations = true).also { it.personal = PersonalModel("en") }
    private val spanish = spanish(WORDS)

    private fun spanish(words: List<String>) = Languages.buildCorrector(
        TestData.source("en").rules, Lexicon.build(words.withIndex().associate { (i, w) -> w to 9_000L - i * 100 }), TestData.letterRows("en"), true,
    ).also { it.personal = PersonalModel("es") }

    private inner class Keyboard(var both: Boolean = true, var loading: Boolean = false, private val second: Corrector = spanish, private val fits: ((Char) -> Boolean)? = null) {
        val editor = Editor()
        val words = ArrayList<Map<String, Any?>>()
        val learner = FinalEditLearner { corrector() }
        val session = AutocorrectSession(editor) { corrector() }.apply {
            script = ScriptNormalizer.mainScript(TestData.letterRows("en").flatten())
            languages = { corrector()?.let { WordLanguage(page("en", english), listOf(page("es", spanish)), it::logProbOf) } }
            shared = { corrector()?.takeIf { both }?.let { SharedLetters(listOf(SharedLetters.Part("en", it), SharedLetters.Part("es", second, ownPage = fits != null, fits ?: { true }))) } }
            correctorOf = { if (it == "es") spanish else corrector() }
            trace = { event, fields -> if (event == "word") words += fields.toMap() }
            onCommitted = learner::onCommitted
            onUndone = { restored, word, after -> learner.onUndone(restored, word, after) }
            learner.languageOf = ::languageOf
            learner.correctorOf = { if (it == "es") spanish else corrector() }
        }

        private fun corrector(): Corrector? = english.takeIf { !loading }

        private fun page(lang: String, c: Corrector) = WordLanguage.Page(
            lang, LetterPlaces.of(lang, TestData.letterRows("en")), holds = { c.logProbOf(it) != null }, taught = c::isOwnWord,
        )

        fun type(text: String) = apply { for (c in text) if (c == ' ') session.onSpace() else session.onLetter(c.toString()) }

        /** The words the strip has in the middle for the word being typed: what Space puts in. */
        fun onSpace(): String? = session.reading(session.wordBefore())!!.correct(session.currentWord, session.currentTouches()).result.let(session::correctionOnSpace)

        override fun toString() = editor.text.toString()
    }

    @Test
    fun `Spanish and English words on one page are both right`() {
        val text = "the lluvia is muy bonita today "
        assertEquals(text, Keyboard().type(text).toString())
        assertNotEquals("before: a Spanish word became an English one", text, Keyboard(both = false).type(text).toString())
    }

    @Test
    fun `a slip is put right in its own language, and Space does what the strip shows`() {
        val k = Keyboard().type("la lluvia muy bonota")
        assertEquals("bonita", k.onSpace())
        assertEquals("la lluvia muy bonita ", k.type(" ").toString())
        assertEquals("la lluvia muy bonita the ", k.type("teh ").toString())
    }

    @Test
    fun `a name of the other language in an identifier keeps its letters on a Turkish page`() {
        val turkish = Turkish.corrector()
        val iceland = Languages.buildCorrector(
            TestData.source("en").rules, Lexicon.build(mapOf("iceland" to 9_000L, "the" to 9_000L)), TestData.letterRows("en"), true,
            properNouns = ProperNouns.load("Iceland\n".reader().buffered()),
        )
        val editor = Editor()
        val session = AutocorrectSession(editor) { turkish }.apply {
            script = ScriptNormalizer.mainScript(TestData.letterRows("en").flatten())
            shared = { SharedLetters(listOf(SharedLetters.Part("tr", turkish), SharedLetters.Part("en", iceland))) }
        }
        for (c in "user") session.onLetter(c.toString())
        session.onSeparator("_")
        for (c in "icelamd") session.onLetter(c.toString())
        session.onSpace()
        assertEquals("user_iceland ", editor.text.toString())
    }

    @Test
    fun `words of the other language are not joined into one of this`() {
        assertEquals("muy a ver ", Keyboard().type("muy a ver ").toString())
        assertEquals("the same halves of an English word still are", "about ", Keyboard().type("ab out ").toString())
    }

    @Test
    fun `nor when one of the languages was let go between the two`() {
        assertEquals("about ", Keyboard(both = false).type("ab out ").toString())
        val gone = Keyboard(second = spanish(WORDS + "ab")).type("muy ab ")
        gone.both = false
        assertEquals("muy ab out ", gone.type("out ").toString())

    }

    @Test
    fun `halves are not joined into a word the page cannot write`() {
        val words = WORDS + "lluvioza"
        assertEquals("casa muy lluvioza ", Keyboard(second = spanish(words), fits = { true }).type("casa muy lluvi oza ").toString())
        // As if the page had no z, typed there from elsewhere: the letters typed are always allowed, others are not.
        val slip = Keyboard(second = spanish(words), fits = { it != 'z' }).type("casa muy lluvi osa ")
        assertTrue("$slip", 'z' !in slip.toString())
    }

    @Test
    fun `a short form of either language stays at its period`() {
        assertTrue(english.keepsAtPeriod("vol", false))
        val k = Keyboard(second = spanish(WORDS + "col")).type("casa muy vol")
        k.session.onSeparator(".")
        assertEquals("casa muy vol.", k.toString())
    }

    @Test
    fun `a finished word leaves no language held`() {
        val k = Keyboard().type("la lluvia muy bonota ")
        val held = AutocorrectSession::class.java.getDeclaredField("leading").apply { isAccessible = true }
        assertEquals(null, held.get(k.session))
    }

    @Test
    fun `Undo puts the word back, and the correction counts in its own language`() {
        val k = Keyboard().type("la lluvia bonota ")
        k.session.onBackspace { k.editor.deleteBefore(1) }
        assertEquals("la lluvia bonota", k.toString())
        val kept = Keyboard().type("la lluvia bonota ")
        kept.learner.finish(kept.toString())
        assertEquals(1.0, spanish.personal!!.wordCount("bonita"), 0.0)
        assertEquals(0.0, english.personal!!.wordCount("bonita"), 0.0)
    }

    @Test
    fun `an undone correction makes the language that made it gentler, not that of the page`() {
        val (page, own) = english.personal!!.boldness to spanish.personal!!.boldness
        val k = Keyboard().type("la lluvia bonota ")
        assertEquals("la lluvia bonita ", k.toString())
        // Memory ran low meanwhile: the language is no longer kept ready.
        k.learner.correctorOf = { null }
        k.learner.onUndone("bonota")
        assertEquals(page, english.personal!!.boldness, 0.0)
        assertTrue("${spanish.personal!!.boldness}", spanish.personal!!.boldness < own)
    }

    @Test
    fun `words finished while the page's dictionary loads are read in both languages too`() {
        val k = Keyboard(loading = true).type("la lluvia muy bonota ")
        assertEquals("la lluvia muy bonota ", k.toString())
        k.loading = false
        k.session.onCorrectorReady()
        assertEquals("la lluvia muy bonita ", k.toString())
    }

    private companion object {
        val WORDS = listOf("la", "a", "muy", "ver", "bonita", "lluvia", "casa", "cuchara", "pregunta")
    }
}
