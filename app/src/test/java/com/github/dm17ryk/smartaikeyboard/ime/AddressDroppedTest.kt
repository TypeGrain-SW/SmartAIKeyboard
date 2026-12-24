package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A word corrected at its period goes back to what was typed when a letter follows the period: the text
 * may be a domain or a file name (#370, #411). When it turns out to be none, the correction comes back
 * (#774): the letters after the period deleted again, or one stray Cyrillic or Hebrew letter ended by
 * Space, Enter, a comma, "!" or "?" ("щачем." + "ю" + Space, the key next to the period hit by mistake).
 * Real addresses, abbreviations and the joins of #377 stay as typed.
 */
class AddressDroppedTest {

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

    private class Setup(val corrector: Corrector, lang: String) {
        val learner = FinalEditLearner { corrector }
        val editor = Editor()
        val session = AutocorrectSession(editor) { corrector }
        val events = ArrayList<Pair<String, Map<String, Any?>>>()
        /** What the learner did: `learn_undo`, `learn_fix`, `learn_revert` and the like. */
        val learned = ArrayList<Pair<String, Map<String, Any?>>>()
        /**
         * The learner's journal as the session's entries leave it ([CommittedWord.replaces]), and an undo kept:
         * the words put back in the undone entry's place, the [after] entries after it kept.
         */
        val journal = ArrayList<CommittedWord>()

        init {
            corrector.personal = PersonalModel(lang)
            session.trace = { event, fields -> events += event to fields.toMap() }
            learner.trace = { event, fields -> learned += event to fields.toMap() }
            session.onCommitted = { w ->
                repeat(minOf(w.replaces, journal.size)) { journal.removeAt(journal.lastIndex) }
                journal += w
                learner.onCommitted(w)
            }
            session.onUndone = { restored, word, after ->
                val later = List(after) { journal.removeAt(journal.lastIndex) }.asReversed()
                journal.removeAt(journal.lastIndex)
                restored.split(' ').forEach { journal += CommittedWord(it, it, corrected = false, touches = null) }
                journal += later
                learner.onUndone(restored, word, after)
            }
            session.rejectedHere = learner::rejectedHere
        }

        /** The toolbar's Redo after [toolbarUndo]: the service puts the correction back and tells the session. */
        fun toolbarRedo(text: String) {
            session.textReplaced()
            editor.text.setLength(0)
            editor.text.append(text)
        }

        fun learned(name: String) = learned.filter { it.first == name }.map { it.second }

        fun type(text: String) {
            for (ch in text) when {
                ch == ' ' -> session.onSpace()
                ch == '\n' -> session.onEnter { editor.commit("\n") }
                ch.isLetter() -> session.onLetter(ch.toString())
                else -> session.onSeparator(ch.toString())
            }
        }

        fun backspace() = session.onBackspace { editor.deleteBefore(1) }

        /** The toolbar's Undo: the service selects what the correction put in, then replaces it. */
        fun toolbarUndo(): Boolean {
            val (committed, _) = session.correctionToTakeBack ?: return false
            editor.deleteBefore(committed.length)
            return session.undoCorrection()
        }

        fun events(name: String) = events.filter { it.first == name }.map { it.second }

        val text get() = editor.toString()

        /** The journal's words as they went in. */
        val words get() = journal.map { it.committed }
    }

    private val ru = TestData.corrector("ru")
    private val he = TestData.corrector("he")
    private val en = TestData.corrector("en")

    private fun ru() = Setup(ru, "ru")

    /** What a fresh session makes of [typed] over [c]. */
    private fun typed(c: Corrector, typed: String): String = Setup(c, "xx").apply { type(typed) }.text

    // ------------------------------------------------------------------ the case of the issue

    @Test
    fun `the corrector puts the issue's word right at its period, and a letter after it puts it back`() {
        assertEquals("зачем.", typed(ru, "щачем."))
        assertEquals("щачем.ю", typed(ru, "щачем.ю"))
    }

    @Test
    fun `the stray letter deleted again gives the correction back`() {
        val s = ru()
        s.type("щачем.ю")
        s.backspace()
        assertEquals("зачем.", s.text)
        val word = s.events("word").single()
        assertEquals(listOf(mapOf("n" to word["n"], "how" to "deleted")), s.events("address_dropped"))
        // The journal holds the correction again, as before the letter.
        assertEquals(listOf("зачем"), s.words)
        assertTrue(s.journal.single().corrected)
    }

    @Test
    fun `several letters after the period deleted again give the correction back`() {
        val s = ru()
        s.type("щачем.юб")
        s.backspace()
        assertEquals("щачем.ю", s.text)
        assertTrue(s.events("address_dropped").isEmpty())
        s.backspace()
        assertEquals("зачем.", s.text)
        assertEquals(1, s.events("address_dropped").size)
    }

    @Test
    fun `after the letter is deleted all is as before it came`() {
        // A letter puts the word back again, as the first time.
        val again = ru()
        again.type("щачем.ю")
        again.backspace()
        again.type("ю")
        assertEquals("щачем.ю", again.text)
        assertEquals(2, again.events("address_kept").size)
        again.backspace()
        assertEquals("зачем.", again.text)
        // Backspace, Space and the toolbar's Undo then do what they do right after the period.
        for (next in listOf<(Setup) -> Unit>({ it.backspace() }, { it.backspace(); it.backspace() }, { it.type(" ") }, { it.type(" где") }, { it.toolbarUndo() })) {
            val plain = ru().apply { type("щачем.") }.also(next)
            val back = ru().apply { type("щачем.ю"); backspace() }.also(next)
            assertEquals(plain.text, back.text)
            assertEquals(plain.words, back.words)
        }
    }

    @Test
    fun `one stray letter ended by Space gives the correction back and keeps the letter`() {
        val s = ru()
        s.type("щачем.ю ")
        assertEquals("зачем.ю ", s.text)
        val word = s.events("word").first()
        assertEquals(listOf(mapOf("n" to word["n"], "how" to "single")), s.events("address_dropped"))
        // The correction and the letter, each as its own entry.
        assertEquals(listOf("зачем", "ю"), s.words)
        assertTrue(s.journal[0].corrected)
        assertFalse(s.journal[1].corrected)
        // Typing goes on as usual.
        s.type("где ")
        assertEquals("зачем.ю где ", s.text)
    }

    @Test
    fun `one stray letter ended by Enter, a comma, an exclamation or a question mark gives the correction back`() {
        for (end in listOf("\n", ",", "!", "?")) {
            assertEquals(end, "зачем.ю$end", typed(ru, "щачем.ю$end"))
        }
    }

    @Test
    fun `one stray Hebrew letter gives the correction back`() {
        val typo = HE_TYPOS.first { typed(he, "$it.") != "$it." && typed(he, "$it.ש") == "$it.ש" }
        val fixed = typed(he, "$typo.").dropLast(1)
        assertEquals("$fixed.ש ", typed(he, "$typo.ש "))
    }

    // ------------------------------------------------------------------ what stays as typed

    @Test
    fun `a period after the letter keeps the word as typed`() {
        // "т.е." and "и.о." are typed so, after any word.
        assertEquals("щачем.ю.", typed(ru, "щачем.ю."))
        assertEquals("щачем.ю. ", typed(ru, "щачем.ю. "))
    }

    @Test
    fun `a Latin letter, a digit or two letters after the period keep the word as typed`() {
        for (after in listOf("p ", "ru ", "7 ", "юб ", "рф ", "ю7 ", "ю-")) {
            val s = ru()
            s.type("щачем.$after")
            assertEquals(after, "щачем.$after", s.text)
            assertTrue(after, s.events("address_dropped").isEmpty())
        }
        // An English address or name: "site.ru", "name.p".
        val (typo) = EN_TYPOS.filter { typed(en, "$it.") != "$it." }
        for (after in listOf("ru ", "p ", "x ")) assertEquals("$typo.$after", typed(en, "$typo.$after"))
    }

    @Test
    fun `an abbreviation after a one-letter word keeps its letters`() {
        for (text in listOf("т.е ", "и.о ", "т.е. ", "и.о. ", "это т.е ", "не т.е ")) {
            val s = ru()
            s.type(text)
            assertTrue(text, s.events("address_dropped").isEmpty())
            assertEquals(text, text, s.text)
        }
    }

    @Test
    fun `a word and a letter that spell a known abbreviation keep the word as typed`() {
        val withAbbreviations = TestData.corrector("ru", withAbbreviations = true)
        val heads = TestData.abbreviations("ru").entries.map { it.form.lowercase() }.filter { it.length >= 3 }
            .map { it.dropLast(1) to it.last() }
            .filter { (head, _) -> typed(withAbbreviations, "$head.") != "$head." }
        assertTrue("no abbreviation whose start the corrector changes at a period", heads.isNotEmpty())
        for ((head, letter) in heads) {
            assertEquals("$head.$letter ", typed(withAbbreviations, "$head.$letter "))
        }
    }

    @Test
    fun `a colon and a slash are left as they are`() {
        val (typo) = EN_TYPOS.filter { typed(en, "$it:") != "$it:" }
        assertEquals("$typo:/", typed(en, "$typo:/"))
        val s = Setup(en, "en")
        s.type("$typo:/")
        s.backspace()
        assertEquals("$typo:", s.text)
        assertTrue(s.events("address_dropped").isEmpty())
    }

    @Test
    fun `a correction the user rejected in this field does not come back`() {
        val s = ru()
        var rejected = false
        s.session.rejectedHere = { typed, corrected -> rejected && typed == "щачем" && corrected == "зачем" }
        s.type("щачем.")
        rejected = true
        s.type("ю ")
        assertEquals("щачем.ю ", s.text)
        val t = ru()
        t.session.rejectedHere = { typed, corrected -> rejected && typed == "щачем" && corrected == "зачем" }
        rejected = false
        t.type("щачем.ю")
        rejected = true
        t.backspace()
        assertEquals("щачем.", t.text)
    }

    @Test
    fun `an undo the user kept in this field keeps the word as typed after a period too`() {
        val s = ru()
        s.type("щачем ")
        s.backspace() // the undo
        s.type(" щачем.ю ")
        assertEquals("щачем щачем.ю ", s.text)
        assertTrue(s.events("address_dropped").isEmpty())
    }

    // ------------------------------------------------------------------ anything else ends it

    @Test
    fun `a tap, a move, a panel, a pick or another field ends the memory`() {
        val ends = listOf<(Setup) -> Unit>(
            { it.session.reset() }, // a tap, a panel, another field: the service resets the session
            { it.session.onCursorMoved(); it.session.reset() },
        )
        for (end in ends) {
            val s = ru()
            s.type("щачем.ю")
            end(s)
            s.backspace()
            assertEquals("щачем.", s.text)
            val t = ru()
            t.type("щачем.ю")
            end(t)
            t.type(" ")
            assertEquals("щачем.ю ", t.text)
            assertTrue(s.events("address_dropped").isEmpty() && t.events("address_dropped").isEmpty())
        }
        val picked = ru()
        picked.type("щачем.ю")
        picked.session.pick("ю")
        assertEquals("щачем.ю ", picked.text)
        assertTrue(picked.events("address_dropped").isEmpty())
    }

    // ------------------------------------------------------------------ undo

    @Test
    fun `the toolbar's Undo takes the correction that came back after a stray letter back, as one step`() {
        val s = ru()
        s.type("щачем.ю ")
        assertTrue(s.toolbarUndo())
        assertEquals("щачем.ю ", s.text)
        // Nothing learned yet: Redo may still put the correction back.
        assertEquals(listOf("зачем", "ю"), s.words)
        assertTrue(s.learned("learn_undo").isEmpty())
        assertFalse(s.toolbarUndo())
        s.type("где ")
        assertEquals("щачем.ю где ", s.text)
        // Kept: the word as typed in the correction's place, before the letter, as after a plain undo.
        assertEquals(listOf("щачем", "ю", "где"), s.words)
        assertFalse(s.journal.any { it.corrected })
        assertEquals(1, s.learned("learn_undo").size)
        assertTrue(s.learner.rejectedHere("щачем", "зачем"))
        assertFalse(ru.isKnown("щачем"))
        // The text sent as it is teaches no fix.
        s.learner.finish(s.text)
        assertTrue(s.learned.filter { it.first == "learn_fix" || it.first == "learn_revert" }.toString(),
            s.learned("learn_fix").isEmpty() && s.learned("learn_revert").isEmpty())
    }

    @Test
    fun `the word typed again after the toolbar's Undo of the correction that came back stays as typed`() {
        // As after a plain correction undone: "щачем " Backspace, then "щачем" again.
        val plain = ru()
        plain.type("щачем ")
        assertTrue(plain.toolbarUndo())
        plain.type(" щачем ")
        assertEquals("щачем щачем ", plain.text)
        for (end in listOf(" ", ",")) {
            val s = ru()
            s.type("щачем.ю$end")
            assertTrue(s.toolbarUndo())
            s.type("${if (end == ",") " " else ""}щачем ")
            assertEquals("щачем.ю$end${if (end == ",") " " else ""}щачем ", s.text)
            assertEquals(1, s.learned("learn_undo").size)
            assertEquals(listOf("щачем", "ю", "щачем"), s.words)
        }
    }

    @Test
    fun `Undo, then Redo, of the correction that came back teaches nothing`() {
        val s = ru()
        s.type("щачем.ю ")
        assertTrue(s.toolbarUndo())
        s.toolbarRedo("зачем.ю ")
        s.type("где ")
        assertEquals("зачем.ю где ", s.text)
        // The journal holds the correction and the letter, as the text does.
        assertEquals(listOf("зачем", "ю", "где"), s.words)
        assertTrue(s.journal[0].corrected)
        assertTrue(s.learned("learn_undo").isEmpty())
        assertFalse(s.learner.rejectedHere("щачем", "зачем"))
        s.learner.finish(s.text)
        assertTrue(s.learned.toString(), s.learned("learn_fix").isEmpty() && s.learned("learn_revert").isEmpty())
    }

    @Test
    fun `Backspace after the toolbar's Undo of the correction that came back learns nothing from the undo`() {
        val s = ru()
        s.type("щачем.ю ")
        assertTrue(s.toolbarUndo())
        s.backspace()
        s.type(" ")
        assertEquals("щачем.ю ", s.text)
        assertTrue(s.learned("learn_undo").isEmpty())
    }

    @Test
    fun `the toolbar's Undo after a comma takes back the correction with the comma in place`() {
        val s = ru()
        s.type("щачем.ю,")
        assertEquals("зачем.ю,", s.text)
        assertTrue(s.toolbarUndo())
        assertEquals("щачем.ю,", s.text)
    }

    @Test
    fun `Backspace after the stray letter's space deletes as always`() {
        val s = ru()
        s.type("щачем.ю ")
        s.backspace()
        assertEquals("зачем.ю", s.text)
        s.backspace()
        assertEquals("зачем.", s.text)
        assertEquals(listOf("зачем"), s.words.take(1))
    }

    private companion object {
        val EN_TYPOS = listOf("teh", "wrold", "helo", "becuase", "thnaks", "pleese", "exmaple", "frined", "agian")
        val HE_TYPOS = listOf("שלמו", "תדוה", "בבקשח", "עכשוי", "אנחנר", "היוי", "חברמ", "ילדיפ", "מחרת", "תודב", "שלוח", "אנחמו")
    }
}
