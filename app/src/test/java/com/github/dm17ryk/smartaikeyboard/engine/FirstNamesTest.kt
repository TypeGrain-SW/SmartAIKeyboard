package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Russian first names and the short forms people call each other by (#725): known, with their capital
 * and in every case form. tools/make_proper_nouns.py takes them from Wikidata's given names, its hand
 * list of short forms and OpenCorpora's forms; [`common first names are known, listed and declined`]
 * keeps the share of the common ones it covers from falling.
 */
class FirstNamesTest {

    private val ru = TestData.corrector("ru", withNames = true)
    private val lexicon = TestData.lexicon("ru")
    private val names = TestData.properNouns("ru")

    /**
     * Lower case after a word. Not "юля": one key from "для", the 38th word, it still becomes "для" there
     * and at a sentence start, as "зоя" becomes "зря" (#464); #743 weighs the touch.
     */
    @Test
    fun `first names typed in lower case stay and get their capital (the issue)`() {
        for ((typed, name) in listOf("юле" to "Юле", "диме" to "Диме", "насте" to "Насте", "аркаша" to "Аркаша",
                                     "рустам" to "Рустам", "серёже" to "Серёже", "лёшу" to "Лёшу", "вася" to "Вася",
                                     "уля" to "Уля", "аля" to "Аля", "ляля" to "Ляля")) {
            assertTrue(typed, lexicon.contains(typed))
            assertEquals(typed, name, ru.correct(typed, "позвони").autoCorrection)
        }
    }

    @Test
    fun `Юля written with its capital inside a sentence stays`() {
        assertTrue(lexicon.contains("юля"))
        assertNull(ru.correct("Юля", "это").autoCorrection)
    }

    @Test
    fun `the change note's steps`() {
        for ((before, typed, want) in listOf(Triple("позвони", "юле", "Юле"), Triple("скажи", "диме", "Диме"),
                                             Triple("напиши", "серёже", "Серёже"), Triple("на", "урале", "Урале"))) {
            assertEquals("$before $typed", want, ru.correct(typed, before).autoCorrection)
        }
        assertEquals("для", ru.correct("длч", "это").autoCorrection)
        assertNull(ru.correct("поля", "на").autoCorrection)
    }

    @Test
    fun `a first name that is an ordinary word too is only offered`() {
        for (word in listOf("поля", "соня", "рая", "тема")) {
            assertTrue(word, names.lookup(word)?.ambiguous == true)
            assertNull(word, ru.correct(word, "и").autoCorrection)
        }
    }

    @Test
    fun `a slip of a common word is still put right`() {
        for (before in listOf("это", "и", "ну")) for (slip in listOf("длч", "дшя", "ддя")) {
            assertEquals("$before $slip", "для", ru.correct(slip, before).autoCorrection)
        }
    }

    @Test
    fun `sure names of the hand list are known with their capital`() {
        for ((typed, name) in listOf("урал" to "Урал", "урале" to "Урале", "лукашенко" to "Лукашенко")) {
            assertTrue(typed, names.isName(typed))
            assertEquals(typed, name, ru.correct(typed, "на").autoCorrection)
        }
    }

    @Test
    fun `common first names are known, listed and declined`() {
        val covered = COMMON.filter { n ->
            val lower = n.lowercase()
            lexicon.contains(lower) && names.lookup(lower) != null && caseForms(lower).all(lexicon::contains)
        }
        val share = covered.size.toDouble() / COMMON.size
        println("FIRST NAMES ru: %d of %d covered (%.1f%%); not: %s".format(
            covered.size, COMMON.size, 100 * share, (COMMON - covered.toSet()).joinToString(" ")))
        assertTrue("covered %.3f".format(share), share >= MIN_COVERED)
    }

    /** The singular case forms of a name in -а or -я other than the nominative, by the usual endings. */
    private fun caseForms(name: String): List<String> {
        if (name.last() !in "ая") return emptyList()
        val stem = name.dropLast(1)
        val hush = stem.last() in "жшчщ"
        val velar = stem.last() in "гкх"
        return if (name.last() == 'я') listOf(stem + "и", stem + "е", stem + "ю", stem + "ей")
        else listOf(stem + if (hush || velar) "и" else "ы", stem + "е", stem + "у", stem + if (hush) "ей" else "ой")
    }

    private companion object {
        /**
         * The share of [COMMON] covered on #725's branch: 0.958 (91 of 95; master 0.284), a little below it.
         * Сеня, Люда, Сима and Аля lack one form each that is an ordinary word too ("сеней", "люду", "симу", "алей").
         */
        const val MIN_COVERED = 0.95

        /** Common first names and short forms (#725): the issue's check. */
        val COMMON = ("Юля Лена Дима Вова Коля Юра Миша Паша Гриша Лёша Настя Даша Ира Наташа Женя Ксюша Вика " +
            "Рита Галя Валя Надя Лиза Толя Витя Серёжа Андрюша Костя Гена Лёня Рома Стас Тёма Макс Саня Ваня " +
            "Петя Вася Федя Боря Гоша Жора Лёва Сеня Яша Аркаша Илюша Никита Кирилл Денис Артём Егор Глеб " +
            "Тимур Руслан Рустам Алина Арина Карина Кристина Диана Милана Ульяна Алиса Ева Варя Варвара Василиса " +
            "Зоя Инна Нина Лариса Лида Люда Лёля Нюра Оксана Олеся Раиса Римма Сима Тамара Эмма Яна Яся Стёпа " +
            "Мотя Тося Дуся Ася Уля Аля Лиля Нелли Элла Белла").split(" ")
    }
}
