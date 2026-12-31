package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Everyday Russian words the subtitle list had no form of (#788), from tools/dict_paradigms/seeds/ru.txt: known in
 * their usual forms, their slips put right, and the forms that would take a common word's fixes left out.
 */
class RussianBaseWordsTest {
    private val ru = TestData.corrector("ru")

    @Test
    fun `the words of the issue are known in their usual forms and stay as typed`() {
        val forms = listOf(
            "аппликация", "аппликации", "аппликацию", "аппликацией", "эмулировать", "эмулирует", "эмулировал",
            "эмулятор", "эмулятора", "эмуляторы", "таг", "тага", "таги", "тагов",
            "проулок", "проулке", "изъявил", "укоренились", "разучивать", "строптивый", "суетливый",
        )
        assertEquals(emptyList<String>(), forms.filterNot(ru::isKnown))
        for (previous in listOf(null, "и")) {
            assertEquals("$previous", emptyList<String>(), forms.filter { ru.correct(it, previous).autoCorrection != null })
        }
    }

    @Test
    fun `a slip in such a word is put right or offered`() {
        for ((typed, meant) in listOf(
            "жмулировпть" to "эмулировать", "эмулчтор" to "эмулятор", "строптивфй" to "строптивый",
            "изъявмл" to "изъявил", "укоренмлись" to "укоренились", "разучивпть" to "разучивать", "проулрк" to "проулок",
        )) assertEquals(typed, meant, ru.correct(typed).autoCorrection)
        for ((typed, meant) in listOf("апликацию" to "аппликацию", "апликации" to "аппликации")) {
            assertEquals(typed, meant, ru.correct(typed).suggestions.first().text)
        }
    }

    @Test
    fun `a common word keeps the fixes a rare form near it would take`() {
        for (form in listOf("прядке", "прядок", "доже", "тужа", "млей")) assertTrue(form, !ru.isKnown(form))
        for ((typed, meant) in listOf("прядке" to "порядке", "тужа" to "туда")) {
            assertEquals(typed, meant, ru.correct(typed).suggestions.first().text)
        }
    }
}
