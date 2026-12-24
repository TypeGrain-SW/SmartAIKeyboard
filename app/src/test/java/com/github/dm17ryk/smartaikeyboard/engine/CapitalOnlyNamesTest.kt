package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.ime.AutocorrectSession
import com.github.dm17ryk.smartaikeyboard.ime.TextTarget
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The names a slip of a frequent word types more often than people mean them ("Юля", a slip of "для";
 * "Илут" of "идут") are no words of the dictionary (#725, #752). The list marks them " ^" (#743): a
 * capital the user's own Shift typed inside a sentence keeps such a name. A capital auto caps put in
 * (for a sentence, or for every word of a field), Caps Lock, lower case and a sentence start leave
 * every answer as it was without the mark.
 */
class CapitalOnlyNamesTest {

    private val namesFile = File(TestData.moduleDir, "src/main/assets/names/ru.txt")
    private val lines = namesFile.readLines(Charsets.UTF_8)

    /** The forms marked " ^". */
    private val marked = lines.map { it.substringBefore('#').trim().split(Regex("\\s+")) }
        .filter { it.getOrNull(1) == "^" }.map { it[0] }

    private val ru = TestData.corrector("ru", withNames = true)

    /** The list as it was before #743: without its " ^" lines. */
    private val before = TestData.corrector(
        "ru",
        names = ProperNouns.load(lines.filter { !it.trimEnd().endsWith(" ^") }.joinToString("\n").reader().buffered()),
    )

    // ------------------------------------------------------------ the list

    @Test
    fun `the names left out as slips are marked, no entry of the list and in no dictionary file`() {
        assertEquals("the forms the tables leave out as slips, but those of the capital slips", 113, marked.size)
        val list = TestData.properNouns("ru")
        val dict = File(TestData.moduleDir, "src/main/assets/dict")
        val words = HashSet<String>()
        for (file in dict.listFiles { f -> f.name.endsWith(".txt") && f.name != "NOTICE.txt" }!!) {
            file.forEachLine(Charsets.UTF_8) { line ->
                if (!line.startsWith("#")) line.substringBefore('\t').split(' ').forEach { words += it.lowercase() }
            }
        }
        val misspell = File(TestData.moduleDir, "src/main/assets/misspell")
        for (file in misspell.listFiles()!!) {
            file.forEachLine(Charsets.UTF_8) { line ->
                if (!line.startsWith("#")) line.split('\t', ' ').forEach { words += it.lowercase() }
            }
        }
        assertTrue(words.size > 100_000)
        for (form in marked) {
            val word = form.lowercase()
            assertTrue(form, form.first().isUpperCase() && form.drop(1) == form.drop(1).lowercase())
            assertFalse("$form is in a dictionary file", word in words)
            assertFalse(form, TestData.lexicon("ru").contains(word))
            assertTrue(form, list.isCapitalOnly(form) && list.isCapitalOnly(word))
            // No entry: neither written as a name nor a name to the learned capitals (#679).
            assertNull(form, list.lookup(word))
            assertFalse(form, list.isName(word))
            assertFalse(form, ru.isOrdinaryWord(form))
        }
        assertFalse(File(TestData.moduleDir, "src/main/assets/names/en.txt").readLines(Charsets.UTF_8).any { it.trimEnd().endsWith(" ^") })
    }

    // ------------------------------------------------------------ the corrector

    @Test
    fun `a capital of the user's own Shift inside a sentence keeps the name`() {
        for ((form, slip) in listOf("Юля" to "Для", "Сеня" to "Меня", "Мотя" to "Моя", "Илут" to "Идут")) {
            assertEquals(form, slip, ru.correct(form, "и").autoCorrection)
            assertEquals(form, slip, before.correct(form, "и", ownCapital = true).autoCorrection)
            assertNull(form, ru.correct(form, "и", ownCapital = true).autoCorrection)
        }
        for (form in marked) assertNull(form, ru.correct(form, "и", ownCapital = true).autoCorrection)
    }

    /**
     * The polite "Вы" is written with a capital inside a sentence too, so its Shift is the user's own and
     * a later letter the slip: "с Васи" is "с Вами" (#743 review). The tool leaves such a name unmarked
     * when slips of words written with a capital type it more than a tenth as often as it is meant.
     */
    @Test
    fun `a slip of a word written with a capital inside a sentence is no name kept`() {
        for (form in listOf("Васи", "Валей", "Аир", "Аира")) assertFalse(form, form in marked)
        assertEquals("Вами", ru.correct("Васи", "с", ownCapital = true).autoCorrection)
        assertEquals("Вашей", ru.correct("Валей", "по", ownCapital = true).autoCorrection)
    }

    @Test
    fun `lower case, a sentence start, auto caps and Caps Lock answer as before`() {
        for (form in marked) {
            val lower = form.lowercase()
            for ((typed, previous, autoCapital, own) in listOf(
                Case(lower, "и", false, false),
                Case(lower, BigramModel.START, false, false),
                // Auto caps for every word of a field, or after an abbreviation's period: no sentence starts.
                Case(form, "и", false, false),
                // Auto caps at a sentence start, and the user's own Shift there.
                Case(form, BigramModel.START, true, false),
                Case(form, BigramModel.START, false, true),
                // Caps Lock: every letter a capital, as the session reads it an own capital.
                Case(form.uppercase(), "и", false, true),
            )) {
                assertEquals(
                    "$typed after $previous",
                    before.correct(typed, previous, autoCapital = autoCapital, ownCapital = own),
                    ru.correct(typed, previous, autoCapital = autoCapital, ownCapital = own),
                )
            }
        }
    }

    private data class Case(val typed: String, val previous: String, val autoCapital: Boolean, val own: Boolean)

    // ------------------------------------------------------------ the session

    @Test
    fun `typed with Shift, the name stays, and the word after it does not change it`() {
        // "для тебя" is a frequent pair: the recheck of the word before (#495) only offers "Для" back.
        // "и " was in the field before: typed in the session, "и юля" is read as "июля" with a space typed by mistake, as before.
        val typed = typeRussian(ru, "Юля тебя ")
        assertEquals("и Юля тебя ", typed.text)
        assertTrue(typed.rechecks.toString(), typed.rechecks.none { it["made"] == true })
    }

    @Test
    fun `a capital auto caps put in is no reason to keep it`() {
        val typed = typeRussian(ru, "Юля тебя ", autoCapitals = true)
        assertEquals(typeRussian(before, "Юля тебя ", autoCapitals = true).text, typed.text)
        assertTrue(typed.text, typed.text.startsWith("и Для "))
    }

    @Test
    fun `checked once the corrector has loaded (#285), the name typed with Shift stays`() {
        assertEquals("и Юля тебя ", typeRussian(ru, "Юля тебя ", late = true).text)
        // Auto caps' capital is checked late as before.
        assertEquals(
            typeRussian(before, "Юля тебя ", autoCapitals = true, late = true).text,
            typeRussian(ru, "Юля тебя ", autoCapitals = true, late = true).text,
        )
    }

    /**
     * In an empty field "и Юля" is typed in one session: the space before the name is no accident to
     * merge ("июля") when Shift typed its capital (#743 review); nor after auto caps' "И". Typed in
     * lower case, "и юля" is "июля" as before.
     */
    @Test
    fun `typed in the session after a short word, the name is not merged into it`() {
        assertEquals("и Юля тебя ", typeRussian(ru, "и Юля тебя ", field = "").text)
        assertEquals("И Юля тебя ", typeRussian(ru, "И Юля тебя ", field = "", autoFirst = true).text)
        assertEquals("июля ", typeRussian(ru, "и юля ", field = "").text)
        assertEquals(typeRussian(before, "и юля ", field = "").text, typeRussian(ru, "и юля ", field = "").text)
    }

    /** "Юля ", Backspace twice and "я": the name picked up again keeps the user's capital (#743 review). */
    @Test
    fun `picked up again by Backspace, the name keeps its own capital`() {
        assertEquals("и Юля ", typeRussian(ru, "Юля <<я ").text)
        // A word whose capital was auto caps' stays as before.
        assertEquals(typeRussian(before, "Юля <<я ", autoCapitals = true).text, typeRussian(ru, "Юля <<я ", autoCapitals = true).text)
    }

    private class Typed(val text: String, val rechecks: List<Map<String, Any?>>)

    /**
     * [text] typed into a session of [c] in a field that holds [field] (not typed in this session), "<" a
     * Backspace: its capitals with Shift, or put in by auto caps (all of them with [autoCapitals], the
     * first letter's with [autoFirst]); with [late], the corrector loads only once the text is typed (#285).
     */
    private fun typeRussian(
        c: Corrector, text: String, autoCapitals: Boolean = false, late: Boolean = false, field: String = "и ", autoFirst: Boolean = false,
    ): Typed {
        var current: Corrector? = if (late) null else c
        val editor = Editor(field)
        val session = AutocorrectSession(editor) { current }
        val rechecks = ArrayList<Map<String, Any?>>()
        session.trace = { event, fields -> if (event == "recheck") rechecks += fields.toMap() }
        for ((i, ch) in text.withIndex()) when (ch) {
            ' ' -> session.onSpace()
            '<' -> session.onBackspace { editor.deleteBefore(1) }
            else -> session.onLetter(ch.toString(), autoCapital = ch.isUpperCase() && (autoCapitals || autoFirst && i == 0))
        }
        if (late) {
            current = c
            session.onCorrectorReady()
        }
        return Typed(editor.toString(), rechecks)
    }

    /** Editor with the cursor at the end of its text and nothing after it, like InputConnection. */
    private class Editor(initial: String) : TextTarget {
        val text = StringBuilder(initial)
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
}
