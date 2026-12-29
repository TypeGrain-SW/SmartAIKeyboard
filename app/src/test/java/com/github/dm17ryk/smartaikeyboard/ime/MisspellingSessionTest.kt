package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Known misspellings put right while typing, with a space where the right form has one (#205). */
class MisspellingSessionTest {

    /** Editor with the cursor at the end and an optional composing region, like InputConnection. */
    private class FakeEditor : TextTarget {
        val text = StringBuilder()
        private var composingStart = -1

        override fun setComposing(text: CharSequence) {
            clearComposing()
            composingStart = if (text.isEmpty()) -1 else this.text.length
            this.text.append(text)
        }
        override fun commit(text: CharSequence) { clearComposing(); this.text.append(text) }
        override fun finishComposing() { composingStart = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.substring(maxOf(0, text.length - count))

        private fun clearComposing() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
        override fun toString() = text.toString()
    }

    private val editor = FakeEditor()
    private val ru = TestData.corrector("ru")
    private val session = AutocorrectSession(editor) { ru }
    private val committed = ArrayList<CommittedWord>()

    init {
        session.onCommitted = { committed += it }
    }

    private fun type(s: String) {
        for (ch in s) when {
            ch == ' ' -> session.onSpace()
            ch.isLetter() || ch == '-' -> session.onLetter(ch.toString())
            else -> session.onSeparator(ch.toString())
        }
    }

    private fun backspace() = session.onBackspace { editor.deleteBefore(1) }

    @Test
    fun `a glued misspelling is put in as two words`() {
        type("вобщем ")
        assertEquals("в общем ", editor.toString())
        assertEquals(CommittedWord("вобщем", "в общем", corrected = true, touches = committed.last().touches, id = 1, startOfSentence = true), committed.last())
    }

    @Test
    fun `a misspelling is put right with the case typed`() {
        type("Вобщем, сдесь хорошо. Сдесь ")
        assertEquals("В общем, здесь хорошо. Здесь ", editor.toString())
    }

    @Test
    fun `a hyphenated misspelling keeps its particle`() {
        type("вобщем-то да ")
        assertEquals("в общем-то да ", editor.toString())
    }

    @Test
    fun `the right words typed apart stay as typed`() {
        type("в общем, потому что так ")
        assertEquals("в общем, потому что так ", editor.toString())
    }

    @Test
    fun `the next word after the correction is typed as usual`() {
        type("вобщем всё ")
        assertEquals("в общем всё ", editor.toString())
    }

    /** "be live" are two words: they never join into "belive" put right as "believe" (#209 review). */
    @Test
    fun `two words that spell a misspelling together stay apart`() {
        val enEditor = FakeEditor()
        val en = TestData.corrector("en")
        val enSession = AutocorrectSession(enEditor) { en }
        for (ch in "the show will be live tonight ") if (ch == ' ') enSession.onSpace() else enSession.onLetter(ch.toString())
        assertEquals("the show will be live tonight ", enEditor.toString())
    }

    /**
     * "ухты" is a form of the town Ухта too, but in chat it is the interjection: put in as "ух ты", with the
     * names on, never "Ухты" (#757 review). "из Ухты" takes one undo.
     */
    @Test
    fun `the interjection ukhty is put in as two words, never the town`() {
        val c = TestData.corrector("ru", withNames = true)
        for ((text, want) in listOf("ну ухты, круто " to "ну ух ты, круто ", "ухты! " to "ух ты! ", "ухты какая " to "ух ты какая ")) {
            val out = FakeEditor()
            val s = AutocorrectSession(out) { c }
            for (ch in text) when {
                ch == ' ' -> s.onSpace()
                ch.isLetter() -> s.onLetter(ch.toString())
                else -> s.onSeparator(ch.toString())
            }
            assertEquals(text, want, out.toString())
        }
    }

    /**
     * Two words typed right are never glued into a misspelling the corrector learned by use ("ктоб"
     * typed often): the list writes them apart (#753 review). One the user keeps is their spelling.
     */
    @Test
    fun `two words a misspelling learned by use writes apart stay apart`() {
        for (source in listOf(WordSource.TYPED, WordSource.UNKNOWN)) {
            for ((learned, text) in listOf("ктоб" to "а кто б знал ", "хотяб" to "ну хотя б так ", "былоб" to "ну было б так ")) {
                val out = FakeEditor()
                val c = TestData.corrector("ru").also { assertTrue(it.addUserWord(learned, source)) }
                val s = AutocorrectSession(out) { c }
                for (ch in text) if (ch == ' ') s.onSpace() else s.onLetter(ch.toString())
                assertEquals("$learned $source", text, out.toString())
            }
        }
    }

    /**
     * With learning off (or in a private field) nothing is saved, but an undo of a misspelling the user
     * learned before holds while the corrector lasts: the next field keeps it as typed too (#753 review).
     */
    @Test
    fun `with learning off an undone misspelling learned before stays as typed in the next field`() {
        assertTrue(ru.addUserWord("еслиб", WordSource.UNKNOWN))
        val learned = ArrayList<String>()
        ru.onWordLearned = { word, _, _ -> learned += word }
        session.learningEnabled = false
        type("и еслиб ")
        assertEquals("и если б ", editor.toString())
        backspace()
        type(" так ")
        assertEquals("и еслиб так ", editor.toString())
        val next = FakeEditor()
        val nextSession = AutocorrectSession(next) { ru }.also { it.learningEnabled = false }
        for (ch in "и еслиб ") if (ch == ' ') nextSession.onSpace() else nextSession.onLetter(ch.toString())
        assertEquals("и еслиб ", next.toString())
        assertEquals(emptyList<String>(), learned)
        // A misspelling never learned is put right in the next field as before.
        val other = FakeEditor()
        val otherSession = AutocorrectSession(other) { ru }.also { it.learningEnabled = false }
        for (ch in "и ктоб ") if (ch == ' ') otherSession.onSpace() else otherSession.onLetter(ch.toString())
        assertEquals("и кто б ", other.toString())
    }

    /** The same for a pick of the typed word in the strip (#757 review). */
    @Test
    fun `with learning off a picked misspelling learned before stays as typed in the next field`() {
        assertTrue(ru.addUserWord("еслиб", WordSource.UNKNOWN))
        val learned = ArrayList<String>()
        ru.onWordLearned = { word, _, _ -> learned += word }
        session.learningEnabled = false
        type("и еслиб")
        assertFalse("nothing is learned", session.learnTypedPick())
        session.pick("еслиб")
        val next = FakeEditor()
        val nextSession = AutocorrectSession(next) { ru }.also { it.learningEnabled = false }
        for (ch in "и еслиб ") if (ch == ' ') nextSession.onSpace() else nextSession.onLetter(ch.toString())
        assertEquals("и еслиб ", next.toString())
        assertEquals(emptyList<String>(), learned)
    }

    /** The right form picked on the strip teaches nothing of what was typed (#773: "колограм", "нарежте"). */
    @Test
    fun `a misspelling put right by a pick does not become known`() {
        val learned = ArrayList<String>()
        ru.onWordLearned = { word, _, _ -> learned += word }
        for ((typed, right) in listOf("колограм" to "килограмм", "нарежте" to "нарежьте")) {
            type("два $typed")
            session.pick(right) // puts its own space after the word
            assertFalse(typed, ru.isKnown(typed))
        }
        assertEquals("два килограмм два нарежьте ", editor.toString())
        assertTrue("$learned", learned.none { it == "колограм" || it == "нарежте" })
    }

    @Test
    fun `Delete restores the misspelling, and keeping it teaches it once an earlier message kept it too`() {
        type("вобщем ")
        backspace()
        assertEquals("вобщем", editor.toString())
        type(" ")
        assertEquals("вобщем ", editor.toString())
        assertFalse(ru.isKnown("вобщем")) // one undo is not enough (#89)
        ru.personal = PersonalModel("ru").also { it.learnWord(null, "вобщем") } // kept in an earlier message
        type("вобщем ")
        backspace()
        type(" вобщем ")
        assertEquals("вобщем вобщем вобщем ", editor.toString())
    }

    /** Types [text] with the English corrector: what stands in the editor then. */
    private fun english(text: String): String {
        val field = FakeEditor()
        val typing = AutocorrectSession(field) { TestData.corrector("en") }
        for (ch in text) when {
            ch == ' ' -> typing.onSpace()
            ch.isLetter() -> typing.onLetter(ch.toString())
            else -> typing.onSeparator(ch.toString())
        }
        return field.toString()
    }

    /** #921: contractions typed without their apostrophe, in a sentence and at its start. */
    @Test
    fun `an english contraction gets its apostrophe`() {
        assertEquals("Usually I'm late. I don't know, it's fine. ", english("Usually im late. I dont know, it's fine. "))
        assertEquals("I can't. We were well. ", english("I cant. We were well. "))
        assertEquals("The shell's edge ", english("The shell's edge "))
        assertEquals("Shell's edge ", english("Shell's edge "))
    }

    /** Hebrew has a list since #984: put in at the space, two words typed apart stay, and Backspace gives back what was typed. */
    @Test
    fun `a hebrew misspelling is put right, and an undo gives it back`() {
        val he = TestData.corrector("he")
        val out = FakeEditor()
        val s = AutocorrectSession(out) { he }
        fun write(text: String) { for (ch in text) if (ch == ' ') s.onSpace() else s.onLetter(ch.toString()) }
        write("זה כלכך יפה ")
        assertEquals("זה כל כך יפה ", out.toString())
        write("זה כל כך טוב שכלכך ")
        assertEquals("זה כל כך יפה זה כל כך טוב שכל כך ", out.toString())
        s.onBackspace { out.deleteBefore(1) }
        assertEquals("זה כל כך יפה זה כל כך טוב שכלכך", out.toString())
        write(" יפה ")
        assertEquals("זה כל כך יפה זה כל כך טוב שכלכך יפה ", out.toString())
    }
}
