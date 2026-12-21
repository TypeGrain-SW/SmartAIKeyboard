package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The text check's rule packs (#126) as their files say. */
class RulePackTest {

    @Test
    fun `rules, lists and comments`() {
        val pack = RulePack.parse(
            """
            # a comment
            rule a space_before high , .   # after a rule
            rule b repeated_word medium ok=x
            rule c word_form high i=I i'm=I'm
            list x one two
            list x three
            """.trimIndent().lines(),
        )
        assertEquals(listOf("a", "b", "c"), pack.rules.map { it.id })
        assertEquals(listOf(",", "."), pack.rules[0].args)
        assertEquals(Confidence.MEDIUM, pack.rules[1].confidence)
        assertEquals(mapOf("ok" to "x"), pack.rules[1].options)
        assertEquals(listOf("i=I", "i'm=I'm"), pack.rules[2].args)
        assertEquals(setOf("one", "two", "three"), pack.words("x"))
        assertEquals(setOf("one", "two", "three"), pack.words("x,missing"))
        assertTrue(pack.words(null).isEmpty())
    }

    @Test
    fun `a language adds rules and lists and turns common ones off`() {
        val common = "rule a double_space high\nrule b sentence_capital medium\nlist w one\n"
        val own = "off b\nrule c dash_between_words high —\nlist w two\n"
        val pack = RulePack.load(common.reader().buffered(), own.reader().buffered())
        assertEquals(listOf("a", "c"), pack.rules.map { it.id })
        assertEquals(setOf("one", "two"), pack.words("w"))
        assertEquals(listOf("a", "b"), RulePack.load(common.reader().buffered(), null).rules.map { it.id })
    }

    @Test
    fun `a mistake names its line`() {
        for (bad in listOf("rule a nothing high", "rule a double_space sure", "rule a", "list", "off", "frob x")) {
            val e = assertThrows(IllegalArgumentException::class.java) { RulePack.parse(listOf("# ok", bad)) }
            assertTrue(e.message, e.message!!.startsWith("line 2:"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            RulePack.parse(listOf("rule a double_space high", "rule a double_space high"))
        }
    }
}
