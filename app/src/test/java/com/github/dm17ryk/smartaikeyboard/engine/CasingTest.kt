package com.github.dm17ryk.smartaikeyboard.engine

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The capital and small letters of a language, whatever the phone's language is (#1100). */
class CasingTest {

    private val phone = Locale.getDefault()

    @After
    fun tearDown() = Locale.setDefault(phone)

    private fun onEachPhone(check: () -> Unit) {
        for (tag in listOf("tr-TR", "en-US")) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            check()
        }
    }

    @Test
    fun `Turkish and Azerbaijani have two letters i`() = onEachPhone {
        for (lang in listOf("tr", "az")) {
            val casing = Casing.of(lang)
            assertEquals("istanbul", casing.lower("İstanbul"))
            assertEquals("ışık", casing.lower("Işık"))
            assertEquals("ısparta", casing.lower("ISPARTA"))
            assertEquals("İSTANBUL", casing.upper("istanbul"))
            assertEquals("IŞIK", casing.upper("ışık"))
            assertEquals("İ", casing.title('i'))
            assertEquals(listOf('İ', 'I', 'Ş'), "iış".map(casing::upper))
            assertEquals(listOf('i', 'ı', 'ş'), "İIŞ".map(casing::lower))
        }
    }

    @Test
    fun `every other language goes by the plain rules`() = onEachPhone {
        for (lang in listOf("en", "de", "ru", "he", "pt-BR", "uz", "")) {
            val casing = Casing.of(lang)
            assertSame(lang, Casing.PLAIN, casing)
            assertEquals("title", casing.lower("TITLE"))
            assertEquals("TITLE", casing.upper("title"))
            assertEquals('I', casing.upper('i'))
            assertEquals('i', casing.lower('I'))
            assertEquals("I", casing.title('i'))
            assertEquals("Ss", casing.title('ß'))
        }
    }

    @Test
    fun `words that differ in the two letters alone are two words in Turkish`() {
        assertTrue(Casing.of("tr").same("Işık", "IŞIK"))
        assertFalse(Casing.of("tr").same("sık", "sik"))
        assertTrue(Casing.of("en").same("This", "THIS"))
    }

    @Test
    fun `nothing new is made where the plain rules are right`() {
        val word = "This"
        val lower = "this"
        assertSame(lower, Casing.PLAIN.lower(word, lower))
        assertSame(word, Casing.PLAIN.forPlain(word))
        assertEquals("ışık", Casing.of("tr").lower("Işık", "işık"))
        assertEquals("ışık", Casing.of("tr").forPlain("Işık"))
    }
}
