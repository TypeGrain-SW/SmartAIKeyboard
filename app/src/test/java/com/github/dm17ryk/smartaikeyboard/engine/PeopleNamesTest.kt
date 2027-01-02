package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The names the first rules missed (#725, #661): the well-known Russian family names, characters of books and
 * films, short words of Israel ("ЦАХАЛ"), more brands, and first names of English and Hebrew.
 * tools/make_proper_nouns.py takes them from the Wikidata snapshot by how well known they are, and writes
 * what became of each form to tools/make_proper_nouns_out/people_<lang>.txt.
 */
class PeopleNamesTest {

    private val ru = TestData.corrector("ru", withNames = true)
    private val en = TestData.corrector("en", withNames = true)
    private val root = TestData.moduleDir.canonicalFile.parentFile

    private fun assertCapitals(c: Corrector, before: String, vararg names: String) {
        for (name in names) assertEquals(name, name, c.correct(name.lowercase(), before).autoCorrection)
    }

    @Test
    fun `the names of the logs are known in every case form`() {
        assertCapitals(ru, "о", "Гермиона", "Гермионы", "Гермионе", "Гермиону", "Гермионой", "Хагрид", "Хагриду", "Уизли", "Визли")
        assertCapitals(ru, "в", "ЦАХАЛ", "ЦАХАЛа", "ЦАХАЛу", "ЦАХАЛом", "ЦАХАЛе")
        assertCapitals(ru, "эффект", "Мандела", "Манделы", "Манделе", "Манделу", "Манделой")
        assertEquals("Манделы", ru.correct("мандкллы", "эффект").autoCorrection)
        // Typed right, with a capital: nothing changes them.
        for (name in listOf("Гермионе", "Хагрид", "Визли", "ЦАХАЛе", "Лукашенко")) {
            assertNull(name, ru.correct(name, BigramModel.START).autoCorrection)
        }
    }

    @Test
    fun `well-known family names are known for a man and a woman`() {
        assertCapitals(ru, "о", "Медведев", "Новикову", "Новиковой", "Андреевым", "Захарову", "Руденко", "Оганесяна")
        // "новиков" is also a form of the word новик, so the name is only offered.
        assertNull(ru.correct("новиков", "о").autoCorrection)
        assertEquals(true, TestData.properNouns("ru").lookup("новиков")?.ambiguous)
        val lexicon = TestData.lexicon("ru")
        for (word in listOf("новикова", "соловьёв", "соловьев", "медведевым", "савченко")) assertTrue(word, lexicon.contains(word))
    }

    /** A family name OpenCorpora lacks declines as a family name, not as a noun (#962 review). */
    @Test
    fun `family names decline as family names`() {
        assertCapitals(ru, "о", "Садовскому", "Садовским", "Багировым", "Багировой", "Терешковой")
        val lexicon = TestData.lexicon("ru")
        assertTrue(lexicon.contains("садовского"))
        for (word in listOf("садовския", "садовскию", "садовскием", "багировом", "депардьёа", "депардьёом")) {
            assertFalse(word, lexicon.contains(word))
        }
        val wrong = table("people_ru.txt").filter { it[6].startsWith("name") || it[6].startsWith("offered") }.filter { row ->
            val (form, lemma) = row[0].lowercase() to row[7].lowercase()
            val stem = lemma.dropLast(2)
            Regex("(ский|цкий)$") in lemma && form in listOf("${stem}ия", "${stem}ию", "${stem}ием")
        }
        assertEquals(emptyList<List<String>>(), wrong)
    }
    @Test
    fun `an ordinary word gets no capital from a name`() {
        for (word in listOf("морозу", "волков", "белого", "капитан", "железный", "губка", "доктор", "король", "кнессет")) {
            assertNull(word, ru.correct(word, "и").autoCorrection)
        }
        assertEquals(true, TestData.properNouns("ru").lookup("кнессет")?.ambiguous)
        for (word in listOf("will", "loch", "punisher", "hazel", "discord", "docker")) {
            assertNull(word, en.correct(word, "the").autoCorrection)
        }
    }

    @Test
    fun `brands and first names that were missing`() {
        assertCapitals(ru, "про", "Майнкрафт", "Роблокс", "Дискорд", "Старлинк")
        assertCapitals(en, "about", "Viber", "Patreon", "Roblox", "Fortnite", "Starlink", "Zach", "Neville", "Hermione", "Weasley")
        val he = TestData.lexicon("he")
        for (word in listOf("שולמית", "נחמיה", "אסנת", "גיורא")) assertTrue(word, he.contains(word))
    }

    /** Every form has the mark its row of the tool's table gives it, and one left out is no word. */
    @Test
    fun `the lists say what the tables say`() {
        val lexicon = TestData.lexicon("ru")
        val names = TestData.properNouns("ru")
        val rows = table("people_ru.txt")
        assertTrue(rows.size > 4000)
        for (row in rows) {
            val (form, mark, outcome) = Triple(row[0], row[5], row[6])
            val word = form.lowercase()
            when {
                outcome.startsWith("left out") -> {
                    assertNull(form, names.lookup(word))
                    assertFalse(form, lexicon.contains(word))
                }
                outcome.startsWith("name") -> {
                    assertEquals(form, "sure", mark)
                    assertTrue(form, names.isName(word) && lexicon.contains(word))
                }
                outcome.startsWith("offered") -> assertTrue(form, names.lookup(word)?.ambiguous == true && lexicon.contains(word))
            }
        }
        val english = TestData.properNouns("en")
        for (row in table("people_en.txt")) {
            if (row[4].startsWith("name")) assertTrue(row[0], english.isName(row[0].lowercase()))
        }
    }

    /** A family name over the limits has a row: the table and the snapshot cannot drift apart. */
    @Test
    fun `every well-known family name of the snapshot has a row`() {
        val lemmas = table("people_ru.txt").map { it[7] }.toSet()
        val known = File(root, "tools/wikidata_names/family_names_ru.tsv").readLines(Charsets.UTF_8).map { it.split('\t') }
            .filter { it[1].toInt() >= FAMILY_MIN_PEOPLE || it[2].toInt() >= FAMILY_MIN_TOP }.map { it[0] }
        assertTrue(known.size > 500)
        // A form another family name or character took first ("Белый" and "Белая") is that one's row; a Ukrainian spelling has none.
        assertEquals(emptyList<String>(), known.filter { it !in lemmas && it.lowercase() !in formsOf && !it.endsWith("ський") })
    }

    private val formsOf by lazy { table("people_ru.txt").map { it[0].lowercase() }.toSet() }

    private fun table(name: String): List<List<String>> =
        File(root, "tools/make_proper_nouns_out/$name").readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }

    private companion object {
        /** tools/make_proper_nouns.py's limits: this many people have the name, or one of them this many sitelinks. */
        const val FAMILY_MIN_PEOPLE = 30
        const val FAMILY_MIN_TOP = 100
    }
}
