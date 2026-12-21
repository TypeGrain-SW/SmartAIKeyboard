package com.github.dm17ryk.smartaikeyboard.layout

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.layout.LargeKeysLayout.Arrangement
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Large keys layout (#387): four letter rows built from every layout file, the digits on the first ten keys. */
class LargeKeysLayoutTest {

    /** The app's layouts and the simulator's test-only ones (Arabic, German, Ukrainian). */
    private val layouts: Map<String, KeyboardSpec> =
        TestData.shippedLanguages.associateWith { TestData.spec(it) } +
            File(TestData.resourceDir, "sim/lang").listFiles { f -> File(f, "layout.xml").isFile }.orEmpty()
                .associate { it.name to TestData.spec(File(it, "layout.xml")) }

    private fun labels(rows: List<RowSpec>) = rows.map { row -> row.keys.map { it.label } }

    @Test
    fun `every layout gets four rows with its keys in reading order`() {
        assertTrue(layouts.keys.containsAll(listOf("en", "ru", "he", "ar", "de", "uk")))
        for ((lang, spec) in layouts) for (arrangement in Arrangement.entries) {
            val large = LargeKeysLayout.reflow(spec, arrangement)
            val name = "$lang $arrangement"
            assertEquals(name, LargeKeysLayout.LETTER_ROWS, large.rows.size)
            assertEquals(name, labels(spec.rows.drop(1)).flatten(), labels(large.rows).flatten())
            assertTrue(name, large.rows.all { it.keys.isNotEmpty() })
            assertEquals(name, spec.cased, large.cased)
            assertEquals(name, spec.label to spec.name, large.label to large.name)
        }
    }

    @Test
    fun `even rows hold the same number of keys`() {
        assertEquals(listOf(7, 7, 6, 6), sizes("en", Arrangement.EVEN))
        assertEquals(listOf(8, 8, 8, 7), sizes("ru", Arrangement.EVEN))
        assertEquals(listOf(8, 7, 7, 7), sizes("he", Arrangement.EVEN))
        assertEquals(
            listOf("qwertyu", "iopasdf", "ghjklz", "xcvbnm"),
            LargeKeysLayout.reflow(layouts.getValue("en"), Arrangement.EVEN).rows.map { r -> r.keys.joinToString("") { it.label } },
        )
    }

    @Test
    fun `rows of the layout keep their keys, the widest cut in two`() {
        assertEquals(listOf(5, 5, 9, 7), sizes("en", Arrangement.ROWS))
        // All three rows of the Russian page are 11 keys wide with Shift and Delete: the top one is cut.
        assertEquals(listOf(6, 5, 11, 9), sizes("ru", Arrangement.ROWS))
        assertEquals(listOf(5, 5, 10, 9), sizes("he", Arrangement.ROWS))
        assertEquals(
            listOf("qwert", "yuiop", "asdfghjkl", "zxcvbnm"),
            LargeKeysLayout.reflow(layouts.getValue("en"), Arrangement.ROWS).rows.map { r -> r.keys.joinToString("") { it.label } },
        )
        // A last row wider than the others with Shift and Delete is the one cut.
        assertEquals(listOf(9, 9, 5, 4), LargeKeysLayout.rowSizes(listOf(9, 9, 9), edgeKeys = 2, Arrangement.ROWS))
    }

    @Test
    fun `even width counts Shift and Delete as keys of the last row`() {
        assertEquals(listOf(7, 7, 7, 5), sizes("en", Arrangement.EVEN_WIDTH))
        assertEquals(listOf(9, 8, 8, 6), sizes("ru", Arrangement.EVEN_WIDTH))
        // Hebrew has no Shift: only Delete shares the last row.
        assertEquals(listOf(8, 8, 7, 6), sizes("he", Arrangement.EVEN_WIDTH))
        val en = sizes("en", Arrangement.EVEN_WIDTH)
        assertEquals(1, LargeKeysLayout.keyShares(en, edgeKeys = 2).distinct().size)
    }

    @Test
    fun `the digits are the first long press and the corner of the first ten keys`() {
        for ((lang, spec) in layouts) for (arrangement in Arrangement.entries) {
            val keys = LargeKeysLayout.reflow(spec, arrangement).rows.flatMap { it.keys }
            val standard = spec.rows.drop(1).flatMap { it.keys }
            val digits = spec.rows.first().keys.map { it.label }
            keys.forEachIndexed { i, key ->
                val name = "$lang $arrangement '${key.label}'"
                if (i < digits.size) {
                    assertEquals(name, digits[i], key.hintText)
                    assertEquals(name, listOf(digits[i]) + standard[i].options.filter { it != digits[i] }, key.options)
                } else {
                    assertEquals(name, standard[i], key)
                }
            }
        }
    }

    @Test
    fun `long presses written with spaces keep working`() {
        val spec = KeyboardSpec(listOf(
            RowSpec(listOf(KeySpec("1"), KeySpec("2"))),
            RowSpec(listOf(KeySpec("a", "gʹ x"), KeySpec("b", "%"), KeySpec("c"), KeySpec("d"))),
        ))
        val keys = LargeKeysLayout.reflow(spec, Arrangement.EVEN).rows.flatMap { it.keys }
        assertEquals(listOf("1", "gʹ", "x"), keys[0].options)
        assertEquals(listOf("2", "%"), keys[1].options)
        assertEquals(null, keys[2].longPress)
    }

    @Test
    fun `letter keys get wider`() {
        for (lang in listOf("en", "ru", "he")) {
            val spec = layouts.getValue(lang)
            val edge = LargeKeysLayout.edgeKeys(spec.cased)
            val today = LargeKeysLayout.keyShares(spec.rows.drop(1).map { it.keys.size }, edge).min()
            for (arrangement in listOf(Arrangement.EVEN, Arrangement.EVEN_WIDTH)) {
                val large = LargeKeysLayout.keyShares(sizes(lang, arrangement), edge).min()
                assertTrue("$lang $arrangement: ${large / today}", large / today >= MIN_GAIN)
            }
        }
    }

    @Test
    fun `keys across counts the fullest row with Shift and Delete`() {
        val across = mapOf("en" to 7, "ru" to 9, "he" to 8)
        for ((lang, n) in across) {
            val large = LargeKeysLayout.reflow(layouts.getValue(lang), Arrangement.EVEN_WIDTH)
            assertEquals(lang, n, LargeKeysLayout.keysAcross(large))
        }
        // Today's English page: ten digits and qwertyuiop.
        assertEquals(10, LargeKeysLayout.keysAcross(layouts.getValue("en")))
    }

    @Test
    fun `with the number row on, the digit row stays above the same four letter rows`() {
        for ((lang, spec) in layouts) {
            val without = LargeKeysLayout.reflow(spec, Arrangement.EVEN_WIDTH)
            val with = LargeKeysLayout.reflow(spec, Arrangement.EVEN_WIDTH, digitRow = true)
            assertEquals(lang, LargeKeysLayout.LETTER_ROWS + 1, with.rows.size)
            assertEquals(lang, spec.rows.first(), with.rows.first())
            assertTrue(lang, with.digitRow && with.largeKeys && without.largeKeys && !without.digitRow)
            // The letter keys are today's keys, without the digits moved onto them.
            assertEquals(lang, spec.rows.drop(1).flatMap { it.keys }, with.rows.drop(1).flatMap { it.keys })
            assertEquals(lang, without.rows.map { it.keys.size }, with.rows.drop(1).map { it.keys.size })
            // The digit row is not a letter row: the letter keys keep their width.
            assertEquals(lang, LargeKeysLayout.keysAcross(without), LargeKeysLayout.keysAcross(with))
        }
    }

    @Test
    fun `without the number row, the usual layout keeps its rows and the top keys take the digits`() {
        for ((lang, spec) in layouts) {
            val plain = LargeKeysLayout.withoutDigitRow(spec)
            assertEquals(lang, spec.rows.drop(1).map { r -> r.keys.map { it.label } }, plain.rows.map { r -> r.keys.map { it.label } })
            assertTrue(lang, !plain.digitRow && !plain.largeKeys)
            val digits = spec.rows.first().keys.map { it.label }
            val keys = plain.rows.flatMap { it.keys }
            digits.forEachIndexed { i, digit ->
                assertEquals("$lang '${keys[i].label}'", digit, keys[i].hintText)
                assertEquals("$lang '${keys[i].label}'", digit, keys[i].options.first())
            }
        }
    }

    private fun sizes(lang: String, arrangement: Arrangement) =
        LargeKeysLayout.reflow(layouts.getValue(lang), arrangement).rows.map { it.keys.size }

    private companion object {
        /** The narrowest letter key of the even arrangements, against today's narrowest. */
        const val MIN_GAIN = 1.2
    }
}
