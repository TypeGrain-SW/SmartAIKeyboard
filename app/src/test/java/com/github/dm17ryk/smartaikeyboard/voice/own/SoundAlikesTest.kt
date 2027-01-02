package com.github.dm17ryk.smartaikeyboard.voice.own

import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import org.junit.Assert.assertEquals
import org.junit.Test

class SoundAlikesTest {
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
    fun `a word on the Never suggest list is not put in, from the moment it is there`() {
        var blocked = BlockedWords.EMPTY
        val own = SoundAlikes(Hints(listOf("Кочамо", "Соланки"), blocked = { blocked }) { false })
        assertEquals("Кочамо и Соланки", own.fix("Качама и Саланки"))
        blocked = BlockedWords.of(listOf("кочамо"))
        assertEquals("Качама и Соланки", own.fix("Качама и Саланки"))
        assertEquals("what was heard stays", "Кочамо", own.fix("Кочамо"))
        blocked = BlockedWords.EMPTY
        assertEquals("Кочамо и Соланки", own.fix("Качама и Саланки"))
    }

    @Test
    fun `of two words that sound the same the one that is not blocked is left`() {
        val blocked = BlockedWords.of(listOf("Качама"))
        assertEquals("Кочамо", SoundAlikes(Hints(listOf("Кочамо", "Качама"), blocked = { blocked }) { false }).fix("Кочама"))
    }

    @Test
    fun `without a dictionary nothing is replaced`() {
        assertEquals("Качама", SoundAlikes(Hints(listOf("Кочамо"))).fix("Качама"))
    }
}
