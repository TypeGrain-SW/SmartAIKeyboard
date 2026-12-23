package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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
     * Lower case after a word. Not "юля": a slip of "для", the 38th word, types it more often than people
     * mean it, so it is not added (see below); #743 weighs the touch.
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

    /**
     * A form a slip of a frequent word types more often than people mean it is not added (#725 review):
     * "юля" of "для", "сеня" of "меня", "васе" of "все". The keyboard treats it as master does; #743
     * weighs the touch.
     */
    @Test
    fun `a name a slip of a frequent word types more often is not added`() {
        for (word in listOf("юля", "сеня", "васе", "асю")) {
            assertFalse(word, lexicon.contains(word))
            assertNull(word, names.lookup(word))
        }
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

    /** The Wikidata names and the list hold Russian letters only (#725 review): not "Јелена", with the Serbian "ј". */
    @Test
    fun `first names are in Russian letters only`() {
        val russian = Regex("^[А-ЯЁ][а-яё]+$")
        val labels = File(root, "tools/wikidata_names/given_names_ru.tsv").readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringBefore('\t') }
        assertTrue(labels.isNotEmpty())
        assertEquals(emptyList<String>(), labels.filterNot(russian::matches))
        val cyrillic = Regex("\\p{IsCyrillic}")
        val others = listEntries().keys.filter { cyrillic.containsMatchIn(it) && !it.all { c -> c in RUSSIAN_LETTERS || c == '-' } }
        assertEquals(emptyList<String>(), others)
        assertFalse(lexicon.contains("јелена"))
    }

    /** Another language's spelling of a Russian name is no name (#725 review); "Олена" and "Дмитро" decline as Russian. */
    @Test
    fun `foreign spellings of Russian names are left out`() {
        // Not "георге" itself: the prepositional of "Георг".
        for (word in listOf("вольга", "вольгя", "ольгя", "алег", "алега", "микола", "ирына")) {
            assertNull(word, names.lookup(word))
            assertFalse(word, lexicon.contains(word))
        }
        for (word in listOf("олена", "олену", "оленой", "дмитро", "дмитра", "дмитру", "дмитром", "дмитре")) {
            assertTrue(word, lexicon.contains(word))
            assertTrue(word, names.lookup(word) != null)
        }
    }

    /**
     * A form of a first name that is an ordinary word too is a name only by its use (#725 review): the
     * tool's table (tools/make_proper_nouns_out/first_names_ru.txt) gives each its Tatoeba counts; a sure
     * one needs a proof with the counts of [NAME_MIN_USE] and [NAME_SHARE] or a hand list, the others are
     * only offered, and a form left out as a slip of a frequent word is unknown.
     */
    @Test
    fun `a first name that is an ordinary word too is a name only by its use`() {
        val rows = File(root, "tools/make_proper_nouns_out/first_names_ru.txt").readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        val proofs = File(root, "tools/make_proper_nouns_out/proofs_ru.txt").readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { it.substringBefore('\t') to it.substringAfter('\t', "") }
        val counts = Regex("^counts: (\\d+) with a capital, (\\d+) in lower case")
        val entries = listEntries()
        assertTrue(rows.size > 100)
        for (row in rows) {
            val (form, mark, outcome) = Triple(row[0], row[5], row[6])
            val word = form.lowercase()
            when {
                outcome.startsWith("left out") -> {
                    assertNull(form, names.lookup(word))
                    assertFalse(form, lexicon.contains(word))
                }
                mark == "sure" && row[3] == "-" -> assertEquals(form, "", entries[word])  // no ordinary word: a slip close
                mark == "sure" -> {
                    assertEquals(form, "", entries[word])
                    val why = proofs[form] ?: error("$form: no proof")
                    val m = counts.find(why)
                    if (m != null) {
                        val (caps, low) = m.destructured.toList().map(String::toInt)
                        assertTrue("$form: $why", caps >= NAME_MIN_USE && caps >= NAME_SHARE * (caps + low))
                    } else {
                        // No ordinary word in use: OpenCorpora's other reading has no other form counted.
                        assertTrue("$form: $why", why.startsWith("hand list ") || why.startsWith("OpenCorpora: its other reading "))
                    }
                }
                mark.startsWith("?") -> assertEquals(form, true, names.lookup(word)?.ambiguous)
                else -> assertNull(form, entries[word])
            }
        }
        val offered = rows.filter { it[5].startsWith("?") }.map { it[0].lowercase() }.toSet()
        for (word in listOf("марту", "ады", "шоте", "шоту", "паши", "жени", "женю", "макс")) {
            assertTrue(word, word in offered)
        }
        // Ordinary words too that a slip of a frequent word types more often: left out ("любые", "мое", "столе").
        val leftOut = rows.filter { it[6].startsWith("left out") }.map { it[0].lowercase() }.toSet()
        for (word in listOf("любы", "моте", "толе")) {
            assertTrue(word, word in leftOut)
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

    private val root = TestData.moduleDir.canonicalFile.parentFile

    /** {form in lower case: its mark} of names/ru.txt ("" for a sure name). */
    private fun listEntries(): Map<String, String> =
        File(TestData.moduleDir, "src/main/assets/names/ru.txt").readLines(Charsets.UTF_8)
            .map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() && !it.startsWith("@") }
            .map { it.split(Regex("\\s+")) }
            .associate { it[0].lowercase() to it.getOrElse(1) { "" } }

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
         * The share of [COMMON] covered on #725's branch: 0.884 (84 of 95; master 0.284), a little below it.
         * The review's slip measure (tools/make_proper_nouns.py) leaves out a form a slip of a frequent word
         * types more often than people mean it, so these lack one form or more: Юля ("юля" of "для"), Вова
         * ("вове" of "вовсе"), Валя ("валей" of "вашей"), Толя ("толе" of "столе"), Вася ("васе" of "все",
         * "васи" of "вами"), Сеня ("сеня" of "меня"), Люда ("людой" of "любой"), Яся ("ясе" of "все"), Мотя
         * ("мотя" of "моя"), Ася ("асю" of "всю") and Уля ("ули" of "ушли", "улю" of "пулю"). It was 0.958
         * before it.
         */
        const val MIN_COVERED = 0.88

        /** tools/make_proper_nouns.py's NAME_MIN_USE and NAME_SHARE: when the use makes a form that is a word too a name. */
        const val NAME_MIN_USE = 3
        const val NAME_SHARE = 0.9

        const val RUSSIAN_LETTERS = "абвгдеёжзийклмнопрстуфхцчшщъыьэюяАБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ"

        /** Common first names and short forms (#725): the issue's check. */
        val COMMON = ("Юля Лена Дима Вова Коля Юра Миша Паша Гриша Лёша Настя Даша Ира Наташа Женя Ксюша Вика " +
            "Рита Галя Валя Надя Лиза Толя Витя Серёжа Андрюша Костя Гена Лёня Рома Стас Тёма Макс Саня Ваня " +
            "Петя Вася Федя Боря Гоша Жора Лёва Сеня Яша Аркаша Илюша Никита Кирилл Денис Артём Егор Глеб " +
            "Тимур Руслан Рустам Алина Арина Карина Кристина Диана Милана Ульяна Алиса Ева Варя Варвара Василиса " +
            "Зоя Инна Нина Лариса Лида Люда Лёля Нюра Оксана Олеся Раиса Римма Сима Тамара Эмма Яна Яся Стёпа " +
            "Мотя Тося Дуся Ася Уля Аля Лиля Нелли Элла Белла").split(" ")
    }
}
