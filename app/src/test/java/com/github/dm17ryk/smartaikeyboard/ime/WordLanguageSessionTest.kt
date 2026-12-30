package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LetterPlaces
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.ScriptNormalizer
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.WordLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Messages in several languages in the typing session (#978): context, joins, the second look and Undo across a switch. */
class WordLanguageSessionTest {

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
        override fun toString() = text.toString()
    }

    /** A keyboard on the page of [page]; [aware]: it knows the languages that are on. */
    private inner class Keyboard(var page: String, private val aware: Boolean = true) {
        private val correctors = HashMap<String, Corrector>()
        fun corrector(lang: String) = correctors.getOrPut(lang) { TestData.corrector(lang) }
        val editor = Editor()
        /** The dictionary of the page is still loading: no corrector, and nothing tells the languages, as in the service. */
        var loading = false
        val session = AutocorrectSession(editor) { if (loading) null else corrector(page) }
        val words = ArrayList<Map<String, Any?>>()
        val rechecks = ArrayList<Map<String, Any?>>()
        val committed = ArrayList<CommittedWord>()
        val undone = ArrayList<Pair<String, Corrector?>>()

        init {
            session.script = scriptOf(page)
            session.languages = { if (aware && !loading) seenFrom(page, corrector(page)) else null }
            session.trace = { event, fields -> 
                if (event == "word") words += fields.toMap()
                if (event == "recheck") rechecks += fields.toMap()
            }
            session.onCommitted = { committed += it }
            session.onUndone = { restored, _, _ -> undone += restored to session.corrector() }
        }

        /** As LlmKeyboardService.switchLang does it. */
        fun switchTo(vararg langs: String) = apply {
            for (lang in langs) {
                session.languageSwitched(page, lang, ::corrector)
                page = lang
                session.script = scriptOf(lang)
            }
        }

        fun type(text: String) = apply {
            for (c in text) if (c == ' ') session.onSpace() else if (c.isLetter()) session.onLetter(c.toString()) else session.onSeparator(c.toString())
        }

        /** The dictionary came: the words that waited are checked. */
        fun loaded() = apply { loading = false; session.onCorrectorReady() }

        fun backspace() = apply { session.onBackspace { editor.deleteBefore(1) } }

        override fun toString() = editor.toString()
    }

    private fun scriptOf(lang: String) = ScriptNormalizer.mainScript(TestData.letterRows(lang).flatten())

    private val pages = listOf("en", "ru", "he").associateWith {
        WordLanguage.Page(it, LetterPlaces.of(it, TestData.letterRows(it)), lexicon = TestData.lexicon(it))
    }

    private fun seenFrom(page: String, corrector: Corrector) = WordLanguage(pages.getValue(page), (pages - page).values.toList(), corrector::logProbOf)

    // ------------------------------------------------------------------ context

    @Test
    fun `the context goes on with the last word of the same language`() {
        val before = Keyboard("ru").type("скинь мне ").switchTo("en").type("link ").switchTo("ru").type("н").session.wordBefore()
        assertEquals("link", before.word)
        assertEquals("мне", before.said)
        // Two words of the other language in between, and a third language on the way.
        val two = Keyboard("ru").type("сделай ").switchTo("he", "en").type("git push ").switchTo("ru").type("и")
        assertEquals("сделай", two.session.wordBefore().said)
    }

    @Test
    fun `a new sentence, a comma and a word of the same language are read as always`() {
        fun before(russian: String, english: String) =
            Keyboard("ru").type(russian).switchTo("en").type(english).switchTo("ru").type("н").session.wordBefore()
        assertNull("no Russian word before", before("", "link ").said)
        assertNull("a sentence starts", before("мне ", "link. ").said)
        assertEquals(BigramModel.START, before("мне ", "link. ").word)
        assertNull("a comma ends the context", before("мне ", "link, ").said)
        val same = Keyboard("ru").type("скинь мне н").session.wordBefore()
        assertEquals("мне", same.word)
        assertNull(same.said)
        val unaware = Keyboard("ru", aware = false).type("мне ").switchTo("en").type("link ").switchTo("ru").type("н")
        assertNull("languages not known", unaware.session.wordBefore().said)
    }

    @Test
    fun `the corrector reads the word pairs after the last word of the language, the rest after the word before`() {
        val ru = TestData.corrector("ru")
        fun scores(r: Corrector.Result) = r.suggestions.associate { it.text to it.score }
        val after = scores(ru.correct("ня", "мне"))
        assertEquals(after, scores(ru.correct("ня", "link", said = "мне")))
        assertNotEquals("the pairs say something", after, scores(ru.correct("ня", "link")))
        // An English word after a Russian one keeps its own rule (#195), whatever English was said before.
        assertNull(TestData.corrector("en").correct("regex", "про", said = "the").autoCorrection)
    }

    @Test
    fun `the second look reads a word after the same word as the first`() {
        // "что я": the lead of "что" is the same whether an English word stands between it and "думает" or not (#495).
        val plain = Keyboard("ru").type("думает чт я ").rechecks.single()
        val mixed = Keyboard("ru").type("думает ").switchTo("en").type("link ").switchTo("ru").type("чт я ").rechecks.single()
        assertEquals("чт", mixed["typed"])
        assertEquals(plain["committed"], mixed["committed"])
        assertEquals(plain["lead"] as Double, mixed["lead"] as Double, 1e-9)
    }

    // ------------------------------------------------------------------ typed on the page left on the screen

    @Test
    fun `a Russian word typed on the English page is not made an English one, nor joined with the word before`() {
        val k = Keyboard("ru").type("мне ").switchTo("en").type("concert d ")
        assertEquals("мне concert d ", k.toString())
        assertEquals("otherLanguage", k.words.last()["why"])
        assertEquals("d", k.committed.last().typed)
        assertTrue("it teaches no English word", k.committed.last().shortForm)
        assertEquals("across a comma", "скинь мне link, yf ", Keyboard("ru").type("скинь мне ").switchTo("en").type("link, yf ").toString())
        assertEquals("скинь мне link yf ", Keyboard("ru").type("скинь мне ").switchTo("en").type("link yf ").toString())
    }

    @Test
    fun `the first word after a switch is meant on the page that was chosen`() {
        assertEquals("yf", Keyboard("ru").type("мне ").switchTo("en").type("link yf ").committed.last().typed)
        val chosen = Keyboard("ru").type("мне ").switchTo("en").type("yf ")
        assertNotEquals("otherLanguage", chosen.words.last()["why"])
        val unaware = Keyboard("ru", aware = false).type("мне ").switchTo("en").type("yf ").words.last()
        assertEquals("read as an English word", unaware["why"], chosen.words.last()["why"])
        // Only for that word: the next one is looked at again.
        assertEquals("otherLanguage", chosen.type("yf ").words.last()["why"])
        // A word picked from the strip is that first word too.
        val picked = Keyboard("ru").type("скинь мне ").switchTo("en").type("li")
        picked.session.pick("link")
        assertEquals("otherLanguage", picked.type("yf ").words.last()["why"])
    }

    @Test
    fun `the strip shows what Space does with it`() {
        val k = Keyboard("ru").type("мне ").switchTo("en").type("link yf")
        val before = k.session.wordBefore()
        assertNull(k.session.correctionOnSpace(k.corrector("en").correct("yf", before.word, said = before.said)))
    }

    @Test
    fun `without a word of the other language before, and in one language, nothing is different`() {
        for (text in listOf("my concert d ", "the lnik yf ", "teh concert ", "i wil go ")) {
            assertEquals(text, Keyboard("en", aware = false).type(text).toString(), Keyboard("en").type(text).toString())
        }
        for (text in listOf("превет как дила ", "пр ивет ", "скинь мн е ")) {
            assertEquals(text, Keyboard("ru", aware = false).type(text).toString(), Keyboard("ru").type(text).toString())
        }
    }

    // ------------------------------------------------------------------ while the dictionary loads (#1003)

    /** On the English page, its dictionary not there yet, after a Russian word. */
    private fun loadingEnglish() = Keyboard("ru").type("мне ").switchTo("en").apply { loading = true }

    @Test
    fun `a word of another language that waited is not checked, joined or learned as one of this page`() {
        val k = loadingEnglish().type("concert d ").loaded()
        assertEquals("мне concert d ", k.toString())
        assertEquals("otherLanguage", k.words.last()["why"])
        assertEquals(listOf("concert", "d"), k.committed.takeLast(2).map { it.typed })
        assertEquals("only the wrong one teaches nothing", listOf(false, true), k.committed.takeLast(2).map { it.shortForm })
        assertEquals("nor with the next word", "мне concert d is ", k.type("is ").toString())
        val chosen = loadingEnglish().type("yf ").loaded()
        assertNotEquals("the first word after the switch is meant here", "otherLanguage", chosen.words.last()["why"])
    }

    @Test
    fun `a word of another language finished after words that wait is left alone too`() {
        val k = loadingEnglish().type("link yf")
        k.loading = false
        assertEquals("мне link yf ", k.type(" ").toString())
        assertEquals("otherLanguage", k.words.first { it["typed"] == "yf" }["why"])
        assertEquals(listOf("link", "yf"), k.committed.takeLast(2).map { it.typed })
        assertTrue(k.committed.last().shortForm)
    }

    @Test
    fun `a word of another language that waited is not used up by a merge before it is checked`() {
        // The dictionary comes while the next word is typed: "d" (в) is no start of "doctor".
        fun typed(wait: Boolean) = Keyboard("ru").type("мне ").switchTo("en").apply {
            loading = wait
            type("concert d oct")
            loading = false
            type("or ")
        }
        val k = typed(wait = true)
        assertTrue(k.toString(), k.toString().startsWith("мне concert d "))
        assertEquals(typed(wait = false).toString(), k.toString())
        assertTrue(k.committed.single { it.typed == "d" }.shortForm)
    }

    @Test
    fun `a word that waited is read after the last word of its language, as on the spot`() {
        fun typed(wait: Boolean) = Keyboard("ru").type("скинь мне ").switchTo("en").type("link ").switchTo("ru").apply {
            loading = wait
            type("ня вот ")
            loaded()
        }.words.takeLast(2).map { it["typedScore"] to it["candidates"].toString() }
        assertEquals(typed(wait = false), typed(wait = true))
    }

    @Test
    fun `a word of another language left before the dictionary came is learned in none`() {
        val k = loadingEnglish()
        val en = k.corrector("en").also { it.personal = PersonalModel("en") }
        val learner = FinalEditLearner { k.session.corrector() }.apply {
            language = { "en" }
            loading = { k.loading }
            languagesFrom = { seenFrom("en", it) }
        }
        k.session.onCommitted = learner::onCommitted
        k.type("link yf ")
        k.session.reset()
        learner.finish(k.toString())
        k.loading = false
        learner.onLoaded("en", en)
        assertEquals(1.0, en.personal!!.wordCount("link"), 0.0)
        assertEquals(0.0, en.personal!!.wordCount("yf"), 0.0)
    }

    // ------------------------------------------------------------------ after a switch with no word open

    @Test
    fun `Backspace after a switch takes the fix back, in the word's own language`() {
        for (way in listOf(arrayOf("ru"), arrayOf("ru", "he"))) {
            val k = Keyboard("en").type("a fsr ")
            assertEquals("a far ", k.toString())
            k.switchTo(*way).backspace()
            assertEquals("a fsr", k.toString())
            k.type(" ")
            assertEquals("a fsr ", k.toString())
            assertEquals("the English corrector is asked to keep it", listOf("fsr" to k.corrector("en")), k.undone)
        }
    }

    @Test
    fun `a letter after the switch ends what could be taken back`() {
        val k = Keyboard("en").type("a fsr ").switchTo("ru").type("я ").backspace()
        assertTrue(k.toString(), k.toString().startsWith("a far "))
    }

    @Test
    fun `there and back without a word, the halves of a word are still joined`() {
        assertEquals("привет ", Keyboard("ru").type("пр ").switchTo("en", "ru").type("ивет ").toString())
    }

    @Test
    fun `words of two languages are never joined`() {
        assertEquals("по at ", Keyboard("ru").type("по ").switchTo("en").type("at ").toString())
        val back = Keyboard("ru").type("пр ").switchTo("en").type("link ").switchTo("ru").type("ивет ").toString()
        assertTrue(back, " link " in back && "привет" !in back)
    }
}
