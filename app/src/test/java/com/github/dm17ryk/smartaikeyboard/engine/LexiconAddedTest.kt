package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

/**
 * The words after an "#added" line (#761, #868) are counted words, but the shares of the other words, and so
 * every limit made from them, are what they were without the added words.
 */
class LexiconAddedTest {
    private fun load(text: String) = Lexicon.load(StringReader(text).buffered())

    private val own = "מים\t1000\nבית\t500\nעץ\t100\n"
    private val added = "#added by a tool\nצ'יפס\t800\nג'ינס\t50\n"
    private val generated = "#generated forms\nשולחן\t5\n"

    @Test
    fun `the shares of the list's own words do not move when words are added`() {
        val plain = load(own + generated)
        val with = load(own + added + generated)
        for (w in listOf("מים", "בית", "עץ")) {
            assertEquals(w, plain.logProb(w)!!, with.logProb(w)!!, 0.0)
        }
    }

    @Test
    fun `an added word has a share of the list's own total, and is a counted word`() {
        val with = load(own + added + generated)
        val total = 1600.0
        assertEquals(Math.log(800 / total), with.logProb("צ'יפס")!!, 1e-12)
        assertTrue(with.countedWords().containsAll(listOf("צ'יפס", "ג'ינס", "מים")))
        assertFalse(with.countedWords().contains("שולחן"))
        assertNotNull(with.rank("ג'ינס"))
    }

    @Test
    fun `the corpus cut stays the rarest of the list's own words`() {
        val plain = load(own + generated)
        val with = load(own + added + generated)
        // A generated form scores as the rarest counted word: the cut does not drop to an added word's count.
        assertEquals(plain.logProb("שולחן")!!, with.logProb("שולחן")!!, 0.0)
        assertEquals(plain.logProb("עץ")!!, with.logProb("שולחן")!!, 0.0)
    }

    @Test
    fun `a list without the marker reads as before`() {
        val a = load(own)
        assertEquals(Math.log(1000 / 1600.0), a.logProb("מים")!!, 1e-12)
        val b = load(own + generated)
        assertEquals(Math.log(1000 / 1600.0), b.logProb("מים")!!, 1e-12)
    }
}
