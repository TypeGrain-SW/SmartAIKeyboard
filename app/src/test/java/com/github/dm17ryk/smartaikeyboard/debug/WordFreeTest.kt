package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.layout.LargeKeysLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The word-free stand-ins of "Anonymous typing stats" (#336): names from fixed sets and numbers only. */
class WordFreeTest {

    private val en = WordFree.Layout(TestData.letterRows("en"), TestData.shiftKey("en"))

    @Test
    fun `a letter key is told by its row only, any other key by nothing`() {
        assertEquals("top", en.row("q"))
        assertEquals("top", en.row("P"))
        assertEquals("middle", en.row("a"))
        assertEquals("middle", en.row("l"))
        assertEquals("bottom", en.row("z"))
        assertEquals("bottom", en.row("m"))
        assertNull(en.row("SPACE"))
        assertNull(en.row("ф"))
        // No row names a letter: every shipped layout has at least seven letters in each of its rows.
        for (lang in listOf("en", "ru", "he")) {
            val layout = WordFree.Layout(TestData.letterRows(lang), TestData.shiftKey(lang))
            val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
            letters.groupBy { layout.row(it.toString()) }.forEach { (row, inRow) -> assertTrue("$lang $row", inRow.size >= 7) }
        }
    }

    @Test
    fun `with large keys a slip is told by the keys as drawn`() {
        val rows = TestData.letterRows("en")
        val spec = LargeKeysLayout.reflow(TestData.spec("en"), LargeKeysLayout.Arrangement.EVEN_WIDTH)
        val largeRows = spec.rows.map { row -> row.keys.map { it.label } }
        val large = WordFree.Layout(largeRows, KeyGeometry.large(largeRows, spec.cased, rows.maxOf { it.size }))
        // Some pair of letters is near on the standard keys and apart on the wider large keys (#387, #514 review);
        // a slip between them is a neighbour's only where the keys are drawn that way.
        val letters = rows.flatten().mapNotNull { it.singleOrNull()?.lowercaseChar() }.filter(Char::isLetter)
        val pair = letters.flatMap { a -> letters.map { b -> a to b } }.first { (a, b) ->
            a != b && en.geometry.distance(a, b)!! <= WordFree.NEIGHBOUR_DISTANCE &&
                large.geometry.distance(a, b)!! > WordFree.NEIGHBOUR_DISTANCE
        }
        val (meant, typed) = pair
        assertEquals(WordFree.Slip(WordFree.NEIGHBOUR, 0), WordFree.slip("${typed}xx", "${meant}xx", en.geometry))
        assertEquals(WordFree.Slip(WordFree.OTHER_SUBSTITUTION, 0), WordFree.slip("${typed}xx", "${meant}xx", large.geometry))
    }

    @Test
    fun `a slip is told by its kind and place, as the simulator's fit counts it`() {
        fun slip(typed: String, intended: String) = WordFree.slip(typed, intended, en.geometry)
        assertEquals(WordFree.Slip(WordFree.NEIGHBOUR, 1), slip("cst", "cat"))
        assertEquals(WordFree.Slip(WordFree.OTHER_SUBSTITUTION, 1), slip("cpt", "cat"))
        assertEquals(WordFree.Slip(WordFree.OMISSION, 1), slip("ct", "cat"))
        assertEquals(WordFree.Slip(WordFree.DOUBLING, 2), slip("caat", "cat"))
        assertEquals(WordFree.Slip(WordFree.INSERTION, 2), slip("caxt", "cat"))
        assertEquals(WordFree.Slip(WordFree.TRANSPOSITION, 1), slip("cta", "cat"))
        assertEquals(WordFree.Slip(WordFree.SPACE_FOR_LETTER), slip("пр ивет", "привет"))
        assertEquals(WordFree.Slip(WordFree.MISSED_SPACE), slip("ofthe", "of the"))
        assertEquals(WordFree.Slip(WordFree.LETTER_FOR_SPACE), slip("ofxthe", "of the"))
        assertEquals(WordFree.Slip(WordFree.OTHER), slip("dog", "cat"))
        assertNull(slip("Cat", "cat"))
    }

    @Test
    fun `the extra fields carry no letter of the event's words`() {
        val events = listOf(
            "key" to mapOf("k" to "q"),
            "key" to mapOf("k" to "SPACE"),
            "word" to mapOf("typed" to "hllo", "committed" to "hello", "corrected" to true),
            "word" to mapOf("typed" to "cat", "committed" to "cat", "corrected" to false),
            "contraction" to mapOf("typed" to "o'm", "committed" to "i'm"),
            "pick" to mapOf("typed" to "teh", "picked" to "the"),
            "merge" to mapOf("parts" to listOf("пр", "ивет"), "merged" to "привет"),
            "learn_fix" to mapOf("typed" to "hllo", "committed" to "hello", "final" to "hlo"),
            "learn_revert" to mapOf("typed" to "hllo", "corrected" to "hello"),
            "undo" to mapOf("committed" to "hello ", "restored" to "hllo"),
        )
        val extra = events.map { (e, fields) -> WordFree.extra(e, fields, en).toMap() }
        assertEquals(
            listOf(
                mapOf("row" to "top"),
                emptyMap(),
                mapOf("edits" to 1, "slip" to WordFree.OMISSION, "slipAt" to 1),
                mapOf("edits" to 0),
                // The length of the word before the apostrophe: the finished-text check names that one.
                mapOf("len" to 1, "slip" to WordFree.NEIGHBOUR, "slipAt" to 0),
                mapOf("edits" to 1, "slip" to WordFree.TRANSPOSITION, "slipAt" to 1),
                mapOf("lens" to listOf(2, 4), "slip" to WordFree.SPACE_FOR_LETTER),
                mapOf("len" to 4, "slip" to WordFree.DOUBLING, "slipAt" to 2),
                mapOf("len" to 4),
                mapOf("edits" to 1),
            ),
            extra,
        )
        val names = setOf("top", "middle", "bottom") + listOf(
            WordFree.NEIGHBOUR, WordFree.OTHER_SUBSTITUTION, WordFree.OMISSION, WordFree.DOUBLING, WordFree.INSERTION,
            WordFree.TRANSPOSITION, WordFree.LETTER_FOR_SPACE, WordFree.SPACE_FOR_LETTER, WordFree.MISSED_SPACE, WordFree.OTHER,
        )
        extra.flatMap { it.values }.forEach { assertTrue("$it", it is Int || it in names || (it is List<*> && it.all { n -> n is Int })) }
    }

    @Test
    fun `the edit count is bounded, none for a word too long and none worked out for the same word`() {
        assertEquals(0, WordFree.edits("cat", "cat"))
        assertEquals(1, WordFree.edits("form", "from"))
        assertEquals(2, WordFree.edits("form", "fxom"))
        val long = "a".repeat(WordFree.MAX_EDIT_LENGTH + 1)
        assertNull(WordFree.edits(long, long + "b"))
        assertEquals(0, WordFree.edits(long, long))
        val atLimit = long.dropLast(1)
        assertEquals(1, WordFree.edits(atLimit.dropLast(1), atLimit))
        assertEquals(emptyMap<String, Any?>(), WordFree.extra("word", mapOf("typed" to long, "committed" to long + "b", "corrected" to false), en).toMap())
    }
}
