package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.ime.UndoItem.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UndoMenuTest {
    private fun menu(
        text: String, start: Int = text.length, end: Int = start,
        redo: Boolean = false, paste: Boolean = false, fix: Boolean = false,
    ) = UndoMenu(FieldState(text, start, end), redo, paste, fix)

    @Test
    fun selection() {
        assertEquals(listOf(REDO, COPY, CUT, PASTE, CASE, TRANSLATE, REWRITE, SELECT_ALL),
            menu("the word", 4, 8, redo = true, paste = true).items)
        assertEquals(listOf(COPY, CUT, TRANSLATE, REWRITE, SELECT_ALL), menu("שָׁלוֹם", 0, 6).items)
    }

    @Test
    fun wordAndCorrection() {
        for (at in 3..5) {
            val menu = menu("a cat!", at, paste = true)
            assertEquals(2..4, menu.target)
            assertEquals(listOf(SELECT_WORD, CASE, PASTE, SELECT_ALL), menu.items)
        }
        assertEquals(listOf(SELECT_WORD, SELECT_ALL), menu("שָׁלוֹם").items)
        assertEquals(listOf(REDO, UNDO_FIX, SELECT_ALL), menu("ехал ", redo = true, fix = true).items)
        assertEquals(listOf(SELECT_ALL), menu("two  words", 4).items)
    }

    /** Report this result (#676) comes last, after a one-tap fix only. */
    @Test
    fun reportOfTheLastFix() {
        val items = UndoMenu(FieldState("This is a test", 14, 14), redo = false, paste = false, fix = false, report = true).items
        assertEquals(REPORT, items.last())
        assertFalse(REPORT in menu("This is a test").items)
    }

    @Test
    fun emptyField() {
        assertEquals(emptyList<UndoItem>(), menu("").items)
        assertEquals(listOf(PASTE), menu("", paste = true).items)
        assertEquals(listOf(REDO), menu("", redo = true).items)
    }

    @Test
    fun caseCycle() {
        for ((lower, capital, upper) in listOf(
            Triple("е́хал", "Е́хал", "Е́ХАЛ"),
            Triple("dón't", "Dón't", "DÓN'T"),
            Triple("ёж", "Ёж", "ЁЖ"),
            Triple("i", "I", "I"),
        )) {
            assertEquals(capital, menu(lower).nextCase())
            if (capital != upper) assertEquals(upper, menu(capital).nextCase())
            assertEquals(lower, menu(upper).nextCase())
        }
        assertEquals("«Hello there»", menu("«hello there»", 0, 13).nextCase())
    }

    /** What Case puts into the field has every vowel mark, tatweel and letter code of the text (#1291). */
    @Test
    fun caseCycleLeavesArabicScriptAsItIs() {
        val arabic = "كِتَابٌ کی ك ي ہ كتـاب"
        for (lang in listOf("ar", "fa", "ur")) {
            fun next(text: String) = UndoMenu(FieldState(text, 0, text.length), redo = false, paste = false, fix = false, casing = Casing.of(lang)).nextCase()
            assertEquals(lang, "HELLO $arabic", next("Hello $arabic"))
            assertEquals(lang, "hello $arabic", next("HELLO $arabic"))
            assertEquals(lang, "Hello $arabic", next("hello $arabic"))
        }
    }

    @Test
    fun caseCycleOutsideTheBasicPlane() {
        // Deseret and Adlam letters are two chars each; the cycle must step by code point, never split one.
        for ((lower, capital, upper) in listOf(
            Triple("𐐨𐐩", "𐐀𐐩", "𐐀𐐁"),
            Triple("𞤢𞤣", "𞤀𞤣", "𞤀𞤁"),
        )) {
            assertEquals(capital, menu(lower, 0, lower.length).nextCase())
            assertEquals(upper, menu(capital, 0, capital.length).nextCase())
            assertEquals(lower, menu(upper, 0, upper.length).nextCase())
        }
    }

    @Test
    fun wordOutsideTheBasicPlaneAtTheCursor() {
        // No selection: the word round the cursor is found by code point too, so Case is offered.
        for (word in listOf("𐐨𐐩", "𞤢𞤣")) {
            val text = "a $word b"
            val menu = menu(text, 4) // the cursor between the word's two letters (two chars each)
            assertEquals(2 until 2 + word.length, menu.target)
            assertEquals(listOf(SELECT_WORD, CASE, SELECT_ALL), menu.items)
        }
    }

    @Test
    fun wordOutsideTheBasicPlaneAtTheTextsEndsAndAcrossAJoiner() {
        val word = "𐐨𐐩"
        // The cursor at the very start and the very end of the text.
        assertEquals(0 until word.length, menu(word, 0).target)
        assertEquals(0 until word.length, menu(word, word.length).target)
        // A hyphen or apostrophe between two such letters joins them, as between basic letters.
        for (joined in listOf("𐐨-𐐩", "𞤢'𞤣")) {
            assertEquals(2 until 2 + joined.length, menu("a $joined b", 5).target)
        }
        // A lone half of a pair is no letter: it ends the word.
        assertEquals(0..1, menu("ab\uD801 c", 1).target)
    }

    @Test
    fun caseCycleSkipsLettersWithoutACapital() {
        // ª counts as lower case but has no capital: Case moves on to the next letter instead of changing nothing.
        assertEquals("ªBc", menu("ªbc", 0, 3).nextCase())
        assertEquals("ªBC", menu("ªBc", 0, 3).nextCase())
        assertEquals("ªbc", menu("ªBC", 0, 3).nextCase())
        // ß and ǆ have a title case of their own.
        assertEquals("Ssx", menu("ßx", 0, 2).nextCase())
        assertEquals("ǅa", menu("ǆa", 0, 2).nextCase())
        assertEquals("ǄA", menu("ǅa", 0, 2).nextCase())
        // Nothing to cycle: no Case at all.
        for (none in listOf("ĸ", "ª")) assertFalse(none, menu(none, 0, none.length).items.contains(CASE))
    }
}
