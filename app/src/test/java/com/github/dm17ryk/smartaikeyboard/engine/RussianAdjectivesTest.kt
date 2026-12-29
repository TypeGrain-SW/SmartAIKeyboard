package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The families of common Russian adjectives the subtitle list lacked (#1044), from
 * tools/dict_paradigms/adjectives/ru.txt: known in their usual forms, and no everyday word loses to them.
 */
class RussianAdjectivesTest {
    private val ru = TestData.corrector("ru")
    private val lexicon = TestData.lexicon("ru")

    private val lemmas = File(TestData.moduleDir, "../tools/dict_paradigms/adjectives/ru.txt").readLines(Charsets.UTF_8)
        .map { it.substringBefore('#').substringBefore('\t').trim() }.filter { it.isNotEmpty() }

    @Test
    fun `the words of the issue are known in their usual forms and stay as typed`() {
        val endings = listOf("ий", "ая", "ое", "ие", "ого", "ому", "ой", "ую", "им", "ом", "их", "ими")
        val forms = listOf("заморск", "дубайск").flatMap { stem -> endings.map { stem + it } } +
            listOf("ый", "ая", "ое", "ые", "ого", "ому", "ой", "ую", "ым", "ом", "ых", "ыми").map { "кабачков$it" }
        assertEquals(emptyList<String>(), forms.filterNot(ru::isKnown))
        assertEquals(emptyList<String>(), forms.filter { ru.correct(it).autoCorrection != null })
    }

    @Test
    fun `a slip in a word of the issue is put right`() {
        for ((typed, meant) in listOf("кобачковая" to "кабачковая", "кобачковую" to "кабачковую")) {
            for (previous in listOf(null, BigramModel.START, "эта")) assertEquals("$typed $previous", meant, ru.correct(typed, previous).autoCorrection)
        }
        assertEquals("заморский", ru.correct("зоморский").suggestions.first().text)
        // One slip of spelling in the other long words, by the rule for the rarer words (#803).
        for ((typed, meant) in listOf("гвордейский" to "гвардейский", "нидерлондский" to "нидерландский")) {
            assertEquals(typed, meant, ru.correct(typed).autoCorrection)
        }
    }

    @Test
    fun `every family of the list is known`() {
        assertEquals(lemmas.size, lemmas.toSet().size)
        assertTrue("${lemmas.size}", lemmas.size > 1000)
        assertEquals(emptyList<String>(), lemmas.filterNot { lexicon.contains(it) && lexicon.contains(it.replace('ё', 'е')) })
    }

    @Test
    fun `a real word near an added adjective stays as typed`() {
        // Unknown, each became the adjective: "падежном", "пятидесятилетние", "зооморфный", "даосский", "топографический".
        val near = listOf("падежом", "пятидесятилетие", "оркестровка", "изоморфный", "лаосский", "типографический", "тонизирующий")
        assertEquals(emptyList<String>(), near.filterNot(ru::isKnown))
        assertEquals(emptyList<String>(), near.filter { ru.correct(it).autoCorrection != null })
    }

    @Test
    fun `an everyday word one slip from an adjective left out is still put right`() {
        val left = listOf("шаманское" to "шампанское", "утлом" to "утром", "еловой" to "деловой", "сучная" to "скучная", "рослом" to "послом", "кмкими" to "какими")
        for ((typed, meant) in left) {
            assertEquals(typed, meant, ru.correct(typed).autoCorrection)
        }
    }

    /** One slip in each of the 5,000 most frequent words, the same on each run: none may become an adjective of the list. */
    @Test
    fun `no everyday word loses to an added adjective`() {
        val stems = lemmas.map { it.replace('ё', 'е').dropLast(2) }.toSet()
        fun added(word: String): Boolean = word.replace('ё', 'е').let { w -> (1..3).any { w.length > it + 2 && w.dropLast(it) in stems } }
        val top = TestData.source("ru").open(LanguageEntry.WORDS)!!.useLines { lines ->
            lines.takeWhile { !it.startsWith("#generated") }.map { it.substringBefore('\t') }
                .filter { word -> word.length >= 4 && word.all { it in 'а'..'я' } && !added(word) }.take(5000).toList()
        }
        assertEquals(5000, top.size)
        val random = Random(1044)
        val lost = top.mapNotNull { word ->
            val at = random.nextInt(word.length - 1)
            val typed = when (random.nextInt(4)) {
                0 -> word.removeRange(at, at + 1)
                1 -> word.substring(0, at + 1) + word.substring(at)
                2 -> word.substring(0, at) + word[at + 1] + word[at] + word.substring(at + 2)
                else -> word.replaceRange(at, at + 1, ('а' + random.nextInt(32)).toString())
            }
            val now = if (typed == word) null else ru.correct(typed).autoCorrection
            // Lost: put right to an added word, or itself an added word, which stays as typed.
            "$typed ($word) -> $now".takeIf { (now != null && added(now)) || (typed != word && added(typed) && lexicon.contains(typed)) }
        }
        assertEquals(emptyList<String>(), lost)
    }
}