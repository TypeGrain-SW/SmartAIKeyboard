package com.github.dm17ryk.smartaikeyboard.engine.nlm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The model's context: words as it was trained on them, the current sentence only (#489). */
class NeuralTextTest {

    @Test
    fun `words are lower-case runs of letters`() {
        assertEquals(listOf("hello", "world", "it", "s", "ok"), NeuralText.words("Hello, World! It's 42 OK"))
        assertEquals(listOf("привет", "мир"), NeuralText.words("Привет,мир"))
        assertEquals(emptyList<String>(), NeuralText.words(" 12 ... "))
    }

    @Test
    fun `Hebrew points are dropped`() {
        assertEquals(listOf("שלום"), NeuralText.words("שָׁלוֹם"))
    }

    @Test
    fun `one word or none`() {
        assertEquals("cat", NeuralText.word("Cat."))
        assertNull(NeuralText.word("don't"))
        assertNull(NeuralText.word("42"))
    }

    @Test
    fun `the context is the sentence the cursor is in`() {
        assertEquals(listOf("how", "are"), NeuralText.words(NeuralText.currentSentence("Hi. I'm fine! So? how are ")))
        assertEquals(listOf("new", "line"), NeuralText.words(NeuralText.currentSentence("old words\nnew line ")))
        assertEquals(listOf("no", "end"), NeuralText.words(NeuralText.currentSentence("no end ")))
    }

    @Test
    fun `a sentence ends at its mark, spaces aside`() {
        assertTrue(NeuralText.endsSentence("Done. "))
        assertTrue(NeuralText.endsSentence(""))
        assertTrue(NeuralText.endsSentence("line\n"))
        assertFalse(NeuralText.endsSentence("going "))
    }
}
