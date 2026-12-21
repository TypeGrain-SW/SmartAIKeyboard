package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The text around the cursor shared by one key's readers (#345): what it serves from one read, what
 * the keyboard's own edits do to it, and when it reads the editor again.
 */
class CursorTextTest {
    /** The editor's text and cursor, with its reads counted; composing text is not modelled here. */
    private class Editor(var before: String, var after: String = "") {
        var reads = 0
        val readBefore: (Int) -> CharSequence? = { n -> reads++; before.takeLast(n) }
        val readAfter: (Int) -> CharSequence? = { n -> reads++; after.take(n) }
    }

    private val text = CursorText()

    @Test
    fun `one read serves every reader of a key`() {
        val editor = Editor("Hello there my frie", "nd")
        text.during {
            assertEquals("e", text.before(1, editor.readBefore))
            assertEquals("frie", text.before(4, editor.readBefore))
            assertEquals("Hello there my frie", text.before(100, editor.readBefore))
            assertEquals("n", text.after(1, editor.readAfter))
            assertEquals("nd", text.after(32, editor.readAfter))
        }
        assertEquals(2, editor.reads)
    }

    @Test
    fun `more than was read is read again`() {
        val long = "x".repeat(CursorText.BEFORE_WINDOW + 10)
        val editor = Editor(long)
        text.during {
            assertEquals("xxxxx", text.before(5, editor.readBefore))
            assertEquals(CursorText.BEFORE_WINDOW, text.before(CursorText.BEFORE_WINDOW, editor.readBefore)?.length)
            assertEquals(1, editor.reads)
            assertEquals(long, text.before(1000, editor.readBefore))
            assertEquals(2, editor.reads)
            assertEquals("xxx", text.before(3, editor.readBefore))
            assertEquals(2, editor.reads)
        }
    }

    @Test
    fun `nothing is kept between keys or outside them`() {
        val editor = Editor("one")
        text.during { text.before(1, editor.readBefore) }
        editor.before = "one two"
        text.during { assertEquals("two", text.before(3, editor.readBefore)) }
        assertEquals("two", text.before(3, editor.readBefore))
        assertEquals("o", text.before(1, editor.readBefore))
        assertEquals(4, editor.reads)
    }

    @Test
    fun `a selection report forgets what was read`() {
        val editor = Editor("one")
        text.during {
            text.before(1, editor.readBefore)
            editor.before = "two"
            text.forget()
            assertEquals("two", text.before(3, editor.readBefore))
        }
        assertEquals(2, editor.reads)
    }

    @Test
    fun `a letter typed at the cursor is added to what was read`() {
        val editor = Editor("Hello ", "!")
        text.fieldStarted()
        text.during {
            text.after(1, editor.readAfter)
            text.before(1, editor.readBefore)
            text.composed("t", 1) // the first letter of a word: nothing was composing
            assertEquals("Hello t", text.before(100, editor.readBefore))
            assertEquals("!", text.after(1, editor.readAfter))
            text.composed("th", 1) // the next letter replaces the composing text this key put there
            assertEquals("Hello th", text.before(100, editor.readBefore))
            text.committed("the ", 1)
            assertEquals("Hello the ", text.before(100, editor.readBefore))
        }
        assertEquals(2, editor.reads)
    }

    @Test
    fun `composing text from an earlier key is replaced only after a read`() {
        val editor = Editor("Hello th")
        text.fieldStarted()
        text.during { text.composed("th", 1) }
        text.during {
            text.before(10, editor.readBefore)
            // The cursor may have moved off the word since the last key: where the commit lands is not known.
            text.committed("the ", 1)
            editor.before = "Hello the "
            assertEquals("Hello the ", text.before(100, editor.readBefore))
        }
        assertEquals(2, editor.reads)
    }

    @Test
    fun `deletes next to the cursor are taken off what was read`() {
        val editor = Editor("one two  ", "three")
        text.fieldStarted()
        text.during {
            text.before(1, editor.readBefore)
            text.after(1, editor.readAfter)
            text.deleted(2, 1)
            assertEquals("one two", text.before(100, editor.readBefore))
            assertEquals("hree", text.after(100, editor.readAfter))
        }
        assertEquals(2, editor.reads)
    }

    @Test
    fun `a delete with composing text, or past what was read, is read again`() {
        val editor = Editor("x".repeat(300))
        text.fieldStarted()
        text.during {
            text.before(1, editor.readBefore)
            text.deleted(CursorText.BEFORE_WINDOW + 1, 0)
            editor.before = "x".repeat(300 - CursorText.BEFORE_WINDOW - 1)
            assertEquals(editor.before, text.before(1000, editor.readBefore))
            text.composed("ab", 1)
            editor.before += "ab"
            text.before(1, editor.readBefore)
            text.deleted(1, 0) // the editor deletes before the composing text
            editor.before = editor.before.dropLast(3) + "ab"
            assertEquals(editor.before.takeLast(5), text.before(5, editor.readBefore))
        }
        assertEquals(3, editor.reads)
    }

    @Test
    fun `edits whose result is not modelled have the text read again`() {
        val editor = Editor("one")
        text.fieldStarted()
        text.during {
            text.before(1, editor.readBefore)
            text.unknownEdit() // a key event, a selection, an editor action
            editor.before = "one\n"
            assertEquals("one\n", text.before(10, editor.readBefore))
            text.regionSet()
            text.composed("x", 1) // which text the composing region held is not known
            editor.before = "onx"
            assertEquals("onx", text.before(10, editor.readBefore))
        }
        assertEquals(3, editor.reads)
    }

    @Test
    fun `a region checked to end at the cursor keeps the text`() {
        val editor = Editor("good morn")
        text.fieldStarted()
        text.during {
            text.before(1, editor.readBefore)
            text.regionSet()
            text.composingBefore(4)
            text.composed("morni", 1)
            assertEquals("good morni", text.before(100, editor.readBefore))
        }
        assertEquals(1, editor.reads)
    }

    @Test
    fun `an editor that gives no text is asked once per key`() {
        var reads = 0
        val none: (Int) -> CharSequence? = { reads++; null }
        text.during {
            assertNull(text.before(1, none))
            assertNull(text.before(50, none))
            assertEquals(7, text.capsMode(0x4000, none, { 7 }))
        }
        assertEquals(1, reads)
    }

    @Test
    fun `caps mode comes from the text when it tells`() {
        var asked = 0
        val caps = { asked++; 0x4000 }
        text.during {
            assertEquals(0x4000, text.capsMode(0x4000, Editor("Hi. ").readBefore, caps))
            text.committed("you", 1)
            assertEquals(0, text.capsMode(0x4000, Editor("unused").readBefore, caps))
        }
        assertEquals(0, asked)
        // A long run of spaces before the cursor: the start of the text may be anywhere before it.
        text.during { assertEquals(0x4000, text.capsMode(0x4000, Editor(" ".repeat(300)).readBefore, caps)) }
        assertEquals(1, asked)
    }

    @Test
    fun `with text selected, one read takes both sides and the selected text`() {
        var selection = true
        val text = CursorText { selection }
        val editor = Editor("unused", "unused")
        var arounds = 0
        val around = { arounds++; CursorText.Around("glorp snibbet blim", 6, 13) }
        text.learnSurrounding { true }
        text.during {
            assertEquals("p ", text.before(2, editor.readBefore, around))
            assertEquals(" blim", text.after(10, editor.readAfter, around))
            assertEquals("snibbet", text.selectedRead)
            assertEquals(true, text.agrees(FieldState("glorp snibbet blim", 6, 13)))
            text.committed("x", 1)
            assertNull("an edit makes the selected text as read out of date", text.selectedRead)
        }
        assertEquals(1, arounds)
        assertEquals(0, editor.reads)
        selection = false
        text.during { text.before(2, editor.readBefore, around) }
        assertEquals("no selection: read as before", 1, arounds)
        assertEquals(1, editor.reads)
    }

    @Test
    fun `an editor that gives no surrounding text is not asked for it in a key`() {
        val text = CursorText { true }
        val editor = Editor("glorp ", "")
        var arounds = 0
        val around = { arounds++; CursorText.Around("glorp snibbet", 6, 13) }
        text.during { text.before(2, editor.readBefore, around) }
        assertEquals("not found out yet: a key does not try it", 0, arounds)
        text.during { text.learnSurrounding { error("only between keys") } }
        text.learnSurrounding { false }
        text.during { text.before(2, editor.readBefore, around) }
        assertEquals(0, arounds)
        // Found out again in another field.
        text.fieldStarted()
        text.learnSurrounding { true }
        text.during { assertEquals("p ", text.before(2, editor.readBefore, around)) }
        assertEquals(1, arounds)
    }

    @Test
    fun `another field of the same app is asked again whether it gives surrounding text`() {
        val text = CursorText { true }
        val editor = Editor("glorp ", "")
        var arounds = 0
        val around = { arounds++; CursorText.Around("glorp snibbet", 6, 13) }
        text.fieldStarted()
        text.learnSurrounding { true }
        // The next field (of the same app) gives none: a key there does not try it.
        text.fieldStarted()
        text.learnSurrounding { false }
        text.during { assertEquals("p ", text.before(2, editor.readBefore, around)) }
        assertEquals(0, arounds)
    }

    @Test
    fun `caps mode outside a key asks the editor`() {
        var asked = 0
        assertEquals(0x2000, text.capsMode(0x4000, Editor("").readBefore, { asked++; 0x2000 }))
        assertEquals(1, asked)
    }

    @Test
    fun `caps mode cannot tell when the rule looks past the text read`() {
        assertNull(capsModeBefore("   ", whole = false, reqModes = 0x4000))
        assertEquals(0x2000, capsModeBefore("   ", whole = true, reqModes = 0x4000))
        assertNull(capsModeBefore("abc. ", whole = false, reqModes = 0x4000)) // "x.abc." is an abbreviation
        assertEquals(0x4000, capsModeBefore("x abc. ", whole = false, reqModes = 0x4000))
        assertNull(capsModeBefore(") ", whole = false, reqModes = 0x4000))
        assertEquals(0, capsModeBefore("word ", whole = false, reqModes = 0x4000))
        assertEquals(0x1000, capsModeBefore("", whole = false, reqModes = 0x1000))
    }

    // #642: emoji between a sentence end and the cursor do not hide the sentence start.
    private val sentenceTexts = listOf(
        "abc. 😀 ", // . 😀
        "abc!😀😀 ", // !😀😀, no space before
        "abc? 👍🏽 ", // ? 👍🏽 (skin tone)
        "abc. 👨‍👩‍👧 ", // . 👨‍👩‍👧 (ZWJ family)
        "abc. ❤️ ", // . ❤️ (variation selector)
        "abc. 🇺🇸 ", // . 🇺🇸 (flag)
        "abc. 1️⃣ ", // . 1️⃣ (keycap)
        "abc. 😀 👍 ", // emoji with a space between
        "Привет. 😀 ",
        "Что?! 👍🏽 ",
        "Привет.😀😀 ",
    )

    @Test
    fun `a sentence starts after an end mark followed by emoji`() {
        for (text in sentenceTexts) {
            assertEquals("\"$text\"", true, sentenceStartsAfter(text, whole = true))
            assertEquals("\"$text\" caps", 0x4000, capsModeBefore(text, whole = true, reqModes = 0x4000))
        }
    }

    @Test
    fun `emoji with no end mark before them do not end a sentence`() {
        for (text in listOf("abc 😀 ", "abc,😀 ", "Привет 👍🏽 ", "abc ❤️ ")) {
            assertEquals("\"$text\"", false, sentenceStartsAfter(text, whole = true))
            assertEquals("\"$text\" caps", 0, capsModeBefore(text, whole = true, reqModes = 0x4000))
        }
    }

    @Test
    fun `emoji alone at the field start or right at the cursor are no sentence start`() {
        assertEquals(0, capsModeBefore("😀 ", whole = true, reqModes = 0x4000))
        // No space after the emoji yet: a sentence starts only after a space.
        assertEquals(0, capsModeBefore("abc. 😀", whole = true, reqModes = 0x4000))
        // An abbreviation stays one, with emoji after it.
        assertEquals(0, capsModeBefore("e.g. 😀 ", whole = true, reqModes = 0x4000))
    }

    @Test
    fun `emoji after an end mark respect a switched-off auto caps`() {
        assertEquals(0, capsModeBefore("abc. 😀 ", whole = true, reqModes = 0))
        assertNull(capsModeBefore("abc. 😀 ", whole = false, reqModes = 0x4000)) // "x.abc." is an abbreviation
        assertEquals(0x4000, capsModeBefore("x abc. 😀 ", whole = false, reqModes = 0x4000))
    }

    @Test
    fun `the corrector reads a word after end mark and emoji at a sentence start`() {
        for (text in sentenceTexts) {
            assertEquals("\"$text\"", com.github.dm17ryk.smartaikeyboard.engine.BigramModel.START,
                AutocorrectSession.previousWordOf(text, atFieldStart = true))
        }
        assertNull(AutocorrectSession.previousWordOf("abc 😀 ", atFieldStart = true))
    }
}
