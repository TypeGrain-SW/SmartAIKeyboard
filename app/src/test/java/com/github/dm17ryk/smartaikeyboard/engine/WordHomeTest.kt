package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The language a word added or edited by hand goes to, by its letters (#1086). */
class WordHomeTest {
    private fun language(id: String, letters: String) = WordHome.Language(id, letters.codePoints().toArray().toSet())

    private val english = language("en", "abcdefghijklmnopqrstuvwxyz")
    private val french = language("fr", "abcdefghijklmnopqrstuvwxyzéèêàç")
    private val hebrew = language("he", "אבגדהוזחטיכלמנסעפצקרשתךםןףץ")
    private val russian = language("ru", "абвгдеёжзийклмнопрстуфхцчшщъыьэюя")
    private val on = listOf(english, hebrew, russian)

    @Test
    fun `a word goes to the language of its letters, whatever list is open`() {
        assertEquals("he", WordHome.of("שלום", "en", on))
        assertEquals("ru", WordHome.of("ёлка", "he", on))
        assertEquals("en", WordHome.of("quokka", "ru", on))
        assertEquals("he", WordHome.of("צ'יפס", "en", on))
    }

    @Test
    fun `the open list wins among languages with the same letters`() {
        assertEquals("fr", WordHome.of("quokka", "fr", on + french))
        assertEquals("en", WordHome.of("quokka", "en", listOf(french) + on))
        assertEquals("the first that is on", "en", WordHome.of("quokka", "he", on + french))
    }

    @Test
    fun `a letter with a mark goes to the language that has it, else to the one with the letter`() {
        assertEquals("fr", WordHome.of("café", "en", on + french))
        assertEquals("en", WordHome.of("café", "en", on))
        assertEquals("û is in neither, è and é are French", "fr", WordHome.of("crème-brûlée", "en", on + french))
        assertEquals("written as two characters", "fr", WordHome.of("cafe\u0301", "en", on + french))
    }

    @Test
    fun `letters of no language that is on have no home`() {
        assertNull(WordHome.of("γάτα", "en", on))
        assertNull(WordHome.of("שלום", "he", listOf(english, russian)))
        assertNull("one letter is enough", WordHome.of("quokkaγ", "en", on))
    }

    @Test
    fun `a word of two alphabets stays in the open list that has some of them, else goes where most are`() {
        assertEquals("ru", WordHome.of("sms-ку", "ru", on))
        assertEquals("en", WordHome.of("sms-ку", "he", on))
    }

    @Test
    fun `a word without letters stays where it is typed`() {
        assertEquals("he", WordHome.of("24/7", "he", on))
    }
}