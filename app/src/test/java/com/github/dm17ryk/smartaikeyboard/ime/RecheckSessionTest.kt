package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The word before the last one read again once the word after it is finished (#495): changed when
 * the next word argues for it by the change margin, offered on the strip by the offer margin. It is
 * undone like any correction, and a word the user undid, picked or typed back is never touched.
 */
class RecheckSessionTest {

    /** Editor with the cursor at the end of its text and nothing after it, like InputConnection. */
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
        /** Text selected, which the session's last cursor report does not know of yet. */
        var selection = false
        override fun hasSelection(): Boolean = selection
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

    private class Setup(lang: String) {
        val corrector: Corrector = TestData.corrector(lang).also { it.personal = PersonalModel(lang) }
        val learner = FinalEditLearner { corrector }
        val editor = Editor()
        var now = 0L
        val session = AutocorrectSession(editor) { corrector }.also { it.clock = { now } }
        val events = ArrayList<Pair<String, Map<String, Any?>>>()
        val learned = ArrayList<Pair<String, Map<String, Any?>>>()

        init {
            session.trace = { event, fields -> events += event to fields.toMap() }
            learner.trace = { event, fields -> learned += event to fields.toMap() }
            session.onCommitted = { learner.onCommitted(it) }
            session.onUndone = { restored, word, after -> learner.onUndone(restored, word, after) }
            session.rejectedHere = learner::rejectedHere
        }

        fun type(text: String) {
            for (ch in text) when {
                ch == ' ' -> session.onSpace()
                ch.isLetter() -> session.onLetter(ch.toString())
                else -> session.onSeparator(ch.toString())
            }
        }

        /** Backspace [after] ms: by default long enough to have seen what came before it (#1056). */
        fun backspace(after: Long = 1500) {
            now += after
            session.onBackspace { editor.deleteBefore(1) }
        }

        /** The toolbar's Undo: the service selects what the correction put in, then replaces it. */
        fun toolbarUndo(): Boolean {
            val (committed, _) = session.correctionToTakeBack ?: return false
            editor.deleteBefore(committed.length)
            return session.undoCorrection()
        }

        val rechecks get() = events.filter { it.first == "recheck" }.map { it.second }
    }

    private val en = Setup("en")

    // ------------------------------------------------------------------ the last word, typed on the wrong letters (#982)

    @Test
    fun `a word typed on the wrong letters is offered after Space, and the tap teaches nothing`() {
        en.type("so ghbdtn ")
        assertTrue(en.session.offerOtherLetters("ghbdtn", "привет", "ru"))
        assertEquals("ghbdtn" to "привет", en.session.recheckOffered)
        assertEquals("ru", en.session.offeredLetters)
        assertEquals("the offer changes nothing", "so ghbdtn ", en.editor.toString())
        assertTrue(en.session.takeRecheckOffer())
        assertEquals("so привет ", en.editor.toString())
        assertNull(en.session.recheckOffered)
        assertNull(en.session.offeredLetters)
        repeat(3) { en.learner.finish(en.editor.toString()) }
        assertFalse(en.corrector.isKnown("ghbdtn"))
        assertFalse(en.corrector.isKnown("привет"))
        assertTrue(en.rechecks.isEmpty())
    }

    @Test
    fun `an answer that comes after the cursor moved is not offered, even after the same word`() {
        en.type("ghbdtn so ghbdtn ")
        val moves = en.session.cursorMoves
        en.editor.text.setLength("ghbdtn ".length) // the editor shows the text up to the cursor
        en.session.onCursorMoved()
        assertFalse(en.session.offerOtherLetters("ghbdtn", "привет", "ru", moves))
        assertNull(en.session.recheckOffered)
    }

    @Test
    fun `the next key, a changed text or another word ends the offer after Space`() {
        en.type("ghbdtn ")
        assertFalse("another word", en.session.offerOtherLetters("hello", "привет", "ru"))
        assertTrue(en.session.offerOtherLetters("ghbdtn", "привет", "ru"))
        en.type("a")
        assertNull(en.session.recheckOffered)
        val moved = Setup("en")
        moved.type("ghbdtn ")
        assertTrue(moved.session.offerOtherLetters("ghbdtn", "привет", "ru"))
        moved.editor.text.append("x")
        assertFalse(moved.session.takeRecheckOffer())
        assertEquals("ghbdtn x", moved.editor.toString())
        moved.type("ghbdtn ")
        moved.editor.text.append("x")
        assertFalse("not the last word any more", moved.session.offerOtherLetters("ghbdtn", "привет", "ru"))
    }

    // ------------------------------------------------------------------ the change

    @Test
    fun `the word before is changed when the next word argues for it by the margin`() {
        en.type("of th violin ")
        assertEquals("of the violin ", en.editor.toString())
        val e = en.rechecks.single()
        assertEquals("th", e["typed"])
        assertEquals("the", e["committed"])
        assertEquals("violin", e["next"])
        assertEquals("of", e["context"])
        assertEquals(true, e["made"])
        assertEquals("auto", e["how"])
        assertTrue((e["lead"] as Double) >= Corrector.Config().recheckMargin)
        assertTrue((e["evidence"] as Double) > 0)
        assertEquals(2, e["len"])
        assertNull("a change offers nothing", en.session.recheckOffered)
    }

    @Test
    fun `the change is journaled as a correction of the earlier word, numbered as its event`() {
        val journal = ArrayList<CommittedWord>()
        en.session.onCommitted = { w -> repeat(minOf(w.replaces, journal.size)) { journal.removeAt(journal.lastIndex) }; journal += w }
        en.type("of th violin ")
        assertEquals("of th violin", journal.joinToString(" ") { it.typed })
        assertEquals("of the violin", journal.joinToString(" ") { it.committed })
        val changed = journal[1]
        assertTrue(changed.corrected)
        assertEquals(en.rechecks.single()["n"], changed.id)
        assertEquals("the word changed keeps the number of the word it was", en.rechecks.single()["of"], journal.first { it.typed == "of" }.id + 1)
    }

    @Test
    fun `Russian and Hebrew words are changed by the word after them`() {
        val ru = Setup("ru")
        ru.type("мнн надо ")
        assertEquals("мне надо ", ru.editor.toString())
        ru.type("думает чт я ")
        assertEquals("мне надо думает что я ", ru.editor.toString())
        val he = Setup("he")
        he.type("מה שהעא אמר ")
        assertEquals("מה שהוא אמר ", he.editor.toString())
        assertEquals(listOf("auto"), he.rechecks.map { it["how"] })
    }

    @Test
    fun `the change is made before a period too`() {
        en.type("of th violin.")
        assertEquals("of the violin.", en.editor.toString())
    }

    @Test
    fun `a change made at a period is taken back with the period after it`() {
        en.type("of th violin.")
        assertEquals("of the violin.", en.editor.toString())
        assertEquals("the violin." to "th violin.", en.session.correctionToTakeBack)
        en.backspace()
        assertEquals("of th violin.", en.editor.toString())
        en.type(" ")
        assertTrue(en.learner.rejectedHere("th", "the"))

        val toolbar = Setup("en")
        toolbar.type("of th violin!")
        assertTrue(toolbar.toolbarUndo())
        assertEquals("of th violin!", toolbar.editor.toString())
    }

    @Test
    fun `with the word at a period corrected too, Backspace deletes the period and the toolbar undoes both`() {
        en.type("of th violn.")
        assertEquals("of the violin.", en.editor.toString())
        assertEquals("the violin." to "th violn.", en.session.correctionToTakeBack)
        assertTrue(en.toolbarUndo())
        assertEquals("of th violn.", en.editor.toString())
    }

    @Test
    fun `a piece of a token glued with no space is not read again`() {
        for (text in listOf("x-th violin ", "a/th violin ")) {
            val s = Setup("en")
            s.type(text)
            assertEquals(text, s.editor.toString())
            assertTrue("$text: ${s.rechecks}", s.rechecks.isEmpty())
        }
        // A bracket before the word glues nothing: the word is read again.
        en.type("of (th violin ")
        assertEquals("th", en.rechecks.single()["typed"])
    }

    @Test
    fun `an acronym or a name typed so is only offered, never changed`() {
        en.type("of TH violin ")
        assertEquals("of TH violin ", en.editor.toString())
        assertEquals("TH" to "THE", en.session.recheckOffered)
        assertEquals("offer", en.rechecks.single()["how"])
        val name = Setup("en")
        name.type("of Th violin ")
        assertEquals("of Th violin ", name.editor.toString())
        assertEquals("offer", name.rechecks.single()["how"])
        // At a sentence start every word has a capital: not a name.
        val start = Setup("en")
        start.type("Th cat ")
        assertEquals("The cat ", start.editor.toString())
    }

    @Test
    fun `only the word just before the newest one is read again`() {
        // "th" is two words back once "a" is typed: only "violin" before "a" is read again.
        en.type("of th violin a ")
        assertEquals("of the violin a ", en.editor.toString())
        assertEquals(1, en.rechecks.count { it["made"] == true })
    }

    @Test
    fun `a split word is not read again as one word, so none of its words is dropped`() {
        val ru = Setup("ru")
        ru.type("Тывидимо в ")
        assertEquals("Ты видимо в ", ru.editor.toString())
        assertTrue("${ru.rechecks}", ru.rechecks.isEmpty())
        assertNull("nor is the shorter reading offered", ru.session.recheckOffered)
    }

    // ------------------------------------------------------------------ undo

    @Test
    fun `Backspace puts back the word as typed, and keeping it rejects the change in this field`() {
        en.type("of th violin ")
        en.backspace()
        assertEquals("of th violin", en.editor.toString())
        en.type(" ")
        assertEquals("of th violin ", en.editor.toString())
        val undo = en.events.single { it.first == "undo" }.second
        assertEquals("the violin ", undo["committed"])
        assertEquals("th violin", undo["restored"])
        val rejected = en.learned.single { it.first == "learn_undo" }.second
        assertEquals("th", rejected["restored"])
        assertTrue(en.learner.rejectedHere("th", "the"))
        // In this field the change is not made again, nor offered.
        en.type("of th violin ")
        assertEquals("of th violin of th violin ", en.editor.toString())
        assertNull(en.session.recheckOffered)
    }

    @Test
    fun `Backspace too soon to have seen the change only deletes, and nothing is learned (#1056)`() {
        for (mark in listOf(" ", ".")) {
            val s = Setup("en")
            s.type("of th violin$mark")
            s.backspace(after = 300)
            assertEquals("of the violin", s.editor.toString())
            s.type("$mark")
            assertEquals("of the violin$mark", s.editor.toString())
            assertFalse(s.learner.rejectedHere("th", "the"))
            assertTrue(s.learned.none { it.first == "learn_undo" })
            assertTrue(s.events.none { it.first == "undo" })
        }
    }

    @Test
    fun `with the next word corrected too, Backspace undoes that one at once`() {
        en.type("of th violn ")
        en.backspace(after = 100)
        assertEquals("of the violn", en.editor.toString())
    }

    @Test
    fun `a change the user rejected in this field is logged as rejected and not made`() {
        en.session.rejectedHere = { typed, corrected -> typed == "th" && corrected == "the" }
        en.type("of th violin ")
        assertEquals("of th violin ", en.editor.toString())
        assertEquals("rejected", en.rechecks.single()["how"])
        assertNull(en.session.recheckOffered)
    }

    @Test
    fun `the toolbar's Undo puts back the word as typed`() {
        en.type("of th violin ")
        assertEquals("the violin " to "th violin", en.session.correctionToTakeBack)
        assertTrue(en.toolbarUndo())
        assertEquals("of th violin", en.editor.toString())
        en.type(" ")
        assertTrue(en.learner.rejectedHere("th", "the"))
    }

    @Test
    fun `with the next word corrected too, Backspace undoes it and the toolbar both`() {
        en.type("of th violn ")
        assertEquals("of the violin ", en.editor.toString())
        assertEquals("the violin " to "th violn", en.session.correctionToTakeBack)
        en.backspace()
        assertEquals("of the violn", en.editor.toString())

        val other = Setup("en")
        other.type("of th violn ")
        assertTrue(other.toolbarUndo())
        assertEquals("of th violn", other.editor.toString())
        other.type(" ")
        assertTrue(other.learner.rejectedHere("th", "the"))
        assertTrue(other.learner.rejectedHere("violn", "violin"))
    }

    // ------------------------------------------------------------------ the offer

    @Test
    fun `a lead between the offer and the change margins is offered, and the text stays`() {
        en.type("in th morning ")
        assertEquals("in th morning ", en.editor.toString())
        assertEquals("th" to "the", en.session.recheckOffered)
        assertTrue(en.session.hasPendingEdit)
        val e = en.rechecks.single()
        assertEquals("offer", e["how"])
        assertEquals(false, e["made"])
        assertNull("an offer has no word number", e["n"])
        val lead = e["lead"] as Double
        val config = Corrector.Config()
        assertTrue(lead >= config.recheckOfferMargin && lead < config.recheckMargin)
    }

    @Test
    fun `tapping the offer changes the earlier word and journals it as a pick`() {
        val journal = ArrayList<CommittedWord>()
        en.session.onCommitted = { w -> repeat(minOf(w.replaces, journal.size)) { journal.removeAt(journal.lastIndex) }; journal += w }
        en.type("in th morning ")
        assertTrue(en.session.takeRecheckOffer())
        assertEquals("in the morning ", en.editor.toString())
        assertNull(en.session.recheckOffered)
        val tap = en.rechecks.last()
        assertEquals("tap", tap["how"])
        assertEquals(true, tap["made"])
        assertEquals("in th morning", journal.joinToString(" ") { it.typed })
        assertEquals("in the morning", journal.joinToString(" ") { it.committed })
        assertTrue(journal[1].picked)
        assertFalse(journal[1].corrected)
        assertEquals(tap["n"], journal[1].id)
    }

    @Test
    fun `an offer before a period is tapped with the period kept`() {
        en.type("in th morning.")
        assertEquals("th" to "the", en.session.recheckOffered)
        assertTrue(en.session.takeRecheckOffer())
        assertEquals("in the morning.", en.editor.toString())
    }

    @Test
    fun `a Hebrew offer is tapped`() {
        val he = Setup("he")
        he.type("הי ניסתה ")
        assertEquals("הי" to "היא", he.session.recheckOffered)
        assertTrue(he.session.takeRecheckOffer())
        assertEquals("היא ניסתה ", he.editor.toString())
    }

    @Test
    fun `the offer goes once a letter is typed, the cursor moves or Backspace is pressed`() {
        en.type("in th morning a")
        assertNull(en.session.recheckOffered)
        assertFalse(en.session.takeRecheckOffer())
        assertEquals("in th morning a", en.editor.toString())

        val moved = Setup("en")
        moved.type("in th morning ")
        moved.session.onCursorMoved()
        assertNull(moved.session.recheckOffered)

        val deleted = Setup("en")
        deleted.type("in th morning ")
        deleted.backspace()
        assertNull(deleted.session.recheckOffered)
        assertEquals("in th morning", deleted.editor.toString())
    }

    @Test
    fun `an offer is not taken while text is selected, even before the editor reports the selection`() {
        en.type("in th morning ")
        en.editor.selection = true
        assertFalse(en.session.takeRecheckOffer())
        assertEquals("in th morning ", en.editor.toString())
        assertNull(en.session.recheckOffered)
    }

    @Test
    fun `an offer whose text was changed outside is not taken`() {
        en.type("in th morning ")
        en.editor.text.append("x")
        assertFalse(en.session.takeRecheckOffer())
        assertEquals("in th morning x", en.editor.toString())
    }

    @Test
    fun `with autocorrect off the change is only offered`() {
        en.session.autoCorrectEnabled = false
        en.type("of th violin ")
        assertEquals("of th violin ", en.editor.toString())
        assertEquals("th" to "the", en.session.recheckOffered)
        assertEquals("offer", en.rechecks.single()["how"])
    }

    // ------------------------------------------------------------------ words never touched

    @Test
    fun `a word picked from the strip is never changed or offered`() {
        en.type("of th")
        en.session.pick("th")
        en.type("violin ")
        assertEquals("of th violin ", en.editor.toString())
        assertTrue(en.rechecks.isEmpty())
    }

    @Test
    fun `a word typed back is never changed or offered`() {
        en.type("in th ")
        en.backspace() // the space
        en.backspace() // into "th": "t" is typed again
        en.type("h morning ")
        assertEquals("in th morning ", en.editor.toString())
        assertTrue(en.rechecks.isEmpty())
    }

    @Test
    fun `a word undone is not read again by the word after it`() {
        en.type("of th violin ")
        en.backspace()
        en.type(" a ")
        assertEquals("of th violin a ", en.editor.toString())
        assertEquals(1, en.rechecks.size)
    }

    @Test
    fun `nothing is read again where words are not corrected`() {
        en.session.correctionEnabled = false
        en.type("of th violin ")
        assertEquals("of th violin ", en.editor.toString())
        assertTrue(en.rechecks.isEmpty())
        assertNull(en.session.recheckOffered)
    }

    @Test
    fun `in incognito the change is made and undone, and nothing is learned`() {
        en.session.learningEnabled = false
        en.learner.enabled = false
        en.type("of th violin ")
        assertEquals("of the violin ", en.editor.toString())
        en.backspace()
        en.type(" ")
        assertEquals("of th violin ", en.editor.toString())
        assertFalse(en.learner.rejectedHere("th", "the"))
        assertTrue(en.learned.isEmpty())
    }
}
