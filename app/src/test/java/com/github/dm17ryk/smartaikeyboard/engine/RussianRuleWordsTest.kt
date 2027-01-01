package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Russian nouns and verbs in -ся the list had no form of, chosen by a rule (#788), from
 * tools/dict_paradigms/seeds/ru.txt: known in their usual forms, and the forms that would take a common word's
 * fixes left out.
 */
class RussianRuleWordsTest {
    private val ru = TestData.corrector("ru")

    @Test
    fun `the words of the log are known in their forms and stay as typed`() {
        val forms = listOf(
            "десктоп", "десктопа", "десктопу", "десктопом", "десктопе", "десктопы", "десктопов", "десктопам",
            "десктопами", "десктопах", "продувается", "продуваются", "продувался", "продувалась", "продувались",
            "продуваться", "маршрутка", "маршрутки", "кофемолка", "светодиод", "анализируется", "взвешивается",
        )
        assertEquals(emptyList<String>(), forms.filterNot(ru::isKnown))
        for (previous in listOf(null, "и")) {
            assertEquals("$previous", emptyList<String>(), forms.filter { ru.correct(it, previous).autoCorrection != null })
        }
    }

    @Test
    fun `a slip in such a word is put right`() {
        for ((typed, meant) in listOf("десктрп" to "десктоп", "продувпются" to "продуваются", "кофемрлка" to "кофемолка")) {
            assertEquals(typed, meant, ru.correct(typed).autoCorrection)
        }
    }

    @Test
    fun `a common word keeps the fixes a rare form near it would take`() {
        for (form in listOf("двушка", "зачес", "обираюсь", "быт")) assertTrue(form, !ru.isKnown(form))
        for ((typed, meant) in listOf("зачес" to "зачем", "обираюсь" to "собираюсь", "двушка" to "девушка")) {
            assertEquals(typed, meant, ru.correct(typed).autoCorrection)
        }
    }
}
