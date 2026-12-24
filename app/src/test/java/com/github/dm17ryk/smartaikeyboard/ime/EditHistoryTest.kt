package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The field's own undo history (#367): steps, how typing joins one, undo and redo. Made-up words throughout. */
class EditHistoryTest {
    private val history = EditHistory()

    /** The field now holds [text], the cursor at its end. */
    private fun see(text: String) = history.observe(FieldState(text, text.length, text.length))

    /** Types [text] one character at a time, the history seeing the field after each. */
    private fun typeEach(start: String, text: String): String {
        var field = start
        for (c in text) { field += c; see(field) }
        return field
    }

    private fun undo(): String? = history.undo()?.target?.text
    private fun redo(): String? = history.redo()?.target?.text

    @Test
    fun `an undo or redo that was not sent leaves the history as it was before it`() {
        fun build() = EditHistory().apply {
            for (t in listOf("", "one", "one two", "one two three")) observe(FieldState(t, t.length, t.length), stepEnds = true)
        }
        /** Every undo, then every redo, as target texts. */
        fun walk(h: EditHistory): List<String?> =
            List(h.undoSteps) { h.undo()?.target?.text } + List(h.redoSteps) { h.redo()?.target?.text }

        val want = walk(build())
        val undone = build()
        val was = undone.present!!
        undone.notSent(undone.undo()!!, was)
        assertEquals(was, undone.present)
        assertEquals(want, walk(undone))

        val redone = build()
        redone.undo()
        val below = redone.present!!
        redone.notSent(redone.redo()!!, below)
        assertEquals(below, redone.present)
        assertEquals(1, redone.redoSteps)
        assertEquals("one two three", redone.redo()?.target?.text)

        // A field that is not where the move started: the history starts afresh from it.
        val other = build()
        val move = other.undo()!!
        other.notSent(move, FieldState("else", 4, 4))
        assertFalse(other.canUndo || other.canRedo)
        assertEquals(FieldState("else", 4, 4), other.present)
    }

    @Test
    fun `a letter typed before the same letter is the one undo and redo change`() {
        history.observe(FieldState("aab", 0, 0))
        history.observe(FieldState("aaab", 1, 1)) // an "a" typed at the start, before the two there
        val undo = history.undo()!!
        assertEquals(TextChange(0, 1, ""), undo.change)
        val redo = history.redo()!!
        assertEquals(TextChange(0, 0, "a"), redo.change)
        // Deleted with Backspace after the last "a": that one comes back, after the cursor's place.
        history.clear()
        history.observe(FieldState("aab", 2, 2))
        history.observe(FieldState("ab", 1, 1))
        assertEquals(TextChange(1, 1, "a"), history.undo()!!.change)
        // Deleted forward from the start: the first comes back.
        history.clear()
        history.observe(FieldState("aab", 0, 0))
        history.observe(FieldState("ab", 0, 0))
        assertEquals(TextChange(0, 0, "a"), history.undo()!!.change)
    }

    @Test
    fun `the change is placed where the keyboard made it, not where the cursor is read after a tap`() {
        // An "a" typed before an "a" (the keyboard's cursor after it: 1), but the first read after it
        // already has the cursor after both (a tap came first): the typed one goes, the one there stays.
        history.observe(FieldState("a", 0, 0))
        history.observe(FieldState("aa", 2, 2), expected = FieldState("aa", 1, 1))
        assertEquals(TextChange(0, 1, ""), history.undo()!!.change)
        // Backspace between two "ш"s, then a tap at the end before the read: it comes back where it was.
        history.clear()
        history.observe(FieldState("шш", 1, 1))
        history.observe(FieldState("ш", 1, 1), expected = FieldState("ш", 0, 0))
        assertEquals(TextChange(0, 0, "ш"), history.undo()!!.change)
    }

    @Test
    fun `the change is the one the keyboard's edits made, and when where they went is unsure and the cursor read says otherwise, history starts afresh`() {
        // The "1" went before the "1" there (a tap reported before the key); a later tap moved the cursor after both.
        history.observe(FieldState("x1", 2, 2))
        history.observe(FieldState("x11", 3, 3), expected = FieldState("x11", 3, 3), made = TextChange(1, 1, "1"))
        assertEquals(TextChange(1, 2, ""), history.undo()!!.change)
        // The tap was on its way while the key was: the keyboard thinks it appended, the cursor read says before.
        history.clear()
        history.observe(FieldState("x1", 2, 2))
        history.observe(FieldState("x11", 2, 2), expected = FieldState("x11", 3, 3), made = TextChange(2, 2, "1"), placementSure = false)
        assertFalse("not guessed: nothing to undo", history.canUndo)
        // A word deleted before a selection, told with the selected text kept: Undo puts back only what went.
        history.clear()
        history.observe(FieldState("шh17vN", 1, 4))
        history.observe(FieldState("h17vN", 0, 3), expected = FieldState("h17vN", 0, 3), made = TextChange(0, 4, "h17"))
        assertEquals(TextChange(0, 0, "ш"), history.undo()!!.change)
        // Unsure, but both tell the same place: kept.
        history.clear()
        history.observe(FieldState("glorp", 5, 5))
        history.observe(FieldState("glorpш", 6, 6), expected = FieldState("glorpш", 6, 6), made = TextChange(5, 5, "ш"), placementSure = false)
        assertTrue(history.canUndo)
    }

    @Test
    fun `where the keyboard's edits went unsure, a change the text alone does not place is never kept`() {
        // A "1" typed while a tap before the "1" there was on its way, then a tap at the start: the cursor
        // read tells nothing, and the text could be either "1". Not guessed, from the text or the cursor.
        history.observe(FieldState("x1", 2, 2))
        history.observe(FieldState("x11", 0, 0), expected = FieldState("x11", 0, 0), made = TextChange(2, 2, "1"), placementSure = false)
        assertFalse("nothing to undo", history.canUndo)
        // A run of the same letters taken away: which of them went is not told either.
        history.clear()
        history.observe(FieldState("глаап", 4, 4))
        history.observe(FieldState("глап", 0, 0), expected = FieldState("глап", 0, 0), made = TextChange(3, 4, ""), placementSure = false)
        assertFalse(history.canUndo)
        // Where the text has one place for the one edit, that place is the one.
        history.clear()
        history.observe(FieldState("x1", 2, 2))
        history.observe(FieldState("xш1", 0, 0), expected = FieldState("xш1", 0, 0), made = TextChange(1, 1, "ш"), placementSure = false)
        assertEquals(TextChange(1, 2, ""), history.undo()!!.change)
    }

    @Test
    fun `where the keyboard's edits went unsure, two of them are never taken for the one change the text shows`() {
        // "2" typed after "x", then "1" typed before "y" while a tap there was on its way: the text shows
        // "21" put in after "x", which one place alone gives, and which neither edit made.
        assertTrue(history.observe(FieldState("x111y", 1, 1)))
        val wentOn = history.observe(
            FieldState("x21111y", 6, 6), expected = FieldState("x21111y", 3, 3), made = TextChange(1, 1, "21"),
            placementSure = false, madeInOne = false,
        )
        assertFalse("started afresh", wentOn)
        assertFalse(history.canUndo)
        // One edit, unsure, that the text has one place for: kept.
        history.clear()
        history.observe(FieldState("x111y", 1, 1))
        assertTrue(history.observe(FieldState("x2111y", 2, 2), expected = FieldState("x2111y", 2, 2), made = TextChange(1, 1, "2"), placementSure = false))
        assertEquals(TextChange(1, 2, ""), history.undo()!!.change)
        // Not explained by the keyboard's edits (the app's): started afresh, and told so.
        history.clear()
        history.observe(FieldState("a far ", 6, 6))
        assertFalse(history.observe(FieldState("a bar ", 6, 6), expected = FieldState("a far ", 6, 6)))
    }

    @Test
    fun `the change undone is the one made, wherever the cursor went since`() {
        // An "a" typed before an "a", then a tap after both: the typed one goes, the one there stays.
        history.observe(FieldState("a", 0, 0))
        history.observe(FieldState("aa", 1, 1))
        history.observe(FieldState("aa", 2, 2))
        assertEquals(TextChange(0, 1, ""), history.undo()!!.change)
        assertEquals(TextChange(0, 0, "a"), history.redo()!!.change)
        // Forward Delete between two "a"s, then a tap at the start: it comes back where it was.
        history.clear()
        history.observe(FieldState("aa", 1, 1))
        history.observe(FieldState("a", 1, 1))
        history.observe(FieldState("a", 0, 0))
        assertEquals(TextChange(1, 1, "a"), history.undo()!!.change)
        // A word typed before the same letters, then a tap at the end: the typed word goes.
        history.clear()
        history.observe(FieldState("ab", 0, 0))
        history.observe(FieldState("aab", 1, 1))
        history.observe(FieldState("abab", 2, 2))
        history.observe(FieldState("abab", 4, 4))
        assertEquals(TextChange(0, 2, ""), history.undo()!!.change)
        assertEquals(TextChange(0, 0, "ab"), history.redo()!!.change)
    }

    @Test
    fun `a change not checked against what the keyboard sent is not an undo step`() {
        history.observe(FieldState("snibbet!", 8, 8))
        // A Delete key event, then the app's Send and text of its own before the read.
        history.observe(FieldState("plonk", 5, 5), expected = null)
        assertFalse("the sent text is not an undo step", history.canUndo)
        assertEquals("plonk", history.present?.text)
        // Unchanged text, not checked either, keeps the history.
        history.observe(FieldState("plonk zib", 9, 9))
        history.observe(FieldState("plonk zib", 3, 3), expected = null)
        assertTrue(history.canUndo)
    }

    @Test
    fun `nothing to undo or redo in a new field`() {
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
        see("")
        assertFalse(history.canUndo)
        assertNull(history.undo())
        assertNull(history.redo())
    }

    @Test
    fun `each typed word with its space is one step`() {
        see("")
        val field = typeEach("", "zorbly quintap ")
        assertEquals("zorbly quintap ", field)
        assertEquals(2, history.undoSteps)
        assertEquals("zorbly ", undo())
        assertEquals("", undo())
        assertFalse(history.canUndo)
        assertEquals(2, history.redoSteps)
        assertEquals("zorbly ", redo())
        assertEquals("zorbly quintap ", redo())
        assertFalse(history.canRedo)
    }

    @Test
    fun `cyrillic and hebrew words are steps too`() {
        see("")
        typeEach("", "бракозябр шлумпа ")
        assertEquals("бракозябр ", undo())
        assertEquals("", undo())
        history.clear()
        see("")
        typeEach("", "שלומפר גדרוש ")
        assertEquals("שלומפר ", undo())
        assertEquals("שלומפר גדרוש ", redo())
    }

    @Test
    fun `fixing letters inside the word being typed stays one step`() {
        see("")
        var field = typeEach("", "wrold")
        repeat(4) { field = field.dropLast(1); see(field) }
        typeEach(field, "orld ")
        assertEquals(1, history.undoSteps)
        assertEquals("", undo())
    }

    @Test
    fun `a correction of the word on space joins the word's step`() {
        see("vel ")
        typeEach("vel ", "fsr")
        see("vel far ") // the corrector put "far " in place of "fsr"
        assertEquals("vel ", undo())
    }

    @Test
    fun `a run of deletes is one step`() {
        see("")
        typeEach("", "plimbo ")
        see("plimbo"); see("plimb"); see("plim")
        assertEquals(2, history.undoSteps)
        assertEquals("plimbo ", undo())
        assertEquals("", undo())
    }

    @Test
    fun `typing after deleting starts a new step`() {
        see("")
        typeEach("", "trundle ")
        see("trundle"); see("trundl")
        typeEach("trundl", "x")
        assertEquals("trundl", undo())
        assertEquals("trundle ", undo())
    }

    @Test
    fun `a step that ends where it began is dropped`() {
        see("glob ")
        see("glob q")
        see("glob ")
        assertEquals("typing a letter and deleting it leaves nothing to undo", 0, history.undoSteps)
    }

    @Test
    fun `a split edit is a step of its own, and typing after it is another`() {
        see("")
        typeEach("", "snorf")
        history.split() // a paste, an emoji, a tool's answer
        see("snorf[pasted]")
        typeEach("snorf[pasted]", "ab")
        assertEquals("snorf[pasted]", undo())
        assertEquals("snorf", undo())
        assertEquals("", undo())
    }

    @Test
    fun `a new edit after undo drops what redo would bring back`() {
        see("")
        typeEach("", "kwip ")
        assertEquals("", undo())
        assertTrue(history.canRedo)
        history.applied(FieldState("", 0, 0))
        see("z")
        assertFalse(history.canRedo)
    }

    @Test
    fun `selection moves alone are not steps, and undo puts the cursor back where it was`() {
        history.observe(FieldState("abc", 3, 3))
        history.observe(FieldState("abc", 1, 1))
        assertFalse(history.canUndo)
        history.observe(FieldState("aXbc", 2, 2))
        val move = history.undo()!!
        assertEquals(FieldState("abc", 1, 1), move.target)
        assertEquals(TextChange(1, 2, ""), move.change)
    }

    @Test
    fun `an edit taken back elsewhere can be redone`() {
        see("vel fsr")
        see("vel far ")
        history.undoneOutside(FieldState("vel fsr", 7, 7), TextChange(4, 8, "fsr")) // Delete-style undo of the correction
        assertTrue(history.canRedo)
        assertEquals("vel far ", redo())
    }

    @Test
    fun `undo after a correction taken back elsewhere takes back the typed word, never the same word after it`() {
        // "fsr " typed before a "fsr" there (styled, say), then corrected to "far ".
        history.observe(FieldState("a fsr", 2, 2))
        history.observe(FieldState("a far fsr", 6, 6), made = TextChange(2, 2, "far "))
        // Undo of the correction, as Delete does: "far " goes back to "fsr", the space with it.
        history.undoneOutside(FieldState("a fsrfsr", 5, 5), TextChange(2, 6, "fsr"))
        val undo = history.undo()!!
        assertEquals(FieldState("a fsr", 2, 2), undo.target)
        assertEquals("the typed \"fsr\" goes, the one after it stays", TextChange(2, 5, ""), undo.change)
        val redo = history.redo()!!
        assertEquals(TextChange(2, 2, "fsr"), redo.change)
        assertEquals("a fsrfsr", redo.target.text)
        assertEquals("a far fsr", redo())
    }

    @Test
    fun `a change taken back elsewhere that does not give the text read starts the history afresh`() {
        see("")
        typeEach("", "plim ")
        history.undoneOutside(FieldState("plim", 4, 4), TextChange(0, 5, "plom"))
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
        assertEquals(FieldState("plim", 4, 4), history.present)
    }

    @Test
    fun `after a restart or an editor action a changed text starts a fresh history`() {
        see("")
        typeEach("", "blorp ")
        history.fieldReplaced()
        see("") // the app sent the message and cleared the field
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
    }

    @Test
    fun `a correction taken back outside the history that brings back the step below it consumes that step`() {
        see("")
        typeEach("", "кто–то")
        history.split() // the corrector's edit, read as a step of its own
        see("кто-то ")
        history.undoneOutside(FieldState("кто–то", 6, 6), TextChange(0, 7, "кто–то")) // Undo of the correction, as Delete does
        assertEquals("the next undo goes further back, not to the same text", "", undo())
        assertFalse(history.canUndo)
        assertEquals("кто–то", redo())
        assertEquals("кто-то ", redo())
        assertFalse(history.canRedo)
    }

    @Test
    fun `an editor action that leaves the text as it was replaces nothing`() {
        see("")
        typeEach("", "blorp ")
        history.fieldReplaced() // a search: the app keeps the text
        see("blorp ") // read right after the action: unchanged
        typeEach("blorp ", "zint ")
        assertTrue(history.canUndo)
        assertEquals("the word typed after it is a step of its own", "blorp ", undo())
        assertEquals("", undo())
    }

    @Test
    fun `the app emptying the field itself starts a fresh history`() {
        see("")
        typeEach("", "glorp snibbet ")
        // The app's own Send button cleared the field: the keyboard's edits left its text there.
        history.observe(FieldState("", 0, 0), expected = FieldState("glorp snibbet ", 14, 14))
        assertFalse("the sent message is not an undo step", history.canUndo)
        assertFalse(history.canRedo)
        typeEach("", "vremble ")
        assertEquals("", undo())
        assertFalse(history.canUndo)
    }

    @Test
    fun `a field found empty after edits the keyboard cannot tell is the app's clear`() {
        see("")
        typeEach("", "glorp ")
        history.observe(FieldState("", 0, 0), expected = null)
        assertFalse(history.canUndo)
    }

    @Test
    fun `the keyboard deleting the whole text is an undo step`() {
        see("")
        typeEach("", "plimbo ")
        history.observe(FieldState("", 0, 0), expected = FieldState("", 0, 0))
        assertEquals("plimbo ", undo())
    }

    @Test
    fun `text the app put in or took away starts afresh`() {
        see("")
        typeEach("", "glorp ")
        // The keyboard typed "s"; the app put an emoji in before it: never taken away by Undo (#381).
        history.observe(FieldState("glorp 🦄s", 9, 9), expected = FieldState("glorp s", 7, 7))
        assertFalse(history.canUndo)
        history.observe(FieldState("glorp 🦄sn", 10, 10))
        assertEquals("glorp 🦄s", undo())
        assertFalse(history.canUndo)
        redo()
        // The app took text away: it never comes back.
        history.observe(FieldState("p 🦄sn", 6, 6), expected = FieldState("glorp 🦄sn", 10, 10))
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
    }

    @Test
    fun `a cursor the user moved ends the step, even with the text unchanged`() {
        see("")
        typeEach("", "qwip")
        history.observe(FieldState("qwip", 0, 0), expected = FieldState("qwip", 4, 4))
        history.observe(FieldState("xqwip", 1, 1))
        assertEquals("qwip", undo())
        assertEquals("", undo())
    }

    @Test
    fun `a step ends where told, even with the text unchanged`() {
        see("")
        typeEach("", "qwip")
        history.observe(FieldState("qwip", 4, 4), stepEnds = true)
        history.observe(FieldState("qwipz", 5, 5))
        assertEquals("qwip", undo())
    }

    @Test
    fun `an ended step takes nothing more in, and the change after it starts the next`() {
        see("")
        typeEach("", "qwip")
        history.observe(FieldState("qwip", 1, 3)) // "wi" selected
        history.endStep()
        history.observe(FieldState("qxp", 2, 2)) // typed over
        history.observe(FieldState("qxyp", 3, 3)) // and on
        assertEquals("the selection comes back with the text", FieldState("qwip", 1, 3), history.undo()?.target)
        assertEquals("", undo())
    }

    @Test
    fun `a field the editor did not follow starts afresh`() {
        see("")
        typeEach("", "dweem ")
        history.undo()
        history.applied(FieldState("something else", 0, 0))
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
        history.applied(null)
        assertNull(history.present)
    }

    @Test
    fun `old steps fall off past the limit`() {
        val small = EditHistory(maxSteps = 3)
        var text = ""
        small.observe(FieldState(text, 0, 0))
        repeat(6) { text += "w$it "; small.observe(FieldState(text, text.length, text.length)) }
        assertEquals(3, small.undoSteps)
    }

    @Test
    fun `the change between two texts keeps surrogate pairs whole`() {
        assertEquals(TextChange(3, 3, "bb "), TextChange.between("aa ", "aa bb "))
        assertEquals(TextChange(0, 3, ""), TextChange.between("xyz", ""))
        // 😀 (D83D DE00) to 😁 (D83D DE01): the whole emoji is replaced, not half of it.
        assertEquals(TextChange(2, 4, "😁"), TextChange.between("a 😀", "a 😁"))
        // 😀😀 to 😁😀 from the end: the shared low half is not taken as the suffix.
        assertEquals(TextChange(0, 2, "😁"), TextChange.between("😀😀", "😁😀"))
        assertEquals(TextChange(5, 5, ""), TextChange.between("same!", "same!"))
    }
}
