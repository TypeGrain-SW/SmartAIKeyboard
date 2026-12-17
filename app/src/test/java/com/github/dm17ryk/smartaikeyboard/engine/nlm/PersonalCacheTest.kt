package com.github.dm17ryk.smartaikeyboard.engine.nlm

import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The personal layer of the neural predictions (#489): counts, mix weight, the message being typed. */
class PersonalCacheTest {

    @Test
    fun `nothing typed gives no weight and no probability`() {
        val c = PersonalCache()
        c.update(null)
        assertEquals(0.0, c.weight(), 0.0)
        assertEquals(0.0, c.probability("a", "b"), 0.0)
    }

    @Test
    fun `Witten-Bell over the user's pairs and words`() {
        val m = PersonalModel("en")
        m.learnWord(null, "a")
        m.learnWord("a", "b")
        m.learnWord("a", "c")
        m.learnWord("a", "b")
        val c = PersonalCache().also { it.update(m) }
        // Words: a 1, b 2, c 1 (N = 4). After "a": b 2, c 1 -> 2 types, 3 uses.
        assertEquals((2 + 2 * 0.5) / (3 + 2), c.probability("a", "b"), 1e-9)
        assertEquals((0 + 2 * 0.25) / (3 + 2), c.probability("a", "a"), 1e-9)
        assertEquals(0.25, c.probability("zzz", "c"), 1e-9) // never followed anything: the word's own share
        assertEquals(0.0, c.probability("a", "never"), 0.0)
        assertEquals(listOf("b", "c"), c.likelyAfter("a", 5))
    }

    @Test
    fun `the weight grows with the amount of the user's text`() {
        val c = PersonalCache(maxWeight = 0.3, halfWeightWords = 100.0)
        val m = PersonalModel("en")
        repeat(100) { m.learnWord(null, "w$it") }
        c.update(m)
        assertEquals(0.15, c.weight(), 1e-9)
        repeat(900) { m.learnWord(null, "x$it") }
        c.update(m, now = Long.MAX_VALUE)
        assertTrue(c.weight() > 0.27)
    }

    @Test
    fun `the message being typed counts, and is replaced when it changes`() {
        val c = PersonalCache()
        c.update(null)
        c.noteMessage(listOf("see", "you", "soon"))
        assertEquals((1 + 1.0 / 3) / 2, c.probability("you", "soon"), 1e-9)
        c.noteMessage(listOf("see", "you", "soon", "bye"))
        assertEquals(listOf("bye"), c.likelyAfter("soon", 3))
        c.noteMessage(listOf("hello"))
        assertEquals(emptyList<String>(), c.likelyAfter("you", 3))
        assertEquals(1.0, c.probability(null, "hello"), 1e-9)
    }

    @Test
    fun `a model read again keeps the message's words`() {
        val m = PersonalModel("en")
        m.learnWord(null, "Hi")
        val c = PersonalCache()
        c.update(m)
        c.noteMessage(listOf("hi", "there"))
        m.learnWord("hi", "you")
        c.update(m, now = Long.MAX_VALUE)
        assertEquals(listOf("there", "you").sorted(), c.likelyAfter("hi", 3).sorted())
        assertEquals(2.0 / 4, c.probability(null, "hi"), 1e-9) // "Hi" learned, read in lower case
    }
}
