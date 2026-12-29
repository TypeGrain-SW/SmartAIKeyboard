package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Two words typed apart on purpose are not joined into a far rarer one (#897). */
class WordsApartTest {

    private val ru = RegressionSet.corrector("ru")
    private val en = RegressionSet.corrector("en")

    @Test
    fun `a one-letter word before an abbreviation in small letters stays apart`() {
        for (context in listOf(null, BigramModel.START, "и", "под")) {
            for (word in listOf("с", "в", "у", "о", "к", "об", "на")) assertNull("$context $word ии", ru.tryMerge(word, "ии", context))
        }
    }

    @Test
    fun `two common words stay apart`() {
        for (context in listOf(null, "под")) assertNull(ru.tryMerge("цвет", "очков", context))
        assertNull(en.tryMerge("flash", "cards", "use"))
    }

    @Test
    fun `a word cut in two is still joined`() {
        assertEquals("Например", ru.tryMerge("Напр", "мер"))
        assertEquals("неплох", ru.tryMerge("не", "плох"))
        assertEquals("сегодня", ru.tryMerge("сего", "дня", "а"))
        assertEquals("стороны", ru.tryMerge("сто", "роны", "со"))
        assertEquals("ночью", ru.tryMerge("но", "чью", "вчера"))
        assertEquals("чтобы", ru.tryMerge("что", "бы", "хочу"))
        assertEquals("country", en.tryMerge("coun", "try", "the"))
        assertEquals("downtown", en.tryMerge("down", "town", "traffic"))
        assertEquals("телепорт", ru.tryMerge("теле", "порт"))
    }
}
