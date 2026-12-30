package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.math.ln
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The forms tools/dict_paradigms adds to the Russian dictionary (#246): the words the comments of
 * #246 found missing are known, the added lines come after the corpus lines and below the corpus
 * cut, the letter model learns from the corpus words only, and typos of those words are put right.
 */
class MissingFormsTest {

    /**
     * The lines of ru.txt before the [Lexicon.GENERATED_MARKER] line and after it, up to the brand
     * names tools/make_proper_nouns.py adds at the end after its own "#generated" line (#678): the
     * forms of tools/dict_paradigms. The brand names are [brands].
     */
    private val parts: Pair<List<Pair<String, Long>>, List<Pair<String, Long>>> by lazy { sections.first to sections.second }

    /** The brand names after the [BRAND_MARKER] line (#678): generated words too, each counted once. */
    private val brands: List<Pair<String, Long>> by lazy { sections.third }

    private val sections: Triple<List<Pair<String, Long>>, List<Pair<String, Long>>, List<Pair<String, Long>>> by lazy {
        val lines = TestData.source("ru").open(LanguageEntry.WORDS)!!.useLines { it.toList() }
        val marker = lines.indexOfFirst { it.startsWith(Lexicon.GENERATED_MARKER) }
        assertTrue("ru.txt has no ${Lexicon.GENERATED_MARKER} line", marker > 0)
        val brandMarker = lines.indexOfFirst { it.startsWith(BRAND_MARKER) }.takeIf { it > marker } ?: lines.size
        fun parse(part: List<String>) = part.map { line ->
            val fields = line.split('\t')
            assertEquals("not word<TAB>count: $line", 2, fields.size)
            fields[0] to fields[1].trim().toLong()
        }
        Triple(
            parse(lines.subList(0, marker)),
            parse(lines.subList(marker + 1, brandMarker)),
            // The words of places (#731) follow the brand names after their own marker: generated, counted once too.
            parse(lines.subList(minOf(brandMarker + 1, lines.size), lines.size).filterNot { it.startsWith(PLACE_WORDS_MARKER) }),
        )
    }

    @Test
    fun `the words found missing in 246 are known`() {
        val lexicon = TestData.lexicon("ru")
        val missing = ISSUE_WORDS.filterNot(lexicon::contains)
        assertTrue("not in ru.txt: $missing", missing.isEmpty())
    }

    @Test
    fun `a form is known in both its spellings of yo`() {
        // The corpus writes most words with "е"; the generator adds the "ё" spelling of a form it has
        // only with "е" (#614), so a word typed either way is known.
        val lexicon = TestData.lexicon("ru")
        val missing = listOf(
            "гололёд", "гололед", "гололёда", "съёмщик", "съемщик", "съёмщика", "обновлённый", "обновленный", "обновлённую", "обновленную",
        ).filterNot(lexicon::contains)
        assertTrue("not in ru.txt: $missing", missing.isEmpty())
    }

    @Test
    fun `every form of the words found missing in 595 is known`() {
        val lexicon = TestData.lexicon("ru")
        val missing = ISSUE_595_FORMS.filterNot(lexicon::contains)
        assertTrue("not in ru.txt: $missing", missing.isEmpty())
    }

    @Test
    fun `typos of the forms found missing in 595 are put right`() {
        val ru = TestData.corrector("ru")
        val wrong = TYPOS_595.map { (previous, typed, meant) -> Triple(typed, meant, ru.correct(typed, previous).autoCorrection) }
            .filter { (_, meant, got) -> got != meant }
        assertTrue("not put right: $wrong", wrong.isEmpty())
    }

    @Test
    fun `a typo of вольются is no longer turned into сольются and offers the missing form`() {
        // "польются" (a corpus word, also one slip away) and "вольются" (a rare added form) nearly tie,
        // so the word is kept and both are on the strip; before, "вольются" was no candidate at all.
        val result = TestData.corrector("ru").correct("аольются", null)
        assertTrue("turned into ${result.autoCorrection}", result.autoCorrection != "сольются")
        assertTrue("no вольются among ${result.suggestions}", result.suggestions.take(2).any { it.text == "вольются" })
    }

    @Test
    fun `the prefixed verbs found missing in 654 are known and their typos put right`() {
        // "впаяли" was missing (the list had "паяли"), so its one-slip typo became a word three edits away.
        val lexicon = TestData.lexicon("ru")
        val missing = listOf(
            "впаять", "впаяли", "впаял", "впаивать", "скручивать", "закусывать",
            "тестить", "тестил", "тестили", "протестить", "протестил", "затестить", "потестить",
        ).filterNot(lexicon::contains)
        assertTrue("not in ru.txt: $missing", missing.isEmpty())
        val ru = TestData.corrector("ru")
        assertEquals("впаяли", ru.correct("враяли", null).autoCorrection)
        // "тестить" was missing too (2026-12-22 log), so "тесьить" stayed as typed.
        assertEquals("тестить", ru.correct("тесьить", null).autoCorrection)
        // A form that would take a fix to a far more common word is left out (exclude/ru.txt).
        assertTrue(!lexicon.contains("охранить"))
        assertEquals("сохранить", ru.correct("охранить", null).autoCorrection)
    }

    @Test
    fun `the words found missing in 703 are known and their typos put right`() {
        // The lexemes the list shows have their paradigms filled; words no dictionary of the tool has are seeded by hand.
        val lexicon = TestData.lexicon("ru")
        val missing = listOf(
            "докачиваться", "техпаспортом", "порубленные", "заговорщица", "рябой", "знахари", "отмазывался", "ямках",
            "иммигрировало", "задолбаюсь", "пупырышках", "платно", "багажники", "материй", "печеньке", "бизнесам",
        ).filterNot(lexicon::contains)
        assertTrue("not in ru.txt: $missing", missing.isEmpty())
        val ru = TestData.corrector("ru")
        // typed, the word meant: the table of #703
        val wrong = listOf(
            "докачивпться" to "докачиваться", "техрампортом" to "техпаспортом", "порубленые" to "порубленные",
            "щаговорщица" to "заговорщица", "рябрй" to "рябой", "зназари" to "знахари", "отмащывался" to "отмазывался",
            "ямказ" to "ямках", "имигрировало" to "иммигрировало",
        ).map { (typed, meant) -> Triple(typed, meant, ru.correct(typed, null).autoCorrection) }.filter { it.second != it.third }
        assertTrue("not put right: $wrong", wrong.isEmpty())
        // Two slips: too costly to go in, but the only reading, so it is offered.
        val far = ru.correct("санкционерованые", null)
        assertEquals(null, far.autoCorrection)
        assertEquals("санкционированные", far.suggestions.first().text)
    }

    @Test
    fun `the words the 595 forms were mistaken for stay as typed`() {
        val ru = TestData.corrector("ru")
        val changed = KEPT_595.mapNotNull { word -> ru.correct(word, null).autoCorrection?.let { "$word -> $it" } }
        assertTrue("changed: $changed", changed.isEmpty())
    }

    @Test
    fun `forms the generator is told to leave out are not in the dictionary`() {
        val excluded = File(TestData.moduleDir.canonicalFile.parentFile,"tools/dict_paradigms/exclude/ru.txt").readLines(Charsets.UTF_8)
            .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        assertTrue("an empty exclude list", excluded.isNotEmpty())
        // Both spellings of "е" and "ё": the twin of an excluded form would block the same fix.
        // Only the generated words: a corpus word stays whatever the list says (an excluded "мёр" has the
        // corpus word "мер" for a twin).
        val folded = excluded.map { it.replace('ё', 'е') }.toSet()
        val present = parts.second.map { it.first }.filter { it.replace('ё', 'е') in folded }
        assertTrue("excluded forms in ru.txt: ${present.take(10)}", present.isEmpty())
    }

    @Test
    fun `a rare generated form takes neither a common fix nor a valid word`() {
        val ru = TestData.corrector("ru")
        // "файлы" is typed "фалы" far more often than the nautical "фалы" is meant (#614).
        assertEquals("файлы", ru.correct("фалы", "скачать").autoCorrection)
        assertEquals("файлы", ru.correct("фалы", "прикрепить").autoCorrection)
        // A valid word two edits from a generated form of "плагиатор" stays as typed.
        assertEquals(null, ru.correct("плантаторов", null).autoCorrection)
    }

    @Test
    fun `added forms follow the corpus lines and rank below every one of them`() {
        val (corpus, added) = parts
        assertTrue("no added forms", added.isNotEmpty())
        val belowCut = corpus.filter { it.second < CORPUS_MIN_COUNT }
        assertTrue("corpus lines below the cut: ${belowCut.take(10)}", belowCut.isEmpty())
        val outOfRange = added.filter { it.second !in GENERATED_COUNTS }
        assertTrue("added forms with a count out of range: ${outOfRange.take(10)}", outOfRange.isEmpty())
        // The brand names come last, each counted once, so each ranks as the rarest word (#678).
        assertTrue("no brand names", brands.isNotEmpty())
        assertTrue("brand names counted more than once: ${brands.filter { it.second != 1L }.take(10)}", brands.all { it.second == 1L })
        val words = (corpus + added + brands).map { it.first }
        assertEquals("a word is listed twice", words.size, words.toSet().size)
    }

    @Test
    fun `no added form is a known misspelling`() {
        val table = TestData.misspellings("ru").leftOut
        val misspelt = (parts.second + brands).map { it.first }.filter { it in table }
        assertTrue("added misspellings: $misspelt", misspelt.isEmpty())
    }

    @Test
    fun `the letter model learns from the corpus words only`() {
        val (corpus, added) = parts
        val lexicon = TestData.lexicon("ru")
        val counted = lexicon.countedWords().toSet()
        val table = TestData.misspellings("ru").leftOut
        // Neither the added forms nor the brand names (#678): every word after the first marker is generated.
        assertEquals(corpus.map { it.first }.filter { it !in table }.toSet(), counted)
        assertEquals(corpus.size + added.size + brands.size - lexicon.leftOut.size, lexicon.size)
        assertTrue(brands.all { (word, _) -> lexicon.rank(word)?.let(lexicon::isGenerated) ?: (word in lexicon.leftOut) })
    }

    @Test
    fun `words after the marker are generated in any list`() {
        val text = "мама\t50\nпапа\t30\n${Lexicon.GENERATED_MARKER} forms\nмамы\t19\nпапа\t5\n"
        val lexicon = Lexicon.load(text.reader().buffered())
        // A word the corpus part has stays counted, whatever the generated part adds to it.
        assertEquals(listOf("мама", "папа"), lexicon.countedWords())
        assertEquals(3, lexicon.size)
        // Shares of the counted words only; a generated form scores as the rarest counted word.
        assertEquals(ln(50.0 / 85), lexicon.logProb("мама")!!, 1e-12)
        assertEquals(lexicon.logProb("папа")!!, lexicon.logProb("мамы")!!, 1e-12)
        assertEquals("мамы", lexicon.word(lexicon.size - 1))
        assertEquals(listOf("мама", "папа", "мамы"), Lexicon.load("мама\t50\nпапа\t30\nмамы\t19\n".reader().buffered()).countedWords())
    }

    @Test
    fun `typos of the forms found missing in 246 are put right`() {
        val ru = TestData.corrector("ru")
        val results = TYPOS.map { (previous, typed, meant) -> Triple(typed, meant, ru.correct(typed, previous).autoCorrection) }
        println("246 typos (typed, meant, put in): $results")
        val wrong = results.filter { (_, meant, got) -> got != meant }
        assertTrue("not put right: $wrong", wrong.isEmpty())
    }

    @Test
    fun `the forms found missing in 246 stay as typed`() {
        val ru = TestData.corrector("ru")
        val changed = KEPT.mapNotNull { (previous, word) -> ru.correct(word, previous).autoCorrection?.let { "$word -> $it" } }
        assertTrue("changed: $changed", changed.isEmpty())
    }

    private companion object {
        /** The corpus lines of ru.txt have this count or more (assets/dict/NOTICE.txt). */
        const val CORPUS_MIN_COUNT = 20L
        val GENERATED_COUNTS = 15L..19L

        /** tools/make_proper_nouns.py WIKIDATA_MARKER: the brand names after it (#678). */
        const val BRAND_MARKER = "#generated brand names"

        /** tools/make_proper_nouns.py PLACE_WORDS_START: the words of places after it (#731). */
        const val PLACE_WORDS_MARKER = "#generated words of places"

        /** The words of #246's comments that the dictionary lacked. */
        val ISSUE_WORDS = listOf(
            "потестим", "потестить", "замерзни", "замёрзни", "отлаживать", "андроиде", "линукса", "клавиатур",
            "ровненько", "моторики", "зеленеет", "зеленеют", "стилизация", "хищнике", "обучалось", "монохромные",
            "раскладки", "кусачками", "пилкой", "скины", "печатание", "вырезание", "хрустеть",
        )

        /** #595: "скин" in every case and number, the verb "влиться" in the forms of "вольются", and the earlier words. */
        val ISSUE_595_FORMS = listOf(
            "скин", "скина", "скину", "скином", "скине", "скины", "скинов", "скинам", "скины", "скинами", "скинах",
            "вольюсь", "вольёшься", "вольешься", "вольётся", "вольется", "вольёмся", "вольемся", "вольётесь", "вольетесь",
            "вольются", "влейся", "влейтесь", "влившийся", "влившаяся", "влившееся", "влившиеся", "влившимся", "влившихся",
            "стык", "стыка", "стыку", "стыком", "стыке", "стыки", "стыков", "стыкам", "стыками", "стыках",
            "гифка", "гифки", "гифке", "гифку", "гифкой", "гифок", "гифкам", "гифками", "гифках",
            "футуристичный", "футуристичная", "футуристичное", "футуристичные", "футуристично",
            "обновлённый", "обновлённую", "обновленную", "обновлённая", "обновлённого", "обновлённых",
        )

        /** Typos of those forms, as the 2026-12-20 logs and their siblings show them (word before, typed, meant). */
        val TYPOS_595 = listOf(
            Triple(null, "мкинах", "скинах"),
            Triple(null, "мкинам", "скинам"),
            Triple(null, "мкинами", "скинами"),
            Triple(null, "сьыка", "стыка"),
            Triple(null, "гиыку", "гифку"),
            Triple(null, "ыутуристично", "футуристично"),
        )

        /** Real words a new form is one slip from; they must not turn into it. */
        val KEPT_595 = listOf("сольются","стычка", "штыку", "скинах", "скинам", "скинами", "вольются", "влившийся")

        /** Typos of those words, as #246's comments show them (word before, typed, meant). */
        val TYPOS = listOf(
            Triple(null, "моторикт", "моторики"),
            Triple(null, "зеденеет", "зеленеет"),
            Triple(null, "стилизауия", "стилизация"),
            Triple(null, "обучаломь", "обучалось"),
            Triple(null, "монохромнве", "монохромные"),
            Triple(null, "раскладкт", "раскладки"),
            Triple(null, "кусачкамт", "кусачками"),
            Triple(null, "отлаживпть", "отлаживать"),
        )

        /** Forms from #246 typed right, with the word before them, which must stay. */
        val KEPT = listOf<Pair<String?, String>>(
            null to "линукса", "не" to "замерзни", null to "андроиде", null to "хрустеть", null to "потестить",
        )
    }
}
