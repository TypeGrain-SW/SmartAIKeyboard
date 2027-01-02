package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LanguageRules
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.TouchPlace
import com.github.dm17ryk.smartaikeyboard.store.TypingCounts
import com.github.dm17ryk.smartaikeyboard.engine.WordMarks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is learned from words finished while the dictionary loads (#1003, #641): the session and the learner together. */
class LateLearningTest {

    private class Editor : TextTarget {
        private val text = StringBuilder()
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
        fun empty() { text.setLength(0); composingStart = -1 }
        override fun toString() = text.toString()
    }

    /** One field of a keyboard whose dictionary of [lang] is still loading until [ready]. */
    private class Phone(private val lang: String) {
        val dictionary: Corrector = TestData.corrector(lang, abbreviations = TestData.abbreviations(lang), withNames = true)
            .also { it.personal = PersonalModel(lang) }
        val model: PersonalModel get() = dictionary.personal!!
        var corrector: Corrector? = null
        val editor = Editor()
        val session = AutocorrectSession(editor) { corrector }
        val learner = FinalEditLearner { corrector }
        val committed = ArrayList<CommittedWord>()

        init {
            wire()
            session.onCommitted = { committed += it; learner.onCommitted(it) }
            session.onUndone = { restored, learned, after -> learner.onUndone(restored, learned, after) }
            session.rejectedHere = learner::rejectedHere
        }

        private fun wire() {
            learner.language = { lang }
            learner.loading = { corrector == null }
        }

        fun type(text: String) {
            for (ch in text) when {
                ch == ' ' -> session.onSpace()
                ch.isLetter() -> session.onLetter(ch.toString())
                else -> session.onSeparator(ch.toString())
            }
        }

        fun ready() {
            corrector = dictionary
            learner.onLoaded(lang, dictionary)
            session.onCorrectorReady()
        }

        /** The user moves the cursor away and back to the end. */
        fun moveAway() = session.onCursorMoved()

        fun uses(word: String): Double = model.wordCount(word)

        fun send() {
            session.onEnter(splits = false) {}
            learner.finish(editor.toString())
            editor.empty()
            session.reset()
        }

        /** The toolbar's Undo: the caller selects what the correction put in, and the session replaces it. */
        fun undo() {
            val (now, _) = session.correctionToTakeBack!!
            assertTrue(editor.toString().endsWith(now))
            editor.deleteBefore(now.length)
            assertTrue(session.undoCorrection())
        }
    }

    // ------------------------------------------------------------ short forms

    @Test
    fun `a word cut short and left before the dictionary is there teaches no word (#1055)`() {
        for (sent in listOf(true, false)) {
            val p = Phone("ru")
            repeat(3) {
                p.corrector = null
                p.type("черная кож. ")
                if (sent) p.send() else p.moveAway()
                p.ready()
                if (!sent) {
                    assertEquals("черная кож. ", p.editor.toString())
                    p.send()
                }
            }
            assertEquals("sent $sent", 0.0, p.uses("кож"), 0.0)
            assertTrue("sent $sent", p.uses("черная") > 0.0)
        }
    }

    @Test
    fun `a short form typed while loading teaches no word`() {
        for (form in listOf("עמ. ", "עמ' ")) {
            val p = Phone("he")
            repeat(3) {
                p.corrector = null
                p.type("של $form")
                p.ready()
                assertEquals("של $form", p.editor.toString())
                p.send()
            }
            assertFalse(form, p.dictionary.isKnown("עמ"))
            p.type("של עמ ")
            assertEquals(form, "של עם ", p.editor.toString())
        }
    }

    @Test
    fun `a Hebrew word in quotes typed while loading is learned, the letters before an inner quote are not`() {
        val p = Phone("he")
        p.type("\"שלום\" ")
        p.ready()
        assertEquals(listOf("שלום"), p.committed.map { it.committed })
        p.send()
        p.committed.clear()
        p.corrector = null
        p.type("צה\"ל ")
        p.ready()
        assertFalse(p.committed.any { it.committed == "צה" })
    }

    // ------------------------------------------------------------ picks and undo

    @Test
    fun `the undo of a late correction leaves the word picked after it`() {
        val p = Phone("ru")
        p.type("привкт де")
        p.ready()
        p.session.pick("дела")
        p.type("сегодня ")
        assertEquals("привет дела сегодня ", p.editor.toString())
        p.undo()
        assertEquals("привкт дела сегодня", p.editor.toString())
        p.send()
        assertEquals("the pick stays the user's", 1.0, p.model.wordCount("дела"), 0.0)
        assertEquals(1.0, p.model.wordCount("сегодня"), 0.0)
        assertEquals("kept as typed", 1.0, p.model.wordCount("привкт"), 0.0)
        assertTrue("only the late correction was rejected", p.learner.rejectedHere("привкт", "привет"))
        assertFalse(p.learner.rejectedHere("де", "дела"))
    }

    /** A stress mark is not one a Russian word is written with: the word is neither checked nor journaled (#994). */
    private fun Phone.typeStressed() = "\u0437\u0430\u0301\u043C\u043E\u043A".forEach { session.onLetter(it.toString()) }

    @Test
    fun `the undo of a late correction takes back no entry for a word that has none (#994)`() {
        val p = Phone("ru")
        p.type("как привкт ")
        p.typeStressed()
        p.type(" да ")
        p.ready()
        assertEquals("как привет за\u0301мок да ", p.editor.toString())
        p.undo()
        assertEquals("как привкт за\u0301мок да", p.editor.toString())
        p.send()
        for (w in listOf("как", "привкт", "да")) assertEquals(w, 1.0, p.uses(w), 0.0)
        for (w in listOf("за\u0301мок", "замок", "привет")) assertEquals(w, 0.0, p.uses(w), 0.0)
        assertTrue(p.learner.rejectedHere("привкт", "привет"))
        assertFalse(p.learner.rejectedHere("как", "как"))
    }

    @Test
    fun `the undo of a late correction leaves the entries of words in quotes as they are`() {
        val p = Phone("he")
        repeat(3) {
            p.corrector = null
            p.type("שלןם \"עמ.\" ")
            p.ready()
            assertEquals("שלום \"עמ.\" ", p.editor.toString())
            val entries = p.learner.pending
            p.undo()
            assertTrue(p.editor.toString().startsWith("שלןם \"עמ.\""))
            p.send()
            assertEquals(2, entries)
            assertTrue(p.learner.rejectedHere("שלןם", "שלום"))
            p.learner.newField()
        }
        assertFalse("still a short form", p.dictionary.isKnown("עמ"))
        p.type("של עמ ")
        assertEquals("של עם ", p.editor.toString())
    }

    @Test
    fun `the undo of a late correction counts the parts of an abbreviation as they were journaled`() {
        val p = Phone("he")
        p.type("של שלןם צה\"ל ")
        p.ready()
        assertEquals("של שלום צה\"ל ", p.editor.toString())
        p.undo()
        p.send()
        assertTrue(p.learner.rejectedHere("שלןם", "שלום"))
        assertEquals(1.0, p.uses("של"), 0.0)
        assertEquals(0.0, p.uses("שלום"), 0.0)
    }

    @Test
    fun `the undo of a corrected word with a mark opened after it is that of the word`() {
        for (mark in listOf("", "\"")) {
            val p = Phone("ru")
            p.type("как привкт $mark")
            p.ready()
            assertEquals("как привет $mark", p.editor.toString())
            p.undo()
            p.send()
            assertTrue(mark, p.learner.rejectedHere("привкт", "привет"))
            assertEquals("kept as typed, $mark", 1.0, p.model.keptOverCorrectionCount("привкт"), 0.0)
            assertEquals(1.0, p.uses("как"), 0.0)
        }
    }

    @Test
    fun `the undo of a correction typed in private takes back no entry of another word`() {
        val p = Phone("ru")
        p.type("как ")
        p.session.learningEnabled = false
        p.type("привкт ")
        p.session.learningEnabled = true
        p.type("дела ")
        p.ready()
        assertEquals("как привет дела ", p.editor.toString())
        val entries = p.learner.pending
        p.undo()
        p.type(" сегодня ")
        assertEquals("only the new word is added", entries + 1, p.learner.pending)
        assertFalse(p.learner.rejectedHere("дела", "дела"))
        p.send()
        for (w in listOf("дела", "сегодня")) assertEquals(w, 1.0, p.uses(w), 0.0)
        assertEquals(0.0, p.uses("привкт"), 0.0)
    }

    @Test
    fun `a word without an entry picked up again after the undo replaces no other`() {
        val p = Phone("ru")
        p.type("как привкт ")
        p.typeStressed()
        p.type(" ")
        p.ready()
        p.undo()
        repeat(5) { p.session.onBackspace { p.editor.deleteBefore(1) } }
        p.type("ал ")
        assertEquals("как привкт зал ", p.editor.toString())
        assertEquals("зал", p.committed.last().committed)
        assertEquals(0, p.committed.last().replaces)
    }

    @Test
    fun `an undo of several words leaves the entries of the words it did not change`() {
        val p = Phone("he").also { it.corrector = it.dictionary }
        repeat(3) {
            p.learner.onCommitted(CommittedWord("שלןם", "שלום", corrected = true, touches = null))
            p.learner.onCommitted(CommittedWord("עמ", "עמ", corrected = false, touches = null, shortForm = true))
            p.learner.onUndone("שלןם, עמ", null, 0)
            p.learner.finish("שלןם, עמ.")
            p.learner.newField()
        }
        assertFalse("still a short form", p.dictionary.isKnown("עמ"))
        assertTrue(p.dictionary.isKnown("שלןם"))
    }

    @Test
    fun `the undo of a late correction and a join puts both back`() {
        val p = Phone("ru")
        p.type("привкт при ве")
        p.ready()
        p.type("т ")
        assertEquals("привет привет ", p.editor.toString())
        assertEquals(listOf("привет", "привет"), p.committed.map { it.committed })
        assertEquals("no entry of a waiting part to replace", listOf(0, 0), p.committed.map { it.replaces })
        p.undo()
        assertEquals("привкт при вет", p.editor.toString())
        p.send()
        assertTrue(p.learner.rejectedHere("привкт", "привет"))
        assertTrue(p.learner.rejectedHere("при вет", "привет"))
    }

    @Test
    fun `words before a picked one are learned too, in the text's order`() {
        for (picked in listOf(true, false)) {
            val p = Phone("ru")
            p.type("как де")
            if (picked) p.session.pick("дела") else p.type("ла ")
            p.type("сегодня ")
            p.ready()
            assertEquals(listOf("как", "дела", "сегодня"), p.committed.map { it.committed })
            p.send()
            for (w in listOf("как", "дела", "сегодня")) assertEquals(w, 1.0, p.model.wordCount(w), 0.0)
        }
    }

    // ------------------------------------------------------------ private typing

    @Test
    fun `words waiting when the field turns private are never learned`() {
        val p = Phone("ru")
        p.type("привкт как ")
        p.session.learningEnabled = false
        p.type("дела ")
        p.session.learningEnabled = true
        p.type("сегодня ")
        p.ready()
        assertEquals("привет как дела сегодня ", p.editor.toString())
        assertEquals(listOf("сегодня"), p.committed.map { it.committed })
    }

    // ------------------------------------------------------------ left before the dictionary is there

    @Test
    fun `words left before the dictionary loads are learned with it, once`() {
        for (sentFirst in listOf(true, false)) {
            val p = Phone("ru")
            p.type("как дела ")
            p.moveAway()
            p.type("сегодня ")
            if (sentFirst) p.send()
            assertEquals(0.0, p.uses("дела"), 0.0)
            p.ready()
            if (!sentFirst) p.send()
            p.learner.onLoaded("ru", p.dictionary)
            p.learner.finish("как дела сегодня ")
            for (w in listOf("как", "дела", "сегодня")) assertEquals("$w, $sentFirst", 1.0, p.uses(w), 0.0)
        }
    }

    @Test
    fun `a word pushed out of the waiting list is learned too`() {
        val p = Phone("ru")
        val text = "дела " + "как ".repeat(25)
        p.type(text)
        p.ready()
        p.send()
        assertEquals(1.0, p.uses("дела"), 0.0)
        assertEquals(25.0, p.uses("как"), 0.0)
    }

    @Test
    fun `a short form left before the dictionary loads teaches no word`() {
        val p = Phone("he")
        repeat(3) {
            p.corrector = null
            p.type("של עמ. ")
            p.moveAway()
            p.send()
            p.ready()
        }
        assertFalse(p.dictionary.isKnown("עמ"))
        p.type("של עמ ")
        assertEquals("של עם ", p.editor.toString())
    }

    @Test
    fun `a word with a mark of another language is not learned, checked late or left (#994)`() {
        val text = "col\u00B7legi"
        // A pack on the phone writes the mark like a letter; English does not.
        WordMarks.use(listOf(LanguageRules(wordMarks = "\u00B7", letterMarks = "\u00B7")))
        try {
            for (left in listOf(true, false)) {
                val p = Phone("en")
                text.forEach { p.session.onLetter(it.toString()) }
                p.type(" hello ")
                if (left) p.moveAway()
                p.ready()
                assertEquals("$left", "$text hello ", p.editor.toString())
                assertEquals("$left", 1, p.learner.pending)
                p.send()
                assertEquals(1.0, p.uses("hello"), 0.0)
                assertEquals(0.0, p.uses(text), 0.0)
            }
        } finally {
            WordMarks.use(emptyList())
        }
    }

    @Test
    fun `dictated words, and words made from them, are not learned with a message that waited (#947)`() {
        for (sent in listOf(true, false)) {
            val p = Phone("ru")
            p.type("как ")
            p.moveAway()
            p.learner.onDictated("дела сегодня")
            // "дела" of the dictated words, changed by hand.
            p.learner.onCommitted(CommittedWord("дело", "дело", corrected = false, touches = null, pickedUp = "дела", unread = Unread(" ")))
            val text = "как дело сегодня"
            if (sent) p.learner.finish(text)
            p.ready()
            if (!sent) p.learner.finish(text)
            assertEquals("$sent", 1.0, p.uses("как"), 0.0)
            for (w in listOf("дела", "дело", "сегодня")) assertEquals("$w, $sent", 0.0, p.uses(w), 0.0)
        }
    }

    @Test
    fun `a private field forgets the words that wait for the dictionary`() {
        for (sent in listOf(true, false)) {
            val p = Phone("ru")
            p.type("дела ")
            p.moveAway()
            if (sent) p.send()
            p.learner.enabled = false
            p.learner.enabled = true
            p.ready()
            p.learner.finish("дела ")
            assertEquals(0.0, p.uses("дела"), 0.0)
        }
    }

    @Test
    fun `words of a dictionary that cannot be loaded are forgotten`() {
        for (sent in listOf(true, false)) {
            val p = Phone("ru")
            p.type("дела ")
            p.moveAway()
            if (sent) p.send()
            p.learner.onLoaded("ru", null)
            assertEquals(0, p.learner.pending)
            p.ready()
            p.learner.finish("дела ")
            assertEquals(0.0, p.uses("дела"), 0.0)
        }
        // Nor is one kept that comes when nothing is loading.
        val p = Phone("ru")
        p.learner.loading = { false }
        p.type("дела ")
        p.moveAway()
        assertEquals(0, p.learner.pending)
    }

    @Test
    fun `saved words removed in the settings take the waiting ones with them`() {
        val p = Phone("ru")
        p.type("дела ")
        p.send()
        p.learner.forgetWaiting()
        p.ready()
        assertEquals(0.0, p.uses("дела"), 0.0)
    }

    @Test
    fun `only the last messages and words wait for the dictionary`() {
        val p = Phone("ru")
        for (w in listOf("дела", "как", "сегодня", "привет")) {
            p.type("$w ")
            p.send()
        }
        p.ready()
        assertEquals(listOf(0.0, 1.0, 1.0, 1.0), listOf("дела", "как", "сегодня", "привет").map(p::uses))
        val q = Phone("ru")
        q.type("дела " + "как ".repeat(FinalEditLearner.MAX_WAITING))
        q.moveAway()
        assertEquals(FinalEditLearner.MAX_WAITING, q.learner.pending)
    }

    @Test
    fun `a message in two languages teaches each its own words, whichever dictionary comes first`() {
        val ru = Phone("ru")
        val en = TestData.corrector("en").also { it.personal = PersonalModel("en") }
        var lang = "ru"
        var loaded: Corrector? = null
        val learner = FinalEditLearner { loaded }.also { l ->
            l.language = { lang }
            l.loading = { loaded == null }
        }
        fun word(w: String) = learner.onCommitted(CommittedWord(w, w, corrected = false, touches = null))
        word("дела")
        lang = "en"
        loaded = en
        learner.onLoaded("en", en)
        word("hello")
        learner.finish("дела hello")
        assertEquals("not held up by the other", 1.0, en.personal!!.wordCount("hello"), 0.0)
        assertEquals(0.0, ru.uses("дела"), 0.0)
        learner.onLoaded("ru", ru.dictionary) // the keys are English
        assertEquals(1.0, ru.uses("дела"), 0.0)
        assertEquals("once", 1.0, en.personal!!.wordCount("hello"), 0.0)
        assertEquals(0.0, ru.uses("hello"), 0.0)
    }

    // ------------------------------------------------------------ where a word was typed (My typing, #1179)

    @Test
    fun `words waiting for the dictionary each keep the place they were typed in`() {
        for (moved in listOf(true, false)) {
            val counts = TypingCounts(java.io.File("unused"), java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it).apply { isDaemon = true } }) { 1L }
            val upright = TouchPlace("ru", "ru", listOf("йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю"), cased = true, tablet = false, sideways = false)
            var here: TouchPlace? = upright
            val where = ArrayList<Pair<String, Boolean>>()
            val p = Phone("ru")
            p.session.countsIn = { here?.let(counts::mark) }
            p.learner.countsIn = { p.session.typedAt }
            p.learner.onWordStayed = { mark, typed, _, _ -> where += typed to mark.place.sideways }
            p.type("привет ")
            here = upright.copy(sideways = true)
            p.type("дома ")
            here = null
            p.type("один ")
            here = upright
            if (moved) p.moveAway()
            p.ready()
            p.send()
            assertEquals("cursor moved: $moved", listOf("привет" to false, "дома" to true), where)
        }
    }
}
