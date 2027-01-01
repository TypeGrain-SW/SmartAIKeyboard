package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.LetterPlaces
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.ScriptNormalizer
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.WordLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A word is learned, counted and forgotten in the language it is written in (#979): across a switch of the letters, and
 * between two languages of one letter page. Wired as the keyboard and CorrectorRepository wire the session, the learner
 * and the saved words. "es" is a small made-up list on the English page, of words the English list lacks.
 */
class LearnOwnLanguageTest {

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

    /** One language as the repository keeps it: its corrector, its model and its saved words. */
    private class Kept(val lang: String) {
        val saved = LearnedWords()
        val model = PersonalModel(lang)
        val corrector: Corrector = (if (lang == "es") spanish() else TestData.corrector(lang)).also { c ->
            c.personal = model
            c.onWordLearned = { w, source, inUse -> saved.add(w, source, 1L, count = model.wordCount(w).toInt() + if (inUse) 1 else 0) }
            c.onWordUsed = { w -> saved.bump(w, 1L) }
            c.onWordForgotten = { w -> saved.remove(w, RemovedReason.FIXED, 1L) }
            c.mayLearn = { w -> !saved.isRemoved(w) }
        }
        val places = LetterPlaces.of(lang, rows(lang))

        /** What of [word] is stored here. */
        fun has(word: String) = Triple(model.wordCount(word), corrector.isOwnWord(word), saved.get(word) != null)

        private fun spanish() = Languages.buildCorrector(
            TestData.source("en").rules, Lexicon.build(listOf("lluvia", "cuchara", "pregunta").associateWith { 100L }), rows("es"), true,
        )
    }

    /** [ready]: the languages whose correctors are kept ready; with [marks] off nothing tells the languages, as before #979. */
    private class Keyboard(vararg on: String, private val ready: Set<String> = on.toSet(), private val marks: Boolean = true) {
        val kept = on.associateWith(::Kept)
        var page = on.first()
        val editor = Editor()
        val session = AutocorrectSession(editor) { corrector(page) }
        val learner = FinalEditLearner { session.corrector() }
        val why = ArrayList<Any?>()

        /** The languages whose dictionaries are still loading (#1003). */
        val loading = HashSet<String>()

        init {
            session.script = script(page)
            session.autoCorrectEnabled = false
            session.languages = { corrector(page)?.takeIf { marks }?.let { languagesOf(page, it) } }
            learner.language = { page }
            learner.loading = { it in loading }
            session.trace = { event, fields -> if (event == "word") why += fields.toMap()["why"] }
            session.onCommitted = learner::onCommitted
            session.onUndone = { restored, word, after -> learner.onUndone(restored, word, after) }
            session.rejectedHere = learner::rejectedHere
            if (marks) {
                session.correctorOf = ::corrector
                learner.languageOf = session::languageOf
                learner.correctorOf = ::corrector
                learner.languagesFrom = { c -> c.personal?.let { languagesOf(it.lang, c) } }
            }
        }

        fun corrector(lang: String): Corrector? = kept.getValue(lang).corrector.takeIf { lang in ready && lang !in loading }

        private fun languagesOf(lang: String, c: Corrector) = WordLanguage(seen(lang), (kept.keys - lang).map(::seen), c::logProbOf)

        /** The dictionary of [lang] came, as the service tells it. */
        fun loaded(lang: String) = apply {
            loading -= lang
            if (lang == page) session.onCorrectorReady()
            learner.onLoaded(lang, corrector(lang))
        }

        private fun seen(lang: String): WordLanguage.Page {
            val c = corrector(lang)
            return WordLanguage.Page(
                lang, kept.getValue(lang).places,
                holds = { c != null && (c.logProbOf(it) != null || !c.mayLearn(it)) }, taught = { c?.isOwnWord(it) == true },
            )
        }

        fun switchTo(lang: String) = apply {
            session.languageSwitched(page, lang, ::corrector)
            page = lang
            session.script = script(lang)
        }

        fun type(text: String) = apply { for (c in text) if (c == ' ') session.onSpace() else session.onLetter(c.toString()) }

        /** The message is sent. */
        fun send() {
            session.onEnter(splits = false) {} // the words that wait go to the learner first
            learner.finish(editor.text.toString())
            session.reset()
            learner.newField()
            editor.text.setLength(0)
        }

        operator fun get(lang: String) = kept.getValue(lang)
    }

    // ------------------------------------------------------------------ different letters

    @Test
    fun `an English word between Russian ones is learned in English only`() {
        fun write(k: Keyboard) = k.apply {
            repeat(3) { switchTo("ru").type("это ").switchTo("en").type("zorbix ").switchTo("ru").type("вот ").send() }
        }
        val k = write(Keyboard("ru", "en"))
        assertEquals(Triple(3.0, true, true), k["en"].has("zorbix"))
        assertEquals(NOTHING, k["ru"].has("zorbix"))
        assertEquals(3.0, k["ru"].model.wordCount("вот"), 0.0)
        assertEquals(0.0, k["en"].model.wordCount("вот"), 0.0)
        // Before: the message ended on the Russian letters, so the word was counted but never became the user's.
        assertEquals(Triple(3.0, false, false), write(Keyboard("ru", "en", marks = false))["en"].has("zorbix"))
    }

    @Test
    fun `a Hebrew word between English ones is learned in Hebrew only`() {
        val k = Keyboard("en", "he")
        repeat(3) { k.switchTo("en").type("the ").switchTo("he").type("זבלוקר ").switchTo("en").type("thing ").send() }
        assertEquals(Triple(3.0, true, true), k["he"].has("זבלוקר"))
        assertEquals(NOTHING, k["en"].has("זבלוקר"))
    }

    @Test
    fun `a word pair is learned with the last word of the same language`() {
        val k = Keyboard("ru", "en").type("скинь мне ").switchTo("en").type("link ").switchTo("ru").type("вот ").also { it.send() }
        assertEquals(1.0, k["ru"].model.pairCount("мне", "вот"), 0.0)
        assertEquals(0.0, k["ru"].model.pairCount("link", "вот"), 0.0)
    }

    // ------------------------------------------------------------------ the same letters

    @Test
    fun `two languages of one page keep their words apart`() {
        fun write(k: Keyboard) = k.apply {
            repeat(3) {
                type("lluvia zorbix ").send()
                type("hello blimpo ").send()
            }
        }
        val k = write(Keyboard("en", "es"))
        assertEquals(Triple(3.0, true, true), k["es"].has("zorbix"))
        assertEquals(NOTHING, k["en"].has("zorbix"))
        assertEquals(Triple(3.0, true, true), k["en"].has("blimpo"))
        assertEquals(NOTHING, k["es"].has("blimpo"))
        val before = write(Keyboard("en", "es", marks = false))
        assertEquals("before: all in the page's language", Triple(3.0, true, true), before["en"].has("zorbix"))
    }

    @Test
    fun `a word that is not clear, or whose language is not ready, is learned in the language of the keys`() {
        val k = Keyboard("en", "es")
        repeat(3) { k.type("zorbix ").send() }
        assertEquals(Triple(3.0, true, true), k["en"].has("zorbix"))
        assertEquals(NOTHING, k["es"].has("zorbix"))
        val notReady = Keyboard("en", "es", ready = setOf("en"))
        repeat(3) { notReady.type("lluvia zorbix ").send() }
        assertEquals(Triple(3.0, true, true), notReady["en"].has("zorbix"))
    }

    // ------------------------------------------------------------------ undo and forgetting

    @Test
    fun `an undo finds the word in its own language, and it is not corrected again`() {
        val k = Keyboard("en", "es")
        k.type("lluvia teh ").send() // kept once: an earlier message confirms it
        assertEquals(1.0, k["es"].model.wordCount("teh"), 0.0)
        k.type("cuchara ").session.autoCorrectEnabled = true // the made-up Spanish word itself stays as typed
        k.type("teh ")
        assertEquals("cuchara the ", k.editor.text.toString())
        k.session.onBackspace { k.editor.deleteBefore(1) }
        k.type(" ")
        assertEquals("cuchara teh ", k.editor.text.toString())
        k.send()
        assertTrue(k["es"].corrector.isOwnWord("teh"))
        assertEquals(NOTHING, k["en"].has("teh"))
        assertTrue("the correction was the English keyboard's", k["en"].model.boldness < 0)
        assertEquals(0.0, k["es"].model.boldness, 0.0)
        // In another message, with no Spanish word before it.
        k.type("teh ")
        assertEquals("teh ", k.editor.text.toString())
        assertEquals("otherLanguage", k.why.last())
        k.send()
        assertEquals(NOTHING, k["en"].has("teh"))
    }

    @Test
    fun `a word learned in its own language by an undo is forgotten there when the user fixes it after all`() {
        val k = Keyboard("en", "es")
        k.type("lluvia teh ").send()
        k.type("cuchara ").session.autoCorrectEnabled = true // the made-up Spanish word itself stays as typed
        k.type("teh ")
        k.session.onBackspace { k.editor.deleteBefore(1) }
        k.type(" ")
        k.learner.finish("cuchara tek ")
        assertFalse(k["es"].corrector.isOwnWord("teh"))
        assertEquals(NOTHING, k["en"].has("teh"))
    }

    @Test
    fun `a word deleted in its language comes back in none`() {
        val k = Keyboard("en", "es")
        repeat(3) { k.type("lluvia zorbix ").send() }
        // As the Learned words page does it.
        k["es"].saved.forget("zorbix", 2L)
        k["es"].model.forgetWord("zorbix")
        k["es"].corrector.onWordForgotten = {}
        k["es"].corrector.removeUserWord("zorbix")
        for (text in listOf("lluvia zorbix ", "hello zorbix ", "zorbix ")) repeat(3) { k.type(text).send() }
        assertEquals(NOTHING, k["es"].has("zorbix"))
        assertEquals(NOTHING, k["en"].has("zorbix"))
    }

    // ------------------------------------------------------------------ while the dictionary loads (#1003)

    @Test
    fun `a word that waited in the field is learned in its own language`() {
        val k = Keyboard("en", "es")
        repeat(3) {
            k.loading += "en"
            k.type("lluvia zorbix ").loaded("en").send()
        }
        assertEquals(Triple(3.0, true, true), k["es"].has("zorbix"))
        assertEquals(NOTHING, k["en"].has("zorbix"))
    }

    @Test
    fun `a word finished after one that waited keeps its own words before it`() {
        val k = Keyboard("en", "es")
        repeat(3) {
            k.loading += "en"
            k.type("hello lluvia zor")
            k.loading -= "en" // it came while the word was typed: the word is checked, and waits for those before it
            k.type("bix ").send()
        }
        assertEquals(Triple(3.0, true, true), k["es"].has("zorbix"))
        assertEquals(NOTHING, k["en"].has("zorbix"))
        assertEquals(3.0, k["en"].model.wordCount("hello"), 0.0)
    }

    @Test
    fun `a word left unfinished is learned by the words before it`() {
        for (loading in listOf(false, true)) {
            val k = Keyboard("en", "es")
            repeat(3) {
                if (loading) k.loading += "en"
                k.type("lluvia zorbix")
                k.session.reset() // the keyboard is hidden
                k.learner.finish(k.editor.text.toString())
                k.learner.newField()
                k.editor.text.setLength(0)
                if (loading) k.loaded("en")
            }
            assertEquals("loading $loading", Triple(3.0, true, true), k["es"].has("zorbix"))
            assertEquals("loading $loading", NOTHING, k["en"].has("zorbix"))
        }
    }

    @Test
    fun `a word of a message that ended before the dictionary came is learned in its own language`() {
        val k = Keyboard("ru", "en", "es").switchTo("en")
        repeat(3) {
            k.loading += "en"
            k.type("lluvia zorbix ").send()
            k.type("hello blimpo ").send()
            k.switchTo("ru").type("вот ").loaded("en").send() // the keys are in another language by now
            k.switchTo("en")
        }
        assertEquals(Triple(3.0, true, true), k["es"].has("zorbix"))
        assertEquals(NOTHING, k["en"].has("zorbix"))
        assertEquals(Triple(3.0, true, true), k["en"].has("blimpo"))
        assertEquals(NOTHING, k["es"].has("blimpo"))
        assertEquals(3.0, k["ru"].model.wordCount("вот"), 0.0)
    }

    @Test
    fun `a word taught in another language of the page is not corrected when it waited`() {
        val k = Keyboard("en", "es")
        k["es"].corrector.addUserWord("teh")
        k.session.autoCorrectEnabled = true
        k.loading += "en"
        assertEquals("teh ", k.type("teh ").loaded("en").editor.text.toString())
        assertEquals("otherLanguage", k.why.last())
    }

    @Test
    fun `a word taught in another language is no word cut short with a period (#1055)`() {
        for (loading in listOf(false, true)) for (sent in listOf(false, true)) {
            val k = Keyboard("en", "es")
            k["es"].corrector.addUserWord("ext")
            val before = k["es"].model.wordCount("ext")
            repeat(3) {
                if (loading) k.loading += "en"
                k.type("phone ext").session.onSeparator(".")
                k.type(" ")
                if (loading && !sent) k.loaded("en")
                k.send()
                if (loading && sent) k.loaded("en")
            }
            assertEquals("loading $loading, sent $sent", before + 3, k["es"].model.wordCount("ext"), 0.0)
        }
    }

    @Test
    fun `with one language nothing is different`() {
        fun run(marks: Boolean) = Keyboard("en", marks = marks).run {
            session.autoCorrectEnabled = true
            repeat(3) { type("teh zorbix hello ").send() }
            listOf("the", "teh", "zorbix", "hello").map { this["en"].has(it) }
        }
        assertEquals(run(marks = false), run(marks = true))
        assertNotEquals(NOTHING, run(marks = true)[2])
    }

    private companion object {
        val NOTHING = Triple(0.0, false, false)
        fun rows(lang: String) = TestData.letterRows(if (lang == "es") "en" else lang)
        fun script(lang: String) = ScriptNormalizer.mainScript(rows(lang).flatten())
    }
}
