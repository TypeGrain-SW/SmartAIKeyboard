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
        history.undoneOutside(FieldState("vel fsr", 7, 7)) // Delete-style undo of the correction
        assertTrue(history.canRedo)
        assertEquals("vel far ", redo())
    }

    @Test
    fun `after a restart or an editor action the next change starts a fresh history`() {
        see("")
        typeEach("", "blorp ")
        history.fieldReplaced()
        see("blorp ") // unchanged: the history stays
        assertTrue(history.canUndo)
        see("") // the app sent the message and cleared the field
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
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
