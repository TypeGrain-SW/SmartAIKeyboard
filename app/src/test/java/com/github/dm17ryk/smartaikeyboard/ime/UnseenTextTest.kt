package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the log tells of a field that held text when it was opened (the review of #1242). */
class UnseenTextTest {
    private val unseen = UnseenText()

    private fun word(typed: String, context: String?) = listOf<Pair<String, Any?>>("typed" to typed, "len" to typed.length, "context" to context, "committed" to typed)

    private fun shown(event: String, fields: List<Pair<String, Any?>>, began: String? = null) = unseen.shown(event, fields, began).toMap()

    @Test
    fun `before voice typing was used nothing is hidden, nor looked at`() {
        unseen.fieldStarted(watches = false) { error("not asked") }
        unseen.goesOn { error("not asked") }
        val fields = word("cat", "secret")
        assertEquals(fields, unseen.shown("word", fields, "ca"))
        assertFalse(unseen.holds)
    }

    @Test
    fun `a field opened empty is logged as ever`() {
        unseen.fieldStarted(watches = true) { false }
        val fields = word("cat", "the")
        assertEquals(fields, unseen.shown("word", fields, null))
        assertFalse(unseen.holds)
    }

    @Test
    fun `in a field with text the words typed there are shown, those around them are not`() {
        unseen.fieldStarted(watches = true) { true }
        assertTrue(unseen.holds)
        val first = shown("word", word("cat", "secret"))
        assertEquals(listOf("cat", "cat", "******", 3), listOf(first["typed"], first["committed"], first["context"], first["len"]))
        assertEquals("typed here before", "cat", shown("word", word("dog", "cat"))["context"])
        assertEquals(BigramModel.START, shown("word", word("Dog", BigramModel.START))["context"])
    }

    @Test
    fun `a word of the field that is changed by hand, tapped or offered for shows nothing`() {
        unseen.fieldStarted(watches = true) { true }
        assertEquals("******", shown("pick_up", listOf("word" to "secret", "undone" to false))["word"])
        val offered = shown("suggest", listOf("word" to "secrets", "shown" to listOf("secrets", "secret")), began = "secret")
        assertEquals("*******", offered["word"])
        assertEquals(listOf("*******", "******"), offered["shown"])
        assertEquals("*******", shown("word", word("secrets", null), began = "secret")["typed"])
        assertEquals("******", shown("cursor_word", listOf("word" to "secret", "context" to null, "shown" to listOf("secret")))["word"])
        // Nor is it taken for a typed one after that.
        unseen.finished("secrets", "secrets", began = "secret")
        assertEquals("*******", shown("word", word("dog", "secrets"))["context"])
    }

    @Test
    fun `a word typed here and picked up again is shown`() {
        unseen.fieldStarted(watches = true) { true }
        shown("word", word("cat", null))
        assertEquals("cat", shown("pick_up", listOf("word" to "cat"))["word"])
        assertEquals("car", shown("word", word("car", null), began = "cat")["typed"])
    }

    @Test
    fun `a word joined with one of the field shows neither`() {
        unseen.fieldStarted(watches = true) { true }
        val parts = shown("merge", listOf("parts" to listOf("sec", "ret"), "merged" to "secret"))
        assertEquals(listOf("***", "***"), parts["parts"])
        assertEquals("******", parts["merged"])
        shown("word", word("foot", null))
        assertEquals("football", shown("merge", listOf("parts" to listOf("foot", "ball"), "merged" to "football"))["merged"])
    }

    @Test
    fun `what is learned by comparing with the field is shown only of typed words, also when it comes late`() {
        unseen.fieldStarted(watches = true) { true }
        shown("word", word("teh", null))
        fun learned(final: String) = shown("learn_fix", listOf("typed" to "teh", "committed" to "teh", "final" to final))["final"]
        assertEquals("******", learned("secret"))
        shown("word", word("the", null))
        assertEquals("the", learned("the"))
        unseen.fieldStarted(watches = true) { false }
        assertEquals("the", learned("the"))
        assertEquals("******", learned("secret"))
    }

    @Test
    fun `a field that goes on with other text holds it, one with the typed words does not`() {
        unseen.fieldStarted(watches = true) { false }
        shown("word", word("Hello", null))
        unseen.goesOn("wor") { "Hello, wor" }
        assertFalse(unseen.holds)
        unseen.goesOn { "Hello secret" }
        assertTrue(unseen.holds)
        unseen.emptied()
        assertFalse(unseen.holds)
        unseen.goesOn { null }
        assertTrue("not known", unseen.holds)
    }
}
