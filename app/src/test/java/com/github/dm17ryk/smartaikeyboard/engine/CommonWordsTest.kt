package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Also send corrected words" (#336) keeps a word only when it is among the [Corrector.COMMON_WORDS]
 * most frequent words of the language's built-in dictionary.
 */
class CommonWordsTest {

    @Test
    fun `everyday words are common in their own language only`() {
        val en = TestData.corrector("en")
        listOf("the", "from", "form", "they").forEach { assertTrue(it, en.isCommon(it)) }
        assertFalse(en.isCommon("привет"))
        assertTrue(TestData.corrector("ru").isCommon("привет"))
    }

    @Test
    fun `a word far down the dictionary, an unknown word and a capitalised word are not common`() {
        val lexicon = TestData.lexicon("en")
        val en = TestData.corrector("en")
        assertTrue(lexicon.size > Corrector.COMMON_WORDS)
        assertFalse(en.isCommon(lexicon.word(lexicon.size - 1)))
        assertFalse(en.isCommon(lexicon.word(Corrector.COMMON_WORDS)))
        assertTrue(en.isCommon(lexicon.word(Corrector.COMMON_WORDS - 1)))
        assertFalse(en.isCommon("zqxjv"))
        assertFalse(en.isCommon("The"))
    }

    @Test
    fun `a word the user taught the keyboard is not common`() {
        val en = TestData.corrector("en")
        en.addUserWord("quokkaroo", WordSource.PICKED, inUse = true)
        assertFalse(en.isCommon("quokkaroo"))
    }
}
