package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The long-press options picked most come first (#120): the counts and the rule. */
class LongPressPicksTest {

    private val a = listOf("@", "á", "à", "ä")

    private class MemoryStore : LongPressPicks.Store {
        var text: String? = null
        override fun get(): String? = text
        override fun put(value: String?) { text = value }
    }

    private fun picks(store: MemoryStore = MemoryStore()) = LongPressPicks(store)

    @Test
    fun `nothing picked keeps the key's own order`() {
        assertEquals(a, picks().order("English", "a", a))
    }

    @Test
    fun `one pick does not move anything, the second one does`() {
        val picks = picks()
        picks.picked("English", "a", "ä")
        assertEquals(a, picks.order("English", "a", a))
        picks.picked("English", "a", "ä")
        assertEquals(listOf("ä", "@", "á", "à"), picks.order("English", "a", a))
    }

    @Test
    fun `only the most picked moves first, the others keep their own order`() {
        val counts = mapOf("à" to 5, "ä" to 3)
        assertEquals(listOf("à", "@", "á", "ä"), LongPressPicks.order(a, counts))
    }

    @Test
    fun `a tie keeps the one that comes first in the key's own order`() {
        assertEquals(listOf("á", "@", "à", "ä"), LongPressPicks.order(a, mapOf("ä" to 4, "á" to 4)))
        // The key's own first option tied with another: nothing moves.
        assertEquals(a, LongPressPicks.order(a, mapOf("@" to 3, "ä" to 3)))
    }

    @Test
    fun `the first option picked most keeps the order as it is`() {
        assertEquals(a, LongPressPicks.order(a, mapOf("@" to 9, "à" to 4)))
    }

    @Test
    fun `an option no longer on the key is left out`() {
        assertEquals(a, LongPressPicks.order(a, mapOf("é" to 9)))
    }

    @Test
    fun `counts are kept per page and per key`() {
        val picks = picks()
        repeat(2) { picks.picked("English", "a", "à") }
        assertEquals(a, picks.order("Русский", "a", a))
        assertEquals(a, picks.order("English", "s", a))
        assertEquals("à", picks.order("English", "a", a).first())
    }

    @Test
    fun `counts survive a new instance on the same store`() {
        val store = MemoryStore()
        repeat(3) { picks(store).picked("עברית", "פ", "ף") }
        assertEquals(mapOf("ף" to 3), picks(store).counts("עברית", "פ"))
        assertEquals(listOf("ף", "פּ"), picks(store).order("עברית", "פ", listOf("פּ", "ף")))
    }

    @Test
    fun `clear forgets every count`() {
        val store = MemoryStore()
        val picks = picks(store)
        repeat(2) { picks.picked("English", "a", "à") }
        picks.clear()
        assertNull(store.text)
        assertEquals(a, picks.order("English", "a", a))
    }

    @Test
    fun `the table keeps the keys picked last, up to its size`() {
        val picks = picks()
        for (i in 0..LongPressPicks.MAX_KEYS) picks.picked("English", "k$i", "x")
        assertEquals(emptyMap<String, Int>(), picks.counts("English", "k0"))
        assertEquals(mapOf("x" to 1), picks.counts("English", "k1"))
        assertEquals(mapOf("x" to 1), picks.counts("English", "k${LongPressPicks.MAX_KEYS}"))
    }

    @Test
    fun `a key picked again counts as recent and is kept`() {
        val picks = picks()
        picks.picked("English", "k0", "x")
        for (i in 1 until LongPressPicks.MAX_KEYS) picks.picked("English", "k$i", "x")
        picks.picked("English", "k0", "x") // k0 is now the most recent
        picks.picked("English", "new", "x") // one too many: k1 goes, not k0
        assertEquals(mapOf("x" to 2), picks.counts("English", "k0"))
        assertEquals(emptyMap<String, Int>(), picks.counts("English", "k1"))
    }

    @Test
    fun `counts are halved before they grow past their cap, and keep their order`() {
        val picks = picks()
        repeat(LongPressPicks.MAX_COUNT) { picks.picked("English", "a", "à") }
        repeat(4) { picks.picked("English", "a", "ä") }
        repeat(1) { picks.picked("English", "a", "á") }
        picks.picked("English", "a", "à") // past the cap: everything halves
        val counts = picks.counts("English", "a")
        assertTrue("à: ${counts["à"]}", counts.getValue("à") <= LongPressPicks.MAX_COUNT)
        assertEquals(2, counts["ä"])
        assertNull("a count halved to nothing goes", counts["á"])
        assertEquals("à", picks.order("English", "a", a).first())
    }

    @Test
    fun `a key keeps at most its cap of options, the least picked going first`() {
        val picks = picks()
        repeat(3) { picks.picked("English", "a", "keep") }
        for (i in 0 until LongPressPicks.MAX_OPTIONS) picks.picked("English", "a", "o$i")
        val counts = picks.counts("English", "a")
        assertEquals(LongPressPicks.MAX_OPTIONS, counts.size)
        assertEquals(3, counts["keep"])
    }

    @Test
    fun `a damaged or foreign table is read as far as it makes sense`() {
        val store = MemoryStore().apply { text = "English\ta\tà\t3\nbroken\nEnglish\ts\t#\tx\nEnglish\td\t&\t-2\t*\t2\n\n" }
        val picks = picks(store)
        assertEquals(mapOf("à" to 3), picks.counts("English", "a"))
        assertEquals(emptyMap<String, Int>(), picks.counts("English", "s"))
        assertEquals(mapOf("*" to 2), picks.counts("English", "d"))
    }

    @Test
    fun `a name with a tab or a line break is never counted`() {
        val store = MemoryStore()
        val picks = picks(store)
        picks.picked("Eng\tlish", "a", "à")
        picks.picked("English", "a\n", "à")
        picks.picked("English", "a", "\tà")
        picks.picked("English", "", "à")
        assertNull(store.text)
    }
}
