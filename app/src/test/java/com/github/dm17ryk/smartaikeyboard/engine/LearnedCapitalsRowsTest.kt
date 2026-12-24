package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

/**
 * What the personal store needs of the learned capitals (#679): the rows that changed since the last
 * save, the text lines of a backup, the deletion of a word. The counting itself is [com.github.dm17ryk.smartaikeyboard.ime.LearnedCapitalsTest].
 */
class LearnedCapitalsRowsTest {
    private var now = 1_000L
    private fun capitals() = LearnedCapitals { now }

    @Test
    fun `a count notes its word as changed, once taken nothing is left`() {
        val c = capitals()
        assertFalse(c.hasChanges)
        c.noteCapital("зорбекс", "Зорбекс")
        c.noteCapital("альфа", "Альфа")
        assertTrue(c.hasChanges)
        val taken = c.takeChanges()
        assertEquals(setOf("зорбекс", "альфа"), taken.words)
        assertFalse(taken.whole)
        assertTrue(c.takeChanges().isEmpty)
        assertFalse(c.hasChanges)
    }

    @Test
    fun `a lower-case use of a word with no row changes nothing, one with a row does`() {
        val c = capitals()
        assertFalse(c.noteLower("зорбекс"))
        assertFalse(c.hasChanges)
        c.noteCapital("зорбекс", "Зорбекс")
        c.takeChanges()
        assertTrue(c.noteLower("зорбекс"))
        assertEquals(setOf("зорбекс"), c.takeChanges().words)
        assertTrue(c.noteUndone("зорбекс"))
        assertEquals(setOf("зорбекс"), c.takeChanges().words)
        assertFalse(c.noteUndone("нет"))
        assertFalse(c.hasChanges)
    }

    @Test
    fun `changes that were not written are given back, a whole one stays whole`() {
        val c = capitals()
        c.noteCapital("зорбекс", "Зорбекс")
        val first = c.takeChanges()
        c.noteCapital("альфа", "Альфа")
        c.giveBack(first)
        assertEquals(setOf("зорбекс", "альфа"), c.takeChanges().words)

        c.clear()
        val whole = c.takeChanges()
        assertTrue(whole.whole)
        c.giveBack(whole)
        c.noteCapital("бета", "Бета")
        val again = c.takeChanges()
        assertTrue(again.whole)
        assertTrue(again.words.isEmpty())
    }

    @Test
    fun `rows read from the store are no change, and an idle one dropped is`() {
        val used = LearnedCapitals.CLOCK_FLOOR_MS + 10L
        val rows = LearnedCapitals.parse("k\tзорбекс\tЗорбекс\t3\t0\t0\t0\t$used\n")
        val c = capitals().load(rows)
        assertEquals(1, c.size)
        assertFalse(c.hasChanges)
        now = used + 19L * 30 * 24 * 60 * 60 * 1000
        c.dropIdle()
        assertEquals(0, c.size)
        assertEquals(setOf("зорбекс"), c.takeChanges().words)
    }

    @Test
    fun `a row written while the phone's date was wrong is kept as used now, not dropped as idle`() {
        // The clock was at 1970 when the name was noted; the date is right now, years later.
        val rows = LearnedCapitals.parse("k\tзорбекс\tЗорбекс\t3\t0\t0\t0\t5\n")
        now = LearnedCapitals.CLOCK_FLOOR_MS + 400L * 24 * 60 * 60 * 1000
        val c = capitals().load(rows)
        c.dropIdle()
        assertEquals(1, c.size)
        assertEquals(now, c.row("зорбекс")!!.lastUsed)
        assertEquals(setOf("зорбекс"), c.takeChanges().words)
        // Used now, so it is dropped only after the idle time from now on.
        now += 19L * 30 * 24 * 60 * 60 * 1000
        c.dropIdle()
        assertEquals(0, c.size)
    }

    @Test
    fun `a row dated after now, the phone's date was ahead and put right, counts as used now`() {
        val day = 24L * 60 * 60 * 1000
        now = LearnedCapitals.CLOCK_FLOOR_MS + 400 * day
        val future = now + 1500 * day
        val c = capitals().load(LearnedCapitals.parse("k\tзорбекс\tЗорбекс\t3\t0\t0\t0\t$future\n"))
        c.dropIdle()
        assertEquals(now, c.row("зорбекс")!!.lastUsed)
        assertEquals(setOf("зорбекс"), c.takeChanges().words)
        // From now on it is idle like any other, and the trim no longer takes it for the newest.
        now += 19L * 30 * day
        c.dropIdle()
        assertEquals(0, c.size)
    }

    @Test
    fun `rowsOf gives the row as it is now, null for a word that is gone`() {
        val c = capitals()
        c.noteCapital("зорбекс", "Зорбекс")
        c.noteCapital("альфа", "Альфа")
        c.forget("альфа")
        val rows = c.rowsOf(c.takeChanges())
        assertEquals(setOf("зорбекс", "альфа"), rows.keys)
        assertNotNull(rows.getValue("зорбекс"))
        assertNull(rows.getValue("альфа"))
    }

    @Test
    fun `the text lines give the same rows back`() {
        val c = capitals()
        c.noteCapital("марк", "Марк")
        c.noteCapital("марк", "Марк")
        c.noteCapital("марк", "МАРК")
        now = 2_000L
        c.noteLower("марк")
        c.noteUndone("марк")
        c.noteCapital("зорбекс", "Зорбекс")
        val out = StringBuilder().also(c::save).toString()
        assertEquals(3, out.lines().count { it.startsWith("k\t") })

        val back = LearnedCapitals.parse(out)
        assertEquals(c.snapshot(), back)
        assertEquals("Марк", back.getValue("марк").form)
        assertEquals(3, back.getValue("марк").capitalUses)
        assertEquals(1, back.getValue("марк").lowerUses)
        assertEquals(2_000L, back.getValue("марк").undoneAt)
    }

    @Test
    fun `a line that cannot be a row is dropped, every other line is skipped`() {
        val text = listOf(
            "personal-model v1",
            "w\tкот\t3.0",
            "k\tкот\tКот\t2\t0\t0\t0\t5", // right
            "k\tпёс\tСобака\t2\t0\t0\t0\t5", // the form is another word
            "k\tПЁС\tПЁС\t2\t0\t0\t0\t5", // the word is not lower case
            "k\tлис\tЛис\t-1\t0\t0\t0\t5", // a negative count
            "k\tлис\tЛис\t0\t0\t0\t0\t5", // no use at all
            "k\tлис\tЛис\tдва\t0\t0\t0\t5", // not a number
            "k\tлис\tЛис\t2\t0\t0\t5", // a field short
            "k\tлис\tЛис\t2\t0\t0\t0\t5\t7", // a field too many
        ).joinToString("\n")
        assertEquals(setOf("кот"), LearnedCapitals.parse(text).keys)
    }

    @Test
    fun `at most the cap of words are read, the most recently used`() {
        val lines = (0 until LearnedCapitals.MAX_ROWS + 5).joinToString("") { "k\tслово$it\tСлово$it\t2\t0\t0\t0\t${it + 1}\n" }
        val rows = LearnedCapitals.parse(lines)
        assertEquals(LearnedCapitals.MAX_ROWS, rows.size)
        assertTrue(rows.containsKey("слово${LearnedCapitals.MAX_ROWS + 4}"))
        assertFalse(rows.containsKey("слово0"))
    }

    @Test
    fun `a model reader skips the capitals lines, as an older app does`() {
        val model = PersonalModel("ru").apply { learnWord(null, "кот") }
        val text = StringBuilder().also(model::save).also { sb ->
            capitals().also { it.noteCapital("марк", "Марк") }.save(sb)
        }.toString()
        assertTrue(text.contains("\nk\tмарк\tМарк\t"))
        val read = PersonalModel.load("ru", BufferedReader(StringReader(text)))
        assertEquals(model.wordCount("кот"), read.wordCount("кот"), 0.0)
        assertEquals(StringBuilder().also(model::save).toString(), StringBuilder().also(read::save).toString())
    }

    @Test
    fun `a deleted word takes its row along, in any case and with ё as е, and comes back as it was`() {
        val c = capitals()
        c.noteCapital("ёлка", "Ёлка")
        c.noteCapital("мама", "Мама")
        c.takeChanges()
        val dropped = c.forgetWord(ForgottenWord("ЕЛКА"))
        assertEquals(setOf("ёлка"), dropped.keys)
        assertNull(c.row("ёлка"))
        assertNotNull(c.row("мама"))
        assertEquals(setOf("ёлка"), c.takeChanges().words)
        dropped.forEach { (word, row) -> c.restore(word, row) }
        assertEquals("Ёлка", c.row("ёлка")!!.form)
        assertEquals(setOf("ёлка"), c.takeChanges().words)
    }

    @Test
    fun `a deleted form takes the row of a word it is the form of`() {
        val c = capitals()
        c.noteCapital("марк", "Марк")
        assertEquals(setOf("марк"), c.forgetWord(ForgottenWord("Марк")).keys)
        assertEquals(0, c.size)
    }
}
