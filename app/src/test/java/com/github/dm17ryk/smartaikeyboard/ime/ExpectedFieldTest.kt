package com.github.dm17ryk.smartaikeyboard.ime

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The field as the keyboard's own edits leave it (#367), worked out the way the editor does them: the
 * history takes a field found empty for the keyboard's doing only when these edits emptied it.
 */
class ExpectedFieldTest {
    /** The field's clock, in milliseconds: it stands still unless a test moves it. */
    private var now = 0L
    private val field = ExpectedField { now }

    private fun read(text: String, start: Int = text.length, end: Int = start) = field.read(FieldState(text, start, end))

    @Test
    fun `nothing is known before the first read`() {
        field.fieldStarted()
        field.committed("x", 1)
        assertNull(field.state)
        read("")
        field.committed("x", 1)
        assertEquals(FieldState("x", 1, 1), field.state)
    }

    @Test
    fun `the change the keyboard's edits made is kept where they made it`() {
        field.fieldStarted()
        read("a", 0)
        field.committed("a", 1)
        assertEquals("before the \"a\" there, not after it", TextChange(0, 0, "a"), field.change)
        field.committed("ш", 1)
        assertEquals(TextChange(0, 0, "aш"), field.change)
        read("aшa", 3)
        assertNull("each read starts it again", field.change)
        field.composed("гл", 1)
        field.composed("глорп", 1)
        assertEquals(TextChange(3, 3, "глорп"), field.change)
        field.unknown()
        assertNull(field.change)
    }

    @Test
    fun `a selection the keyboard did not make moves where its next edit goes`() {
        field.fieldStarted()
        read("x1")
        // A tap between "x" and "1", reported before the next key: the "1" typed goes before the "1" there.
        field.selectionReported(1, 1)
        field.committed("1", 1)
        assertEquals(FieldState("x11", 2, 2), field.state)
        assertEquals(TextChange(1, 1, "1"), field.change)
        assertTrue(field.placementSure)
        // The editor's report of that edit is the keyboard's own: nothing moves.
        field.selectionReported(2, 2)
        assertEquals(FieldState("x11", 2, 2), field.state)
        assertTrue(field.placementSure)
    }

    @Test
    fun `composing text reported where the keyboard's edits left none makes what edits do with it unknown`() {
        field.fieldStarted()
        read("глорп")
        field.composed("x", 1)
        field.finishedComposing() // the editor says yes and keeps "x" composing
        field.selectionReported(6, 6, 5, 6)
        field.deleteKey() // with a selection, the editor may delete only the composing text
        assertNull("a Delete over composing text the keyboard thought ended is not known", field.state)
        // A late report of an earlier edit (more of the keyboard's edits on their way) tells nothing.
        field.fieldStarted()
        read("глорп")
        field.composed("x", 1)
        field.committed("xy", 1)
        field.selectionReported(6, 6, 5, 6)
        field.selectionReported(7, 7)
        assertEquals(FieldState("глорпxy", 7, 7), field.state)
        assertTrue(field.composingKnownNow)
    }

    @Test
    fun `composing text an editor kept against finishComposingText is not believed ended until a report shows none`() {
        field.fieldStarted()
        read("глорп")
        // The app made its own composing text, or the editor kept the keyboard's: either may do it again.
        field.selectionReported(5, 5, 0, 5)
        assertFalse(field.composingKnownNow)
        field.finishedComposing() // the editor says yes, and may keep it
        field.deleted(1, 0) // goes before composing text the editor kept: nothing at all may go
        assertNull("a delete next to composing text that may still be there is not known", field.state)
        read("глорп")
        field.regionSet(5, 5)
        field.committed("x", 1)
        assertNull("nor an insert, which goes in place of that composing text", field.state)
        // A report with no composing text, once the keyboard's edits arrived: the editor holds none now.
        read("глорпx")
        field.selectionReported(6, 6)
        assertTrue(field.composingKnownNow)
        field.deleted(1, 0)
        assertEquals(FieldState("глорп", 5, 5), field.state)
    }

    @Test
    fun `a selection reported outside the text the keyboard's edits left shows the field changed elsewhere`() {
        field.fieldStarted()
        read("")
        assertFalse(field.changedElsewhere)
        // The app wrote "bת1" and put the cursor after it: that text the keyboard never saw.
        assertTrue(field.selectionReported(3, 3))
        assertTrue(field.changedElsewhere)
        // Even when the app empties the field again before it is read, the read starts it again.
        read("")
        assertFalse(field.changedElsewhere)
        read("ab")
        field.selectionReported(1, 1)
        assertFalse("a tap inside the text tells nothing of it", field.changedElsewhere)
    }

    @Test
    fun `a selection past anything the keyboard's edits can have written shows the field changed, its text known or not`() {
        field.fieldStarted()
        read("")
        // A cursor key: what the editor did with it is not known, but it wrote nothing.
        keyEventSent(field, android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        assertNull(field.state)
        field.selectionReported(0, 0)
        assertFalse(field.changedElsewhere)
        // The app wrote a draft and put the cursor after it.
        field.selectionReported(5, 5)
        assertTrue(field.changedElsewhere)
        // An insert that went somewhere makes the text that much longer, no more.
        read("ab")
        keyEventSent(field, android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        field.committed("xy", 1)
        field.selectionReported(4, 4)
        assertFalse(field.changedElsewhere)
        field.selectionReported(5, 5)
        assertTrue(field.changedElsewhere)
        // After an edit that may put in any text (an editor action), no selection tells.
        read("")
        field.unknown()
        field.selectionReported(5, 5)
        assertFalse(field.changedElsewhere)
    }

    @Test
    fun `composing text the editor ended is known gone from a report that also moved the cursor`() {
        field.fieldStarted()
        read("глорп")
        field.selectionReported(5, 5, 0, 5) // the app's own composing text
        assertFalse(field.composingKnownNow)
        // The editor ends it and moves the cursor in one batch: one report, no composing text in it.
        assertTrue(field.selectionReported(2, 2))
        assertTrue(field.composingKnownNow)
        field.committed("x", 1)
        assertEquals(FieldState("глxорп", 3, 3), field.state)
    }

    @Test
    fun `a report with the text not known still shows the app's composing text ended`() {
        field.fieldStarted()
        read("глорп")
        field.selectionReported(5, 5, 0, 5) // the app's own composing text
        assertFalse(field.composingKnownNow)
        keyEventSent(field, android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        assertNull(field.state)
        // The editor ends the composing text as the cursor goes left; the report comes before the next read.
        field.selectionReported(4, 4)
        assertTrue(field.composingKnownNow)
        read("глорп", 4)
        field.committed("x", 1)
        assertEquals(FieldState("глорxп", 5, 5), field.state)
    }

    @Test
    fun `composing text the keyboard did not make shows the field changed, the cursor where it was or not`() {
        field.fieldStarted()
        read("")
        // The app put a draft back as composing text, the cursor at its start: the selection did not move.
        assertFalse(field.selectionReported(0, 0, 0, 4))
        assertTrue(field.changedElsewhere)
        // Composing text past all the keyboard's edits can have written, the text not known.
        read("")
        keyEventSent(field, android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        field.selectionReported(0, 0, 0, 4)
        assertTrue(field.changedElsewhere)
        // The keyboard's own composing text, reported as it made it: nothing changed elsewhere.
        field.fieldStarted()
        read("ab")
        field.composed("cd", 1)
        field.selectionReported(4, 4, 2, 4)
        assertFalse(field.changedElsewhere)
        assertEquals(FieldState("abcd", 4, 4), field.state)
    }

    @Test
    fun `cut with nothing selected takes nothing away, and is not known where the selection is unsure`() {
        field.fieldStarted()
        read("плим")
        field.contextMenuAction(android.R.id.cut)
        assertEquals("the editor cuts nothing", FieldState("плим", 4, 4), field.state)
        assertFalse("a letter the app took meanwhile is not the cut's", field.explains(FieldState("пли", 3, 3)))
        // A tap moved the selection while an edit was on its way: what is selected now is not sure.
        read("плим")
        field.committed("x", 1)
        field.selectionReported(2, 2)
        field.contextMenuAction(android.R.id.cut)
        assertNull(field.state)
        field.contextMenuAction(android.R.id.copy)
        assertNull(field.state)
    }

    @Test
    fun `a delete before a selection is told as the text it took, never with the selection kept`() {
        field.fieldStarted()
        // The second "a" selected (styled, say): a word delete takes the first one, before the selection.
        read("aa", 1, 2)
        field.deleted(1, 0)
        assertEquals(FieldState("a", 0, 1), field.state)
        assertEquals("the first \"a\" went, not the selected one", TextChange(0, 1, ""), field.change)
        assertTrue(field.placementSure)
        // Text after it too: two places, which one change cannot tell apart from the selection between.
        field.fieldStarted()
        read("шaaш", 2, 3)
        field.deleted(1, 1)
        assertEquals(FieldState("шa", 1, 2), field.state)
        assertFalse("where the edits went is not one change", field.placementSure)
    }

    @Test
    fun `edits in two places since the read leave where they went unsure`() {
        field.fieldStarted()
        read("глорп")
        field.deleted(1, 0) // "глор"
        field.selectionSet(0, 0)
        field.committed("x", 1) // "xглор": a text between the two that neither touched
        assertEquals(FieldState("xглор", 1, 1), field.state)
        assertFalse(field.placementSure)
        // One place after another, touching: one change, and sure.
        read("глорп")
        field.deleted(1, 0)
        field.committed("x", 1)
        assertEquals(TextChange(4, 5, "x"), field.change)
        assertTrue(field.placementSure)
    }

    @Test
    fun `the change tells whether one edit of the keyboard's made it`() {
        field.fieldStarted()
        read("x111y", 1)
        field.committed("2", 1)
        assertTrue(field.madeInOne)
        field.committed("1", 1)
        assertFalse("two edits, even next to each other", field.madeInOne)
        assertEquals(TextChange(1, 1, "21"), field.change)
        read("x21111y", 3)
        assertFalse("none since the read", field.madeInOne)
    }

    @Test
    fun `a report of a selection the keyboard's edits made before the last read may be a tap there`() {
        field.fieldStarted()
        read("111", 1)
        field.committed("1", 1) // the editor's report of (2, 2) is on its way
        field.unknown() // Left twice, as key events
        read("1111", 0) // read before any report came
        // A tap at 2: the report cannot be told from the late one of the "1" typed, so it is not taken for it.
        assertTrue("the next key reads the field first", field.selectionReported(2, 2))
        assertEquals(FieldState("1111", 2, 2), field.state)
        assertFalse(field.placementSure)
        // With other letters, the text alone tells nothing either: the next key goes where the tap went.
        field.fieldStarted()
        read("глп", 1)
        field.committed("x", 1)
        field.unknown()
        read("гxлп", 0)
        assertTrue(field.selectionReported(2, 2))
        field.committed("ш", 1)
        assertEquals(FieldState("гxшлп", 3, 3), field.state)
        // A report of what the read saw: all came, and older ones no longer stand for the keyboard's.
        field.fieldStarted()
        read("111", 1)
        field.committed("1", 1)
        field.unknown()
        read("1111", 0)
        assertFalse(field.selectionReported(0, 0))
        assertTrue(field.placementSure)
        assertTrue("a tap at 2 after that is a tap", field.selectionReported(2, 2))
    }

    @Test
    fun `a selection moved while the keyboard's edit is on its way leaves where it went unsure`() {
        field.fieldStarted()
        read("x1")
        field.committed("1", 1) // sent before the tap's report came
        field.selectionReported(2, 2) // the tap went first: the editor put the "1" at 1
        assertFalse(field.placementSure)
        read("x11", 2)
        assertTrue("a read starts again", field.placementSure)
    }

    @Test
    fun `a report of an older state of the keyboard's is late only while newer ones are still to come`() {
        field.fieldStarted()
        read("a ")
        field.composed("f", 1)
        field.composed("fs", 1)
        field.composed("fsr", 1)
        assertEquals(3, field.openStates)
        assertFalse(field.selectionReported(3, 3, 2, 3, wordOpen = true))
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
        assertEquals("it and those before it leave the list", 2, field.openStates)
        assertEquals("the field stays as the keyboard's edits leave it", FieldState("a fsr", 5, 5), field.state)
        assertFalse(field.selectionReported(5, 5, 2, 5, wordOpen = true))
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals(0, field.openStates)
        // The newest one reported: the same report again is a tap there, as one in front of the word is.
        assertTrue(field.selectionReported(3, 3))
        assertEquals(ExpectedField.Report.OTHER, field.lastReport)
        assertTrue(field.selectionReported(2, 2))
        assertEquals(ExpectedField.Report.OTHER, field.lastReport)
    }

    @Test
    fun `a late report of a selection alone leaves its state for the composing text reported next`() {
        // An editor that reports the composing text in a second call, the reports a key behind.
        field.fieldStarted()
        read("a ")
        field.composed("f", 1)
        field.composed("fs", 1)
        field.composed("fsr", 1)
        assertFalse(field.selectionReported(3, 3, wordOpen = true))
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
        assertEquals("the state stays for its composing text", 3, field.openStates)
        assertFalse(field.selectionReported(3, 3, 2, 3, wordOpen = true))
        assertEquals("not taken for a tap", ExpectedField.Report.LATE, field.lastReport)
        assertEquals(2, field.openStates)
        assertFalse(field.selectionReported(5, 5, wordOpen = true))
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals("the newest settles them all", 0, field.openStates)
        assertEquals(FieldState("a fsr", 5, 5), field.state)
        // The same with the states from before a read.
        field.composed("fsrx", 1)
        field.composed("fsrxy", 1)
        read("a fsrxy")
        assertTrue(field.selectionReported(6, 6, wordOpen = true))
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
        assertTrue(field.selectionReported(6, 6, 2, 6, wordOpen = true))
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
        assertEquals(FieldState("a fsrxy", 7, 7), field.state)
    }

    @Test
    fun `a late report of a state from before the read keeps the newer ones and the field`() {
        field.fieldStarted()
        read("a")
        field.committed(" ", 1)
        read("a ") // before the editor's report of the space came
        field.composed("f", 1)
        assertTrue("the history still ends its step there", field.selectionReported(2, 2, wordOpen = true))
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
        assertEquals(FieldState("a f", 3, 3), field.state)
        assertFalse(field.placementSure)
        assertFalse(field.selectionReported(3, 3, 2, 3, wordOpen = true))
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        assertTrue("the composing text reported is the keyboard's", field.composingKnownNow)
        // The newest state, reported only after the read: the keyboard's own, not late.
        read("a f")
        field.finishedComposing()
        field.composed("x", 1)
        read("a fx")
        field.selectionReported(4, 4, 3, 4, wordOpen = true)
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
    }

    @Test
    fun `the states a Delete and the edits after it left before a read are late reports of the keyboard's own (#783)`() {
        // "on", Space, Delete, Space, "t", the reports coming only now: the Space's, the Delete's, the second Space's.
        field.fieldStarted()
        read("on")
        field.committed(" ", 1)
        assertTrue(field.beforeDelete("on ", whole = true))
        field.deleteKey()
        field.committed(" ", 1) // the text not known: where it went is read
        read("on ")
        field.composed("t", 1)
        assertEquals("three from before the read, and the letter", 4, field.openStates)
        for ((cursor, what) in listOf(3 to "the first Space", 2 to "the Delete", 3 to "the second Space")) {
            field.selectionReported(cursor, cursor, wordOpen = true)
            assertEquals(what, ExpectedField.Report.LATE, field.lastReport)
        }
        field.selectionReported(4, 4, 3, 4, wordOpen = true)
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals(0, field.openStates)
        // The reports in time: each the keyboard's own, nothing left to wait for.
        field.fieldStarted()
        read("on")
        field.committed(" ", 1)
        field.selectionReported(3, 3)
        assertTrue(field.beforeDelete("on ", whole = true))
        field.deleteKey()
        field.selectionReported(2, 2)
        field.committed(" ", 1)
        read("on ")
        assertEquals(0, field.openStates)
        field.selectionReported(3, 3)
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
    }

    @Test
    fun `a word ended where it was typed is a state of its own, so its late composing report tells nothing`() {
        // "beautifull" corrected to one letter less, and the space makes up for it: the same selection.
        field.fieldStarted()
        read("a ")
        field.composed("beautifull", 1)
        field.committed("beautiful ", 1)
        read("a beautiful ")
        field.composed("d", 1)
        field.selectionReported(12, 12, 2, 12, wordOpen = true)
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
        assertTrue("not composing text the editor kept", field.composingKnownNow)
        field.composed("da", 1)
        assertEquals(FieldState("a beautiful da", 14, 14), field.state)
        // Finished where it is: the report of that is the keyboard's, the one before it late.
        field.fieldStarted()
        read("a ")
        field.composed("fsr", 1)
        field.finishedComposing()
        field.selectionReported(5, 5, 2, 5, wordOpen = true)
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(5, 5, wordOpen = true)
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals(0, field.openStates)
    }

    @Test
    fun `with no word being typed no report is late`() {
        field.fieldStarted()
        read("a")
        field.committed(" ", 1)
        field.committed("b", 1)
        read("a b") // before the reports of " " and "b" came
        assertTrue("the step ends there", field.selectionReported(2, 2))
        assertEquals("the keyboard takes it as a move, as a tap", ExpectedField.Report.OTHER, field.lastReport)
        assertEquals("the field as the keyboard's edits leave it stays", FieldState("a b", 3, 3), field.state)
        field.selectionReported(3, 3)
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        // The same report with a word being typed is late.
        field.fieldStarted()
        read("a")
        field.committed(" ", 1)
        field.composed("b", 1)
        read("a b")
        field.selectionReported(2, 2, wordOpen = true)
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
    }

    @Test
    fun `with no word being typed a report of an older state is late when the cursor is found where the edits left it (#772)`() {
        // As in the test above: the field read before the reports of " " and "b" came.
        field.fieldStarted()
        read("a")
        field.committed(" ", 1)
        field.committed("b", 1)
        read("a b")
        var asked = 0
        field.selectionReported(2, 2) { asked++; true }
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
        assertEquals("asked once", 1, asked)
        assertEquals("the field as the keyboard's edits leave it stays", FieldState("a b", 3, 3), field.state)
        field.selectionReported(3, 3) { asked++; true }
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals("never asked for the newest", 1, asked)
        // The cursor found elsewhere: the report is taken as a move, as a tap there.
        field.fieldStarted()
        read("a")
        field.committed(" ", 1)
        field.committed("b", 1)
        read("a b")
        assertTrue("the step ends there", field.selectionReported(2, 2) { false })
        assertEquals(ExpectedField.Report.OTHER, field.lastReport)
    }

    @Test
    fun `a late report's composing text is the keyboard's own when that older state had it (#772)`() {
        field.fieldStarted()
        read("a ")
        field.composed("f", 1)
        field.composed("fs", 1)
        field.composed("fsr", 1)
        field.selectionReported(3, 3, 2, 3, wordOpen = true)
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
        assertTrue("the composing text of \"f\": the keyboard's", field.lateComposingOurs)
        field.selectionReported(4, 4, wordOpen = true) // a selection alone, its composing text to come
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
        assertFalse("no composing text reported", field.lateComposingOurs)
        field.selectionReported(5, 5, 2, 5, wordOpen = true)
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        assertFalse("only a late report is told so", field.lateComposingOurs)
    }

    @Test
    fun `a report of a state from before the read that a newer one looks like is the older one, late (#858)`() {
        field.fieldStarted()
        read("привет ")
        field.composed("м", 1)
        read("привет м") // right before Delete; the report of "м" is still to come
        field.composed("", 1) // Delete takes the letter
        field.composed("г", 1) // and a letter typed at once leaves the same selection and composing text as "м"
        field.selectionReported(8, 8, 7, 8, wordOpen = true)
        assertEquals("the report of \"м\"", ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(7, 7, wordOpen = true)
        assertEquals("the report of the Delete", ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(8, 8, 7, 8, wordOpen = true)
        assertEquals("the report of \"г\"", ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals(FieldState("привет г", 8, 8), field.state)
    }

    @Test
    fun `reports of a letter Undo took, split in two and late, are told from the letter typed again (#858)`() {
        field.fieldStarted()
        read("a far ")
        field.composed("x", 1)
        read("a far x") // Undo reads first; the report of "x" is still to come, its selection and its composing text apart
        field.finishedComposing()
        field.selectionSet(6, 7)
        field.committed("", 1)
        read("a far ")
        field.selectionReported(7, 7)
        assertEquals("past the end of the text: late, no tap", ExpectedField.Report.LATE, field.lastReport)
        field.composed("t", 1)
        field.selectionReported(7, 7, 6, 7, wordOpen = true)
        assertEquals("the second half of the report of \"x\"", ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(6, 6, wordOpen = true)
        assertEquals("the report of the Undo", ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(7, 7, 6, 7, wordOpen = true)
        assertEquals("the report of \"t\"", ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals(FieldState("a far t", 7, 7), field.state)
    }

    @Test
    fun `the selection alone of the last state from before the read, nothing sent since, is the field as it is and no move (#858)`() {
        field.fieldStarted()
        read("привет ")
        field.composed("дел", 1)
        field.composed("дела", 1)
        read("привет дела") // a pause: the reports of both, each in two calls, are still to come
        field.selectionReported(10, 10, wordOpen = true)
        field.selectionReported(10, 10, 7, 10, wordOpen = true)
        assertEquals("the report of \"дел\"", ExpectedField.Report.LATE, field.lastReport)
        assertFalse("the field as it is now: not moved", field.selectionReported(11, 11, wordOpen = true))
        assertEquals("its selection alone", ExpectedField.Report.NEWEST, field.lastReport)
        assertFalse(field.selectionReported(11, 11, 7, 11, wordOpen = true))
        assertEquals("its composing text", ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals(FieldState("привет дела", 11, 11), field.state)
        assertEquals(7 to 11, field.composing)
    }

    @Test
    fun `the selection alone of the only state from before the read, nothing sent since, is no move (#858)`() {
        field.fieldStarted()
        read("")
        field.composed("м", 1)
        read("м") // a pause before Delete: the report of "м", in two calls, is still to come
        assertFalse("the field as it is now: not moved", field.selectionReported(1, 1, wordOpen = true))
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        field.selectionReported(1, 1, 0, 1, wordOpen = true)
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals(FieldState("м", 1, 1), field.state)
        assertEquals(0 to 1, field.composing)
    }

    /**
     * "hello ", Delete takes the space, the word picked up and typed on ("hellox", "helloxy"), then a read (the
     * history's snapshot) with every report still to come (#858, Codex on #869).
     */
    private fun deleteThenTypeThenRead(readBetween: Boolean) {
        field.fieldStarted()
        read("hello ")
        checkedDelete("hello ")
        if (readBetween) read("hello") else field.cursorRead(5)
        field.batchStarted()
        field.deleted(5, 0)
        field.composed("hellox", 1)
        field.batchEnded()
        field.composed("helloxy", 1)
        read("helloxy")
    }

    @Test
    fun `the states of a Delete key event and of the letters typed after it stay in the order sent through a read (#858)`() {
        deleteThenTypeThenRead(readBetween = false)
        field.selectionReported(5, 5, wordOpen = true)
        assertEquals("the report of the Delete", ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(6, 6, wordOpen = true)
        assertEquals("the selection of \"hellox\" alone, its composing text to come", ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(6, 6, 0, 6, wordOpen = true)
        assertEquals("the report of \"hellox\"", ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(7, 7, 0, 7, wordOpen = true)
        assertEquals("the report of \"helloxy\"", ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals(FieldState("helloxy", 7, 7), field.state)
        assertEquals(0 to 7, field.composing)
        assertEquals(0, field.openStates)
    }

    @Test
    fun `the same with each report in one call (#858)`() {
        deleteThenTypeThenRead(readBetween = false)
        for ((report, what) in listOf(Triple(5, -1, -1) to "the Delete", Triple(6, 0, 6) to "\"hellox\"")) {
            field.selectionReported(report.first, report.first, report.second, report.third, wordOpen = true)
            assertEquals(what, ExpectedField.Report.LATE, field.lastReport)
        }
        field.selectionReported(7, 7, 0, 7, wordOpen = true)
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals(0, field.openStates)
    }

    @Test
    fun `the same with a read between the Delete and the letters (#858)`() {
        deleteThenTypeThenRead(readBetween = true)
        field.selectionReported(5, 5, wordOpen = true)
        assertEquals("the report of the Delete", ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(6, 6, wordOpen = true)
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(6, 6, 0, 6, wordOpen = true)
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(7, 7, 0, 7, wordOpen = true)
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals(FieldState("helloxy", 7, 7), field.state)
    }

    @Test
    fun `without a read the report of the Delete still settles only what was sent before it (#858)`() {
        field.fieldStarted()
        read("hello ")
        checkedDelete("hello ")
        field.cursorRead(5)
        field.batchStarted()
        field.deleted(5, 0)
        field.composed("hellox", 1)
        field.batchEnded()
        field.composed("helloxy", 1)
        field.selectionReported(5, 5, wordOpen = true)
        assertEquals("the report of the Delete", ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(6, 6, 0, 6, wordOpen = true)
        assertEquals("the report of \"hellox\"", ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(7, 7, 0, 7, wordOpen = true)
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals(0, field.openStates)
    }

    @Test
    fun `with the text not known a move leaves the cursor read not known, and a tap where it was is a move (#858)`() {
        field.fieldStarted()
        read("hello ")
        checkedDelete("hello ")
        field.cursorRead(5)
        assertEquals(5, field.cursor)
        field.selectionReported(5, 5)
        assertEquals("the report of the Delete", ExpectedField.Report.NEWEST, field.lastReport)
        field.selectionReported(2, 2) // a tap
        assertEquals(ExpectedField.Report.OTHER, field.lastReport)
        assertNull("where the tap put the cursor is the editor's to tell", field.cursor)
        field.committed("x", 1)
        field.selectionReported(3, 3)
        field.selectionReported(6, 6) // a tap right where "x" would be, typed at the cursor read before
        assertEquals("a tap, not the report of \"x\"", ExpectedField.Report.OTHER, field.lastReport)
    }

    @Test
    fun `a report of a Delete key event's state not in within OPEN_MS is not taken for it (#858)`() {
        val open = 2_000L // ExpectedField.OPEN_MS
        for (wait in listOf(open, open + 1)) {
            now = 0L
            field.fieldStarted()
            read("hello ")
            checkedDelete("hello ")
            field.cursorRead(5)
            field.batchStarted()
            field.deleted(5, 0)
            field.composed("hellox", 1)
            field.batchEnded()
            now += wait
            field.selectionReported(5, 5, wordOpen = true)
            val expected = if (wait <= open) ExpectedField.Report.LATE else ExpectedField.Report.OTHER
            assertEquals("no report for $wait ms, then the Delete's place: a tap once the reports are overdue", expected, field.lastReport)
        }
    }

    /**
     * "привет. " (or [text] with the cursor at [cursor], right after it), two Delete key events take ". ", and a letter is
     * typed on the word before the cursor, picked up at the cursor read: "приветг" composing, every report still to come.
     */
    private fun twoDeletesThenLetter(text: String = "привет. ", cursor: Int = text.length) {
        field.fieldStarted()
        read(text, cursor)
        checkedDelete(text.substring(0, cursor))
        checkedDelete(text.substring(0, cursor - 1))
        field.cursorRead(cursor - 2)
        field.batchStarted()
        field.deleted(cursor - 2, 0)
        field.composed("приветг", 1)
        field.batchEnded()
    }

    @Test
    fun `a Delete key event's report is told from the letter typed after it at the same place by its composing text (#877)`() {
        // The first Delete left the cursor where the letter after the second one leaves it, nothing composing: its report
        // is the Delete's, sent first, not the letter's selection alone. The second Delete's report comes after it.
        twoDeletesThenLetter()
        field.selectionReported(7, 7, wordOpen = true)
        assertEquals("the first Delete's", ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(6, 6, wordOpen = true)
        assertEquals("the second Delete's, no move", ExpectedField.Report.LATE, field.lastReport)
        assertEquals("the cursor read stays", 7, field.cursor)
        field.selectionReported(7, 7, 0, 7, wordOpen = true)
        assertEquals("the letter's", ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals(0, field.openStates)
    }

    @Test
    fun `the report of the letter after Delete key events settles them, so a tap where they left the cursor is a move (#877)`() {
        // The editor merged the Deletes' reports into the letter's.
        twoDeletesThenLetter()
        field.selectionReported(7, 7, 0, 7, wordOpen = true)
        assertEquals(ExpectedField.Report.NEWEST, field.lastReport)
        field.selectionReported(6, 6, wordOpen = true)
        assertEquals("a tap where the second Delete left the cursor", ExpectedField.Report.OTHER, field.lastReport)
    }

    @Test
    fun `the report of the field as the last Delete left it settles the Deletes before it, so a tap where they left the cursor is a move (#877)`() {
        // "привет. |мир": the cursor read after the second Delete, its report in, the first one's merged into it.
        field.fieldStarted()
        read("привет. мир", 8)
        checkedDelete("привет. ")
        checkedDelete("привет.")
        field.cursorRead(6)
        field.selectionReported(6, 6, wordOpen = true)
        assertEquals("where the keyboard's edits leave it", ExpectedField.Report.NEWEST, field.lastReport)
        field.selectionReported(7, 7, wordOpen = true)
        assertEquals("a tap where the first Delete left the cursor", ExpectedField.Report.OTHER, field.lastReport)
    }

    @Test
    fun `a late Delete's report settles the edits sent before it, so a tap where one left the cursor is a move (#877)`() {
        // "ab|zz", "cd " typed, two Delete key events: the report of "cd " merged into the first Delete's.
        field.fieldStarted()
        read("abzz", 2)
        field.committed("cd ", 1)
        checkedDelete("abcd ")
        checkedDelete("abcd")
        field.selectionReported(4, 4)
        field.selectionReported(5, 5)
        assertEquals("a tap where \"cd \" left the cursor", ExpectedField.Report.OTHER, field.lastReport)
    }

    @Test
    fun `a state the keyboard's edits leave again after a Delete key event is reported again (#877)`() {
        // "a", "b", Delete, "b" again at the cursor read: three reports, the second "b" the newest.
        field.fieldStarted()
        read("a")
        field.committed("b", 1)
        checkedDelete("ab")
        field.cursorRead(1)
        field.committed("b", 1)
        field.selectionReported(2, 2, wordOpen = true)
        assertEquals("the first \"b\"'s", ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(1, 1, wordOpen = true)
        assertEquals("the Delete's", ExpectedField.Report.LATE, field.lastReport)
        field.selectionReported(2, 2, wordOpen = true)
        assertEquals("the second \"b\"'s", ExpectedField.Report.NEWEST, field.lastReport)
        assertEquals(2, field.cursor)
    }

    @Test
    fun `a batch leaves one state, none when it ends where it began`() {
        field.fieldStarted()
        read("hello ")
        // A comma takes the place of the space before it: 6, 5, 6 again, in one batch. The editor reports
        // a change only, so nothing: no state is to wait for a report.
        field.batchStarted()
        field.deleted(1, 0)
        field.committed(",", 1)
        field.batchEnded()
        assertEquals(0, field.openStates)
        // Two edits in a batch: the editor reports where the batch ends, not each of them.
        field.batchStarted()
        field.committed(" ", 1)
        field.batchStarted()
        field.committed("x", 1)
        field.batchEnded()
        assertEquals("not before the outermost batch ends", 0, field.openStates)
        field.batchEnded()
        assertEquals(1, field.openStates)
        field.selectionReported(7, 7, wordOpen = true)
        assertEquals("the step inside the batch is no state of the keyboard's", ExpectedField.Report.OTHER, field.lastReport)
    }

    @Test
    fun `a state not reported within two seconds of its edit is not waited for`() {
        field.fieldStarted()
        read("a ")
        field.composed("f", 1)
        now += 2_001
        field.composed("fs", 1)
        field.composed("fsr", 1)
        field.selectionReported(3, 3, 2, 3, wordOpen = true)
        assertEquals(ExpectedField.Report.OTHER, field.lastReport)
        field.fieldStarted()
        read("a ")
        field.composed("f", 1)
        field.composed("fs", 1)
        read("a fs")
        now += 2_001
        field.selectionReported(3, 3, 2, 3, wordOpen = true)
        assertEquals("from before the read too", ExpectedField.Report.OTHER, field.lastReport)
    }

    @Test
    fun `a move ends the states from before the read`() {
        field.fieldStarted()
        read("a")
        field.committed(" ", 1)
        field.composed("b", 1)
        read("a b") // before the reports of " " and "b" came
        field.composed("bc", 1)
        field.selectionReported(0, 0, wordOpen = true)
        assertEquals(ExpectedField.Report.OTHER, field.lastReport)
        field.selectionReported(2, 2, wordOpen = true)
        assertEquals("a tap, not a late report of the space", ExpectedField.Report.OTHER, field.lastReport)
    }

    /** A Delete key event sent right after [before], all the text before the cursor, was read and found as the keyboard knows it. */
    private fun checkedDelete(before: String) {
        assertTrue("\"$before\" before the cursor is as the keyboard knows it", field.beforeDelete(before, whole = true))
        field.deleteKey()
    }

    @Test
    fun `a read after Delete key events is theirs only when they can explain it`() {
        field.fieldStarted()
        read("sent snibbet!")
        checkedDelete("sent snibbet!")
        assertNull("how much a Delete key event takes is the editor's to tell", field.state)
        assertTrue(field.explains(FieldState("sent snibbet", 12, 12)))
        assertFalse("the editor took nothing: the app may have put it back", field.explains(FieldState("sent snibbet!", 13, 13)))
        assertFalse("two characters for one Delete", field.explains(FieldState("sent snibbe", 11, 11)))
        assertFalse("the app sent the text and put its own in", field.explains(FieldState("plonk", 5, 5)))
        assertFalse("emptied: the app's Send", field.explains(FieldState("", 0, 0)))
        assertFalse("the cursor elsewhere", field.explains(FieldState("sent snibbet", 3, 3)))
        checkedDelete("sent snibbet")
        assertTrue(field.explains(FieldState("sent snibbe", 11, 11)))
        // An emoji, a Hebrew letter with its point: one character each.
        read("שָׁ🦄")
        checkedDelete("שָׁ🦄")
        assertTrue(field.explains(FieldState("שָׁ", 3, 3)))
        checkedDelete("שָׁ")
        assertFalse("a field found empty may be the app's Send as well", field.explains(FieldState("", 0, 0)))
        // Anything else sent meanwhile: not known at all.
        read("glorp")
        checkedDelete("glorp")
        field.selectionSet(0, 0)
        assertFalse(field.explains(FieldState("glor", 4, 4)))
        read("glorp")
        checkedDelete("glorp")
        field.committed("x", 1)
        assertFalse(field.explains(FieldState("glox", 4, 4)))
        // A read starts it again.
        read("glorp")
        checkedDelete("glorp")
        read("glor")
        assertFalse(field.explains(FieldState("glo", 3, 3)))
    }

    @Test
    fun `a Delete key event takes a character the keyboard knows only when the text before the cursor was checked right before it`() {
        // Not checked: what it takes is not known, whatever the read after it shows.
        field.fieldStarted()
        read("зуб")
        field.deleteKey()
        assertFalse("the app may have put its draft \"зуX\" in place of the sent \"зуб\"", field.explains(FieldState("зу", 2, 2)))
        // Checked, and the app's draft is there: not as the keyboard knows it, so not credited.
        read("зуб")
        assertFalse(field.beforeDelete("зуX", whole = true))
        field.deleteKey()
        assertFalse(field.explains(FieldState("зу", 2, 2)))
        // Checked on a part of the text before the cursor: its end must match.
        read("глорп")
        assertTrue(field.beforeDelete("рп", whole = false))
        assertFalse("all of it, when the editor had no more", field.beforeDelete("рп", whole = true))
        assertTrue(field.beforeDelete("рп", whole = false))
        field.deleteKey()
        assertTrue(field.explains(FieldState("глор", 4, 4)))
        // In a row: each checked against the field before them, at most one character taken per Delete.
        assertTrue(field.beforeDelete("глор", whole = true))
        field.deleteKey()
        assertTrue(field.explains(FieldState("гло", 3, 3)))
        assertFalse("the app's draft between the two Deletes", field.beforeDelete("глоX", whole = true))
        assertFalse("more taken than the Deletes can have", field.beforeDelete("гл", whole = true))
        field.deleteKey()
        assertFalse("a Delete not checked spoils those before it", field.explains(FieldState("гл", 2, 2)))
        // Each against the text found right before the last one, never against the field before them all:
        // the app's new draft after its Send, shorter than that field but longer than the last check.
        read("глорпс")
        checkedDelete("глорпс")
        checkedDelete("глорп")
        checkedDelete("глор")
        assertFalse("text grown back in between two Deletes", field.beforeDelete("глорп", whole = true))
        assertFalse(field.beforeDelete("глорп", whole = false))
        assertFalse("nor the text the last Delete was checked on", field.beforeDelete("глор", whole = true))
        assertTrue(field.beforeDelete("гло", whole = true))
        // The editor's reports of the Deletes, in order, keep the run; one that grew back ends it, even
        // when the text then is what a Delete of the run once left.
        read("глорпс")
        checkedDelete("глорпс")
        field.selectionReported(5, 5)
        checkedDelete("глорп")
        field.selectionReported(4, 4)
        assertTrue("the run is kept by its own reports", field.explains(FieldState("глор", 4, 4)))
        field.selectionReported(5, 5) // the app's draft "глорп", put in after its Send
        assertFalse("text grown back in, seen in a report", field.beforeDelete("глор", whole = true))
        assertFalse(field.explains(FieldState("глор", 4, 4)))
        assertTrue("the next Delete reads the field first", field.deleteNeedsCheck)
        // A late report of an earlier Delete is no growth; one further back than the last Delete left, or
        // with text selected or composing, is not the run's.
        read("глорпс")
        checkedDelete("глорпс")
        checkedDelete("глорп")
        field.selectionReported(5, 5)
        assertTrue(field.explains(FieldState("глор", 4, 4)))
        field.selectionReported(3, 3)
        assertFalse(field.explains(FieldState("глор", 4, 4)))
        read("глорпс")
        checkedDelete("глорпс")
        field.selectionReported(5, 5, 0, 5)
        assertFalse(field.explains(FieldState("глорп", 5, 5)))
        // Only the next Delete is checked so (in a new field: that composing text is not known to be gone).
        field.fieldStarted()
        read("глорп")
        assertTrue(field.beforeDelete("глорп", whole = true))
        field.deleteKey()
        field.deleteKey()
        assertFalse(field.explains(FieldState("гло", 3, 3)))
        // An emoji is one character for a Delete.
        read("ש🦄🦄")
        checkedDelete("ש🦄🦄")
        assertTrue(field.beforeDelete("ש🦄", whole = true))
    }

    @Test
    fun `composing text typed, changed and committed replaces itself`() {
        field.fieldStarted()
        read("кто ")
        field.composed("п", 1)
        field.composed("пр", 1)
        field.composed("при", 1)
        assertEquals(FieldState("кто при", 7, 7), field.state)
        field.committed("приз", 1)
        field.committed(" ", 1)
        assertEquals(FieldState("кто приз ", 9, 9), field.state)
    }

    @Test
    fun `a word picked up as composing text and deleted letter by letter empties the field`() {
        field.fieldStarted()
        read("זרבוב")
        field.regionSet(0, 5)
        for (n in 4 downTo 0) field.composed("זרבוב".take(n), 1)
        assertEquals(FieldState("", 0, 0), field.state)
    }

    @Test
    fun `an insert goes in place of the selection when nothing is composing`() {
        field.fieldStarted()
        read("alpha beta", 6, 10)
        field.committed("x", 1)
        assertEquals(FieldState("alpha x", 7, 7), field.state)
    }

    @Test
    fun `a delete around the cursor keeps the composing text whole`() {
        field.fieldStarted()
        read("one two")
        field.regionSet(4, 7)
        field.deleted(2, 0) // before the composing text, not before the cursor
        assertEquals(FieldState("ontwo", 5, 5), field.state)
        field.finishedComposing()
        field.deleted(5, 3)
        assertEquals(FieldState("", 0, 0), field.state)
    }

    @Test
    fun `a delete counted in code points takes a whole emoji`() {
        field.fieldStarted()
        read("a🦄")
        field.deletedCodePoints(1, 0)
        assertEquals(FieldState("a", 1, 1), field.state)
    }

    @Test
    fun `Delete as a key event takes a selection, nothing at the start, and is not known otherwise`() {
        field.fieldStarted()
        read("glorp", 0, 5)
        keyEventSent(field, KeyEvent.KEYCODE_DEL)
        assertEquals("all of it was selected", FieldState("", 0, 0), field.state)
        field.fieldStarted()
        read("glorp", 0)
        keyEventSent(field, KeyEvent.KEYCODE_DEL)
        assertEquals("at the start nothing goes", FieldState("glorp", 0, 0), field.state)
        // e and a combining accent: the editor's Delete may take the accent alone, or both.
        field.fieldStarted()
        read("é")
        keyEventSent(field, KeyEvent.KEYCODE_DEL)
        assertNull(field.state)
    }

    @Test
    fun `the user's selection a read found before its report is a late report after the Delete that took it (#838)`() {
        field.fieldStarted()
        read("one two three four")
        field.selectionReported(18, 18)
        // "ur" selected, the app busy: the next key's read finds it before its report.
        read("one two three four", 16, 18)
        keyEventSent(field, KeyEvent.KEYCODE_DEL)
        assertEquals(FieldState("one two three fo", 16, 16), field.state)
        // Past the end of the text now, but the selection the read found: late, and nothing moves.
        field.selectionReported(16, 18)
        assertEquals(ExpectedField.Report.LATE, field.lastReport)
        assertEquals(FieldState("one two three fo", 16, 16), field.state)
        field.selectionReported(16, 16)
        assertEquals(FieldState("one two three fo", 16, 16), field.state)
        // Once reported, the same selection again is no late report any more.
        field.selectionReported(16, 18)
        assertEquals(ExpectedField.Report.OTHER, field.lastReport)
    }

    @Test
    fun `a selection a read found is not waited for after another report or two seconds (#838)`() {
        field.fieldStarted()
        read("one two", 7)
        field.selectionReported(7, 7)
        read("one two", 4, 7)
        keyEventSent(field, KeyEvent.KEYCODE_DEL)
        field.selectionReported(0, 0) // a tap elsewhere came first
        field.selectionReported(4, 7)
        assertEquals(ExpectedField.Report.OTHER, field.lastReport)
        field.fieldStarted()
        read("one two", 7)
        field.selectionReported(7, 7)
        read("one two", 4, 7)
        keyEventSent(field, KeyEvent.KEYCODE_DEL)
        now += 2_001
        field.selectionReported(4, 7)
        assertEquals(ExpectedField.Report.OTHER, field.lastReport)
    }

    @Test
    fun `Enter and other keys sent as key events are the editor's to handle`() {
        for (key in listOf(KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_FORWARD_DEL)) {
            field.fieldStarted()
            read("glorp snibbet")
            keyEventSent(field, key)
            assertNull("key $key", field.state)
        }
        read("glorp", 0, 5)
        keyEventSent(field, KeyEvent.KEYCODE_DEL, KeyEvent.META_CTRL_ON)
        assertNull("Delete with a modifier", field.state)
    }

    @Test
    fun `select all and cut empties the field, copy changes nothing, paste is not known`() {
        field.fieldStarted()
        read("glorp snibbet")
        field.contextMenuAction(android.R.id.selectAll)
        field.contextMenuAction(android.R.id.copy)
        assertEquals(FieldState("glorp snibbet", 0, 13), field.state)
        field.contextMenuAction(android.R.id.cut)
        assertEquals(FieldState("", 0, 0), field.state)
        field.contextMenuAction(android.R.id.paste)
        assertNull(field.state)
    }

    @Test
    fun `a paste of known text goes in place of the selection`() {
        field.fieldStarted()
        read("glorp snibbet")
        field.selectionSet(6, 13)
        field.contextMenuAction(android.R.id.paste, "plonk")
        assertEquals(FieldState("glorp plonk", 11, 11), field.state)
        field.contextMenuAction(android.R.id.pasteAsPlainText, "!")
        assertEquals(FieldState("glorp plonk!", 12, 12), field.state)
        field.composed("zib", 1)
        field.contextMenuAction(android.R.id.paste, "q")
        assertNull("next to composing text the editor's paste is not worked out", field.state)
    }

    @Test
    fun `composing text the editor did not take is not known after the read, nor what deleting it does`() {
        field.fieldStarted()
        read("q")
        field.composed("x", 1) // a length filter keeps it out
        read("q")
        field.composed("", 1) // Delete takes back the x the keyboard typed
        assertNull("which text was composing is not known", field.state)
        read("q")
        field.finishedComposing()
        field.committed("z", 1)
        assertEquals("finishing the composing text makes it known again", FieldState("qz", 2, 2), field.state)
    }

    @Test
    fun `a selection set by the keyboard is followed, one outside the text is not known`() {
        field.fieldStarted()
        read("snorf")
        field.selectionSet(4, 1)
        assertEquals(FieldState("snorf", 1, 4), field.state)
        field.selectionSet(0, 9)
        assertNull(field.state)
    }

    @Test
    fun `composing text set where the text is not known stays unknown after the next read`() {
        field.fieldStarted()
        read("plimbo")
        field.contextMenuAction(android.R.id.paste)
        field.composed("zz", 1)
        read("plimbozz")
        field.composed("zzz", 1)
        assertNull(field.state)
    }

    @Test
    fun `with the text never known, the last edit tells whether the keyboard may have emptied the field (#1179)`() {
        // Each after a Delete key and a letter typed again, so that neither answer is the one left over.
        fun after(delete: Boolean, edit: ExpectedField.() -> Unit): Boolean = ExpectedField().run {
            keyEventSent(this, KeyEvent.KEYCODE_DEL)
            if (!delete) committed("a", 1)
            edit()
            mayHaveEmptied
        }
        val takes = mapOf<String, ExpectedField.() -> Unit>(
            "Delete" to { keyEventSent(this, KeyEvent.KEYCODE_DEL) },
            "Delete forward" to { keyEventSent(this, KeyEvent.KEYCODE_FORWARD_DEL) },
            "text before the cursor" to { deleted(3, 0) },
            "text after the cursor" to { deletedCodePoints(0, 1) },
            "a letter off the word being typed" to { composed("ab", 1); composed("a", 1) },
            "a letter off a word picked up" to { regionSet(2, 5); composed("ab", 1) },
            "the word being typed" to { composed("ab", 1); committed("", 1) },
            "Cut" to { contextMenuAction(android.R.id.cut) },
            "what cannot be told" to { unknown() },
        )
        for ((how, edit) in takes) assertTrue(how, after(delete = false, edit))
        val puts = mapOf<String, ExpectedField.() -> Unit>(
            "a letter" to { composed("a", 1) },
            "a word in place of the one typed" to { composed("abcd", 1); committed("abc", 1) },
            "Paste" to { contextMenuAction(android.R.id.paste) },
            "Send or a new line" to { handedOver() },
            "Enter" to { keyEventSent(this, KeyEvent.KEYCODE_ENTER) },
        )
        for ((how, edit) in puts) assertFalse(how, after(delete = true, edit))
        val neither = mapOf<String, ExpectedField.() -> Unit>(
            "a cursor key" to { keyEventSent(this, KeyEvent.KEYCODE_DPAD_LEFT) },
            "a selection" to { selectionSet(0, 2) },
            "the end of composing" to { finishedComposing() },
            "Copy" to { contextMenuAction(android.R.id.copy) },
        )
        for ((how, edit) in neither) for (delete in listOf(true, false)) assertEquals("$how, $delete", delete, after(delete, edit))
    }

    @Test
    fun `with the text known, a field the keyboard's edits leave text in was emptied by the app (#1179)`() {
        val field = ExpectedField()
        field.read(FieldState("ab", 2, 2))
        field.deleted(1, 0)
        assertFalse(field.mayHaveEmptied)
        field.deleted(1, 0)
        assertTrue(field.mayHaveEmptied)
    }
}
