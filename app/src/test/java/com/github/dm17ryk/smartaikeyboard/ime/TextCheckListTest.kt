package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Confidence
import com.github.dm17ryk.smartaikeyboard.engine.RuleKind
import com.github.dm17ryk.smartaikeyboard.engine.TextChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the text check's list shows a finding and how it is put into the field (#126). */
class TextCheckListTest {

    /** The text read before the cursor, which is at its end; it starts at [OFFSET] in the field. */
    private val text = "Hello , world. how are you? "
    private val field = RewriteEdit.Field(text, "", "", OFFSET + text.length, OFFSET + text.length)

    /** A finding in [sentence] (at [sentenceAt] in [text]): [original] at [at] in it becomes [replacement]. */
    private fun finding(
        sentence: String,
        sentenceAt: Int,
        at: Int,
        original: String,
        replacement: String,
        kind: RuleKind = RuleKind.SPACE_BEFORE,
        arg: String? = ",",
    ) = TextChecker.Finding(
        ruleId = kind.name.lowercase(), kind = kind, confidence = Confidence.HIGH,
        start = OFFSET + sentenceAt + at, end = OFFSET + sentenceAt + at + original.length,
        original = original, replacement = replacement, arg = arg,
        sentenceStart = OFFSET + sentenceAt, sentence = sentence,
    )

    private val space = finding("Hello , world. ", 0, 5, " ,", ",")
    private val capital = finding("how are you? ", 15, 0, "h", "H", RuleKind.SENTENCE_CAPITAL, null)

    @Test
    fun `a finding shows its word before and after`() {
        assertEquals(TextCheckList.Shown("Hello ,", "Hello,"), TextCheckList.shown(space))
        assertEquals(TextCheckList.Shown("how", "How"), TextCheckList.shown(capital))
        assertEquals("Hello , → Hello,", TextCheckList.arrow(TextCheckList.shown(space)))
    }

    @Test
    fun `a missing space shows the words on both sides`() {
        val missing = finding("Yes,no. ", 0, 4, "", " ", RuleKind.SPACE_AFTER)
        assertEquals(TextCheckList.Shown("Yes,no.", "Yes, no."), TextCheckList.shown(missing))
    }

    @Test
    fun `a finding between spaces shows the words on both sides`() {
        val dash = finding("Москва - столица. ", 0, 7, "-", "—", RuleKind.DASH_BETWEEN_WORDS, null)
        assertEquals(TextCheckList.Shown("Москва - столица.", "Москва — столица."), TextCheckList.shown(dash))
    }

    @Test
    fun `the arrow points the way Hebrew runs`() {
        val hebrew = TextCheckList.Shown("שלומ", "שלום")
        assertEquals("שלומ ← שלום", TextCheckList.arrow(hebrew))
        assertTrue(TextCheckList.rightToLeft("«שלום»"))
        assertFalse(TextCheckList.rightToLeft("123 hello"))
    }

    @Test
    fun `all findings become one edit, from the first to the end of the last`() {
        val edit = TextCheckList.edit(field, listOf(capital, space))!!
        assertEquals(OFFSET + 5, edit.start)
        assertEquals(OFFSET + 16, edit.end)
        assertEquals(", world. H", edit.replacement)
        val after = text.substring(0, 5) + edit.replacement + text.substring(16)
        assertEquals("Hello, world. How are you? ", after)
        assertNull(TextCheckList.edit(field, emptyList()))
    }

    @Test
    fun `the cursor after the edit moves with the text`() {
        val found = listOf(space)
        assertEquals(OFFSET + text.length - 1, TextCheckList.cursorAfter(found, OFFSET + text.length))
        assertEquals("a cursor before the edit stays", OFFSET + 2, TextCheckList.cursorAfter(found, OFFSET + 2))
    }

    @Test
    fun `a cursor between two findings keeps its place after Apply all`() {
        // Right after the first period: "Hello , world.|" -> "Hello, world.|", not before "How".
        assertEquals(OFFSET + 13, TextCheckList.cursorAfter(listOf(space, capital), OFFSET + 14))
        assertEquals(OFFSET + 14, TextCheckList.cursorAfter(listOf(capital, space), OFFSET + 15))
    }

    @Test
    fun `a cursor before the first finding stays and one after the last moves by all`() {
        assertEquals(OFFSET + 3, TextCheckList.cursorAfter(listOf(space, capital), OFFSET + 3))
        assertEquals(OFFSET + 5, TextCheckList.cursorAfter(listOf(space, capital), OFFSET + 5))
        assertEquals(OFFSET + text.length - 1, TextCheckList.cursorAfter(listOf(space, capital), OFFSET + text.length))
    }

    @Test
    fun `a selection spanning a finding keeps both its ends on the same text`() {
        val found = listOf(space, capital)
        // "world" is 8..13; " ," became "," (-1), so it is 7..12 after.
        assertEquals(OFFSET + 7, TextCheckList.cursorAfter(found, OFFSET + 8))
        assertEquals(OFFSET + 12, TextCheckList.cursorAfter(found, OFFSET + 13))
        // A selection from before the finding to after it: "Hello , wo" 0..10 -> 0..9.
        assertEquals(OFFSET, TextCheckList.cursorAfter(found, OFFSET))
        assertEquals(OFFSET + 9, TextCheckList.cursorAfter(found, OFFSET + 10))
        // An end between the replaced " ," goes to the end of its replacement, never past it.
        assertEquals(OFFSET + 6, TextCheckList.cursorAfter(found, OFFSET + 6))
    }

    @Test
    fun `a finding applies only while its sentence is still where it was`() {
        assertTrue(TextCheckList.holds(field, listOf(space, capital)))
        val changed = RewriteEdit.Field("Hello, world. how are you? ", "", "", OFFSET + 27, OFFSET + 27)
        assertFalse(TextCheckList.holds(changed, listOf(space)))
    }

    @Test
    fun `a sentence saved without its blank does not fit inside a longer word`() {
        // Checking "We need the the " saved the sentence "We need the the" (trailing blank trimmed).
        val saved = finding("We need the the", 0, 12, "the ", "", RuleKind.REPEATED_WORD, null)
        val unchanged = RewriteEdit.Field("We need the the ", "", "", OFFSET + 16, OFFSET + 16)
        assertTrue(TextCheckList.holds(unchanged, listOf(saved)))
        val longer = RewriteEdit.Field("We need the theory ", "", "", OFFSET + 19, OFFSET + 19)
        assertFalse("\"the the\" is now the start of \"the theory\"", TextCheckList.holds(longer, listOf(saved)))
        val glued = RewriteEdit.Field("xWe need the the ", "", "", OFFSET + 16, OFFSET + 16)
        assertFalse("a letter now runs into its start", TextCheckList.holds(glued, listOf(saved)))
    }

    private companion object {
        const val OFFSET = 6
    }

    @Test
    fun `an arrow points the way the text before it runs`() {
        assertEquals("→", TextCheckList.arrowAfter("EN"))
        assertEquals("→", TextCheckList.arrowAfter("🇷🇺 Русский"))
        assertEquals("←", TextCheckList.arrowAfter("🔍 זיהוי"))
        // A flag is made of two left-to-right letters, and a line that starts with it runs that way.
        assertEquals("→", TextCheckList.arrowAfter("🇮🇱 עברית"))
        assertEquals("←", TextCheckList.arrowAfter("עברית"))
    }
}
