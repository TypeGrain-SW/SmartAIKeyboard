package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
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

    @Test
    fun `a missed space or a misspelling near an added word is put right`() {
        // "мы" must not count as a prefix for the forms of "мыслиться" (Corrector.prefixWords).
        for ((typed, meant) in listOf("мызащищали" to "мы защищали", "мыизбавимся" to "мы избавимся")) {
            assertEquals(typed, meant, ru.correct(typed, BigramModel.START).autoCorrection)
        }
        assertEquals("ты на", ru.correct("тына", "думал").autoCorrection)
        for ((typed, meant) in listOf("экстроверт" to "экстраверт", "экстроверты" to "экстраверты")) {
            assertEquals(typed, meant, ru.correct(typed).autoCorrection)
        }
    }

    // The lists the generator reads and writes. A change of one without a new run of it fails here.
    private val tools = File(TestData.moduleDir, "../tools/dict_paradigms")
    private fun words(lines: List<String>) = lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringBefore('\t').trim() }
    private fun String.fold() = replace('ё', 'е')
    private val seeds = File(tools, "seeds/ru.txt").readLines(Charsets.UTF_8)
    private val ruleSeeds = words(seeds.dropWhile { "chosen by a rule (#788)" !in it })
    private val excluded = words(File(tools, "exclude/ru.txt").readLines(Charsets.UTF_8)).map { it.fold() }.toSet()
    private val dictionary = File(TestData.assetsDir, "dict/ru.txt").readLines(Charsets.UTF_8)
    private val generated = words(dictionary.dropWhile { !it.startsWith("#generated") }.drop(1).takeWhile { !it.startsWith("#generated") })

    @Test
    fun `every seed of the rule gives its forms`() {
        assertTrue("${ruleSeeds.size}", ruleSeeds.size > 2800)
        val all = words(seeds)
        assertEquals("seeds named twice", emptyList<String>(), all.groupBy { it }.filterValues { it.size > 1 }.keys.toList())
        val listed = generated.toHashSet()
        assertEquals("the seed's own form is missing", emptyList<String>(), ruleSeeds.filter { it !in listed && it.fold() !in excluded })
        // Another form of the same stem; only a few words have none ("контральто") or change their stem ("клубень", "клубня").
        val sorted = generated.map { it.fold() }.distinct().sorted()
        val alone = ruleSeeds.map { it.fold() }.filter { seed ->
            val stem = seed.dropLast(if (seed.endsWith("ся") || seed.endsWith("сь")) 5 else 2).ifEmpty { seed }.let { if (it.length < 3) seed.take(3) else it }
            val from = sorted.binarySearch(stem).let { if (it < 0) -it - 1 else it }
            sorted.subList(from, sorted.size).asSequence().takeWhile { it.startsWith(stem) }.none { it != seed }
        }
        assertTrue("seeds with no other form: $alone", alone.size <= 10)
    }

    @Test
    fun `no excluded form is in the generated words or kept as typed`() {
        assertTrue("${excluded.size}", excluded.size > 700)
        assertEquals("excluded, but generated", emptyList<String>(), generated.filter { it.fold() in excluded })
        val spelling = File(TestData.assetsDir, "spelling/ru.txt").readLines(Charsets.UTF_8)
        val kept = words(spelling.dropWhile { !it.startsWith("# Real words the slip rule leaves as typed") })
        assertTrue("${kept.size}", kept.size > 5000)
        assertEquals("excluded, but kept as typed", emptyList<String>(), kept.filter { it.fold() in excluded })
        // Not the brand names after them, which another tool adds.
        val listed = (words(dictionary.takeWhile { !it.startsWith("#generated") }) + generated).toHashSet()
        assertEquals("kept as typed, but a word of the list: run the generator", emptyList<String>(), kept.filter { it in listed })
    }

    /** One slip of the fingers in each of the 2,000 most frequent words, the same on each run: none may become a word of the rule. */
    @Test
    fun `no everyday word loses to a word of the rule`() {
        val stems = ruleSeeds.map { it.fold() }.map { it.dropLast(if (it.endsWith("ся") || it.endsWith("сь")) 4 else 1) }.filter { it.length >= 4 }.toSet()
        val listed = generated.toHashSet()
        fun added(word: String) = word in listed && word.fold().let { w -> (4..w.length).any { w.take(it) in stems } }
        val top = words(dictionary.takeWhile { !it.startsWith("#generated") }.take(20000)).filter { w -> w.length >= 4 && w.all { it in 'а'..'я' } }.take(2000)
        assertEquals(2000, top.size)
        val geometry = TestData.geometry("ru")
        val letters = TestData.letterRows("ru").flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val random = Random(788)
        val lost = top.mapNotNull { word ->
            val typed = Typos.typo(word, Typos.pickOp(random, Typos.IN_WORD_WEIGHTS), geometry, letters, random) ?: word
            val now = if (typed == word) null else ru.correct(typed).autoCorrection
            "$typed ($word) -> $now".takeIf { typed != word && (added(typed) || (now != null && added(now))) }
        }
        assertEquals(emptyList<String>(), lost)
    }
}
