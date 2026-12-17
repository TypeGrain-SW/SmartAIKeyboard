package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Letters separated by periods ("a.m.", "u.s.", "e.g.", "т.е.") are an abbreviation: each letter is
 * left as typed, and none is joined with the word before it ("не т.е." is not "нет.е."), in any
 * alphabet (#377). A one-letter word or a join at a sentence end is still corrected.
 */
class AbbreviationPeriodsTest {

    /** Editor with the cursor at the end of its text and nothing after it, like InputConnection. */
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
        override fun toString() = text.toString()
    }

    private val en = TestData.corrector("en", withAbbreviations = true)
    private val ru = TestData.corrector("ru", withAbbreviations = true)
    private val he = TestData.corrector("he", withAbbreviations = true)

    /** Types [text] into [session], key by key, as the keyboard sends it: letters, Space, everything else a separator. */
    private fun typeInto(session: AutocorrectSession, text: String) {
        for (ch in text) when {
            ch == ' ' -> session.onSpace()
            ch.isLetter() -> session.onLetter(ch.toString())
            else -> session.onSeparator(ch.toString())
        }
    }

    /** Types [text] into a fresh session over [c]; returns what the editor holds. */
    private fun type(c: Corrector, text: String): String {
        val editor = Editor()
        typeInto(AutocorrectSession(editor) { c }, text)
        return editor.toString()
    }

    /** [abbreviation] alone, with and without a space after it, before a word, and after each of [before]. */
    private fun assertKept(c: Corrector, abbreviation: String, before: List<String>, after: String) {
        val texts = listOf(abbreviation, "$abbreviation ", "$abbreviation $after ", "$abbreviation, $after ") +
            before.flatMap { listOf("$it $abbreviation", "$it $abbreviation ", "$it $abbreviation $after ") }
        for (text in texts) assertEquals(text, type(c, text))
    }

    @Test
    fun `english abbreviations with periods keep their letters (#377)`() {
        for (abbreviation in listOf("a.m.", "p.m.", "u.s.", "e.g.", "i.e.", "i.b.m.", "U.S.", "P.M.", "E.g.")) {
            assertKept(en, abbreviation, EN_BEFORE, "then")
        }
    }

    @Test
    fun `russian abbreviations with periods keep their letters (#377)`() {
        for (abbreviation in listOf("т.е.", "т.к.", "т.д.", "т.п.", "Т.е.")) {
            assertKept(ru, abbreviation, RU_BEFORE, "потом")
        }
    }

    @Test
    fun `letters the corrector changes on their own are kept between periods, in any alphabet`() {
        for ((c, letters, before, after) in listOf(
            Case(en, "mosu", EN_BEFORE, "then"),
            Case(ru, "рцчы", RU_BEFORE, "потом"),
            Case(he, "כמנפצ", listOf("של", "זה"), "אז"),
        )) {
            // Each letter is corrected as a word of its own, at a space and at a sentence end.
            for (l in letters) {
                assertNotEquals("$l ", type(c, "$l "))
                assertNotEquals("$l.", type(c, "$l."))
            }
            val pairs = letters.zipWithNext { a, b -> "$a.$b." } + letters.toList().joinToString(".", postfix = ".")
            for (abbreviation in pairs) assertKept(c, abbreviation, before, after)
        }
    }

    @Test
    fun `the first letter is joined with the word before only at a sentence end`() {
        // "не т." is "нет." with the space hit by mistake; "не т.е." is "не" and an abbreviation.
        for ((c, text) in listOf(ru to "не т", ru to "это т", en to "to e", en to "for m")) {
            assertNotEquals("$text.", type(c, "$text."))
            assertNotEquals("$text. ", type(c, "$text. "))
            val letter = if (c === ru) "е" else "g"
            assertEquals("$text.$letter.", type(c, "$text.$letter."))
        }
    }

    @Test
    fun `the learner and the debug log see the words of an abbreviation as typed`() {
        val editor = Editor()
        val session = AutocorrectSession(editor) { ru }
        val events = ArrayList<Pair<String, Map<String, Any?>>>()
        val journal = ArrayList<CommittedWord>()
        session.trace = { event, fields -> events += event to fields.toMap() }
        // As FinalEditLearner keeps its journal: an entry takes the place of the last [replaces] ones.
        session.onCommitted = { w -> repeat(minOf(w.replaces, journal.size)) { journal.removeAt(journal.lastIndex) }; journal += w }
        typeInto(session, "не т.е. ")
        assertEquals("не т.е. ", editor.toString())
        // "не т" was joined at the period, then put back when "е" came: logged by the join's number only.
        val merge = events.single { it.first == "merge" }.second
        assertEquals(listOf(mapOf("n" to merge["n"])), events.filter { it.first == "address_kept" }.map { it.second })
        assertEquals(listOf("не", "т", "е"), journal.map { it.committed })
        assertEquals(listOf("не", "т", "е"), journal.map { it.typed })
        assertFalse(journal.any { it.corrected })
    }

    @Test
    fun `Backspace after the restored abbreviation takes nothing back`() {
        val editor = Editor()
        val session = AutocorrectSession(editor) { ru }
        typeInto(session, "не т.е")
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("не т.", editor.toString())
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("не т", editor.toString())
    }

    private data class Case(val c: Corrector, val letters: String, val before: List<String>, val after: String)

    private companion object {
        /** Words the first letter of an abbreviation would be joined with ("to e" -> "tone", "for m" -> "form"). */
        val EN_BEFORE = listOf("see you at", "to", "for", "so", "is")
        /** Likewise: "не т" -> "нет", "это т" -> "этот", "ли р" -> "литр". */
        val RU_BEFORE = listOf("это было", "не", "это", "ли", "по")
    }
}
