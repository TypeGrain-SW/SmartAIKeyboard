package com.github.dm17ryk.smartaikeyboard.voice.own

import org.junit.Assert.assertEquals
import org.junit.Test

class HintWordsTest {
    private val pieces = HintWords.pieces(sequenceOf("<blk>\t0.0", "\u2581ש\t-3.1", "ש 7", "ל 8", "ו 9", "ם 10", "\u2581ל 11"))

    @Test
    fun `only words the model can write reach the library`() {
        assertEquals(
            listOf("שלום", "לו"),
            HintWords.usable(listOf(" שלום ", "לו", "שלום", "ש", "של:2", "ש/ל", "של ום", "Anna", "שלוםx", "ולו", "#של", ""), pieces),
        )
        assertEquals(emptyList<String>(), HintWords.usable(listOf("שלום"), emptySet()))
    }

    @Test
    fun `not more words than measured`() {
        val letters = ('a'..'z').map { it.toString() }
        val words = letters.flatMap { a -> letters.map { a + it } }
        assertEquals(HintWords.MOST, HintWords.usable(words, letters.toSet() + "\u2581").size)
    }

    private fun fix(text: String, own: List<String>, dictionary: Set<String> = setOf("грот", "поехали", "года", "кода")) =
        SoundAlikes(Hints(own) { it in dictionary }).fix(text)

    @Test
    fun `a word nobody knows that sounds like the user's is the user's`() {
        val own = listOf("Адденбрук", "Мешхеде", "Флагстаффе", "Россби", "Кочамо", "Соланки", "пэпэшка")
        assertEquals(
            "Поехали в Адденбрук, Мешхеде и Флагстаффе: Россби, Кочамо (Соланки).",
            fix("Поехали в Аденбрук, Межхеде и Флакстафе: Росби, Качама (Саланки).", own),
        )
        assertEquals("Пэпэшка и пэпэшка", fix("Пепешка и пепешка", own))
    }

    @Test
    fun `all other words stay`() {
        assertEquals("a word of the dictionary", "года", fix("года", listOf("Кода")))
        assertEquals("a short word", "Кад", fix("Кад", listOf("Код")))
        assertEquals("it is one of the user's", "Качама", fix("Качама", listOf("Кочамо", "Качама")))
        assertEquals("two sound the same", "Кочама", fix("Кочама", listOf("Кочамо", "Качама")))
        assertEquals("nearly alike", "Мендосу", fix("Мендосу", listOf("Мендоса")))
        assertEquals("not Russian", "Bennet", fix("Bennet", listOf("Benet", "Беннет")))
        assertEquals("no words of the user", "Качама", fix("Качама", emptyList()))
    }

    @Test
    fun `without a dictionary nothing is replaced`() {
        assertEquals("Качама", SoundAlikes(Hints(listOf("Кочамо"))).fix("Качама"))
    }
}
