package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * Russian places (#731): countries, regions, rivers, mountains, the cities above a size limit and all
 * towns of Israel, from the Wikidata snapshot (tools/wikidata_names/places.tsv), known with their
 * capital in every case form. tools/make_proper_nouns.py decides each form by the rules of the first
 * names (#725): a place that is an ordinary word too is only offered, a form a slip of a frequent word
 * types more often than people mean it is left out, and its table (make_proper_nouns_out/places_ru.txt)
 * gives the numbers of each.
 */
class PlacesTest {

    private val ru = TestData.corrector("ru", withNames = true)
    private val lexicon = TestData.lexicon("ru")
    private val names = TestData.properNouns("ru")

    @Test
    fun `places typed in lower case stay and get their capital (the issue)`() {
        for ((before, typed, want) in listOf(
            Triple("в", "екатеринбурге", "Екатеринбурге"), Triple("в", "хайфе", "Хайфе"),
            Triple("из", "ашдода", "Ашдода"), Triple("на", "урале", "Урале"), Triple("из", "курска", "Курска"),
            Triple("в", "омске", "Омске"), Triple("в", "уфе", "Уфе"), Triple("в", "тель-авиве", "Тель-Авиве"),
        )) {
            assertTrue(typed, lexicon.contains(typed))
            assertEquals("$before $typed", want, ru.correct(typed, before).autoCorrection)
        }
    }

    @Test
    fun `a slip in a place is fixed to the place`() {
        for ((before, typed, want) in listOf(
            Triple("в", "екатеринбурне", "Екатеринбурге"), Triple("в", "хацфе", "Хайфе"),
            Triple("из", "ашдлда", "Ашдода"), Triple("на", "урвле", "Урале"),
        )) {
            assertEquals("$before $typed", want, ru.correct(typed, before).autoCorrection)
        }
    }

    /**
     * Places that are ordinary words too ("орёл", an eagle; "белая", white; "мирный", peaceful), and a
     * city's form that is an adjective's too ("омском", "днепропетровском"): only offered.
     */
    @Test
    fun `a place that is an ordinary word too is only offered`() {
        for (word in listOf("орел", "белая", "мирный", "вена", "иваново", "куба", "рига", "омском", "днепропетровском")) {
            assertEquals(word, true, names.lookup(word)?.ambiguous)
            assertNull(word, ru.correct(word, "и").autoCorrection)
        }
    }

    /** "в омском театре" is the adjective, no capital; "в Омске" is the city and keeps it (#731 review). */
    @Test
    fun `a city's form that is an adjective's too gets no capital, the city's own forms do`() {
        assertNull(ru.correct("омском", "в").autoCorrection)
        assertNull(ru.correct("театре", "омском").autoCorrection)
        assertEquals("Омске", ru.correct("омске", "в").autoCorrection)
        assertEquals("Омском", ru.correct("Омском", "под").autoCorrection ?: "Омском")
    }

    /**
     * A place that is an ordinary noun as well: a well-known one gets its capital ("на волге", "к берлину",
     * "из ханоя"), unless the noun is in use too ("на кургане", "в панаме"); a less known one gets it only
     * by its own capitals in the corpus ("через рубикон") (#752 review).
     */
    @Test
    fun `a well-known place that is an ordinary noun as well gets its capital, a noun in use does not`() {
        for ((before, typed, want) in listOf(
            Triple("на", "волге", "Волге"), Triple("в", "калуге", "Калуге"), Triple("в", "дамаске", "Дамаске"),
            Triple("к", "берлину", "Берлину"), Triple("из", "ханоя", "Ханоя"),
        )) {
            assertEquals("$before $typed", want, ru.correct(typed, before).autoCorrection)
        }
        for ((before, typed) in listOf("на" to "кургане", "с" to "атласом", "через" to "рубикон", "в" to "панаме")) {
            assertEquals(typed, true, names.lookup(typed)?.ambiguous)
            assertNull("$before $typed", ru.correct(typed, before).autoCorrection)
        }
    }

    /** A name in -ский, -цкий or -ной declines as the adjective it is: "Кропивницкого", never "Кропивницкия". */
    @Test
    fun `a place named by an adjective declines as one`() {
        for (word in listOf("кропивницкого", "кропивницкому", "кропивницким", "кропивницком", "шептицкого",
                "яблоновском", "берёзовскому", "каменска-уральского", "каменске-уральском", "петропавловске-камчатском")) {
            assertTrue(word, lexicon.contains(word))
        }
        for (word in listOf("кропивницкия", "кропивницкию", "кропивницкием", "шептицкия", "яблоновскием")) {
            assertFalse(word, lexicon.contains(word))
        }
        // "в лозовой роще": the town Лозовая is an everyday adjective as well, so only offered.
        assertEquals(true, names.lookup("лозовой")?.ambiguous)
        assertNull(ru.correct("лозовой", "в").autoCorrection)
    }

    /** "Бразилиа", "Гаруа", "Бьенхоа" do not decline: no "бразилиы". A town in -ск is offered in -ском. */
    @Test
    fun `names in a vowel and -а keep one form, towns in -ск are offered in -ском`() {
        for (word in listOf("бразилиа", "гаруа", "бьенхоа")) assertTrue(word, lexicon.contains(word))
        for (word in listOf("бразилиы", "бразилие", "гаруы", "бьенхоы")) assertFalse(word, lexicon.contains(word))
        for (word in listOf("слуцком", "новоуральском")) {
            assertEquals(word, true, names.lookup(word)?.ambiguous)
            assertNull("в $word районе", ru.correct(word, "в").autoCorrection)
        }
    }

    /**
     * A place none of whose forms is counted and that is not well known: a slip of a frequent word wins,
     * and with its nominative go its other forms ("иксал" is "искал"; "дили" is left out, so is "дилям").
     * A well-known one keeps the measure: "в перми" is Пермь, never "перси" (#752 review).
     */
    @Test
    fun `an uncounted place gives way to a slip, a well-known one does not`() {
        assertEquals("искал", ru.correct("иксал", "я").autoCorrection)
        for (word in listOf("иксале", "дилям", "дилях")) {
            assertFalse(word, lexicon.contains(word))
            assertNull(word, names.lookup(word))
        }
        assertEquals("Перми", ru.correct("перми", "в").autoCorrection)
    }

    /**
     * A well-known place whose nominative is a slip of a frequent word ("ош" of "о", "обь" of "об", "хива" of
     * "жива"): that one stays unknown, each other form is judged by its own numbers (#755).
     */
    @Test
    fun `the forms of a well-known place stay though its nominative is a slip`() {
        for ((before, typed, want) in listOf(
            Triple("в", "оше", "Оше"), Triple("из", "оша", "Оша"), Triple("над", "обью", "Обью"),
            Triple("в", "хиве", "Хиве"), Triple("в", "прае", "Прае"),
        )) {
            assertTrue(typed, lexicon.contains(typed))
            assertEquals("$before $typed", want, ru.correct(typed, before).autoCorrection)
            assertNull("$before $want", ru.correct(want, before).autoCorrection)
        }
        // The corpus has "оби" in lower case only, so it is offered.
        assertTrue("оби", lexicon.contains("оби"))
        assertEquals(true, names.lookup("оби")?.ambiguous)
        assertNull(ru.correct("оби", "на").autoCorrection)
        // Slips type these as often as people mean them ("живы", "пари"): offered, and no word of the dictionary,
        // so the slip is still put right.
        for (word in listOf("хивы", "праи")) {
            assertFalse(word, lexicon.contains(word))
            assertEquals(word, true, names.lookup(word)?.ambiguous)
        }
        for (before in listOf("вы", "они", "мы", "все")) assertEquals(before, "живы", ru.correct("хивы", before).autoCorrection)
        val town = ru.correct("хивы", "из")
        assertNull("$town", town.autoCorrection)
        assertTrue("$town", "Хивы" in town.suggestions.take(3).map { it.text })
        for (word in listOf("ош", "обь", "хива", "прая", "ошу", "хиву", "хивой")) assertFalse(word, lexicon.contains(word))
    }

    /** A city's district ("Аэропорт", "Центр") and a label of several words are not taken. */
    @Test
    fun `districts are no places to put in`() {
        val rows = tableRows()
        for (label in listOf("Аэропорт", "Центр", "Гражданка", "Минеральные Воды")) {
            assertTrue(label, rows.any { it[0] == label && it[6].startsWith("not taken") })
        }
        for (word in listOf("аэропорт", "центр", "гражданка")) {
            assertNull(word, names.lookup(word))
        }
    }

    /**
     * The adjectives and the people of the common places (#731 review: "екатеринбургский", "минчанин"):
     * ordinary words, known, in lower case and on no list.
     */
    @Test
    fun `words of places are ordinary words`() {
        for (word in listOf("екатеринбургский", "екатеринбургской", "хайфский", "минчанин", "минчанами", "тель-авивском")) {
            assertTrue(word, lexicon.contains(word))
            assertNull(word, names.lookup(word))
            assertNull(word, ru.correct(word, "и").autoCorrection)
        }
    }

    /**
     * Each form of the table is what the list says: a sure one is on the list by itself with a proof,
     * an offered one is offered, one left out is unknown; and every place form the proofs give a
     * Wikidata place has a row.
     */
    @Test
    fun `every place form on the list has a row in the table that says why`() {
        val rows = tableRows()
        val entries = listEntries()
        val proofs = File(root, "tools/make_proper_nouns_out/proofs_ru.txt").readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { it.substringBefore('\t') to it.substringAfter('\t', "") }
        assertTrue(rows.size > 5000)
        for (row in rows) {
            val (form, mark, outcome) = Triple(row[0], row[5], row[6])
            val word = form.lowercase()
            when {
                outcome.startsWith("left out") -> {
                    assertNull(form, names.lookup(word))
                    assertFalse(form, lexicon.contains(word))
                    // Kept only where the user's own Shift typed its capital (#743), unless the table says not.
                    assertEquals(form, NOT_CAPITAL_ONLY !in outcome, names.isCapitalOnly(word))
                }
                outcome == "listed by another rule" -> assertTrue(form, word in entries)
                outcome == "word added" -> assertTrue(form, lexicon.contains(word) && word !in entries)
                mark == "sure" -> assertEquals(form, "", entries[word])
                mark == "?" -> assertEquals(form, true, names.lookup(word)?.ambiguous)
            }
        }
        val inTable = rows.map { it[0] }.toSet()
        val placeProofs = listOf("OpenCorpora: no reading of it; Wikidata: a place", "OpenCorpora: a place in every reading",
                                 "hand list HAND_PLACES", "hand list PLACE_SURE")
        val missing = proofs.filter { (form, why) -> placeProofs.any(why::startsWith) && form !in inTable }.keys
        assertEquals(emptyList<String>(), missing.toList())
    }

    /**
     * The share of common places known with their capital, in the nominative and one case form, per
     * group (#731's check): printed for the PR, with a floor each.
     */
    @Test
    fun `common places are known, listed and declined`() {
        val failures = ArrayList<String>()
        val report = buildString {
            appendLine("| group | places | covered % | not covered |")
            appendLine("|---|---:|---:|---|")
            for ((group, places) in COMMON) {
                val pairs = places.split(' ').map { it.split('/') }
                val missing = pairs.filterNot { forms ->
                    forms.all { f -> lexicon.contains(f.lowercase()) && names.lookup(f.lowercase()) != null }
                }.map { it.joinToString("/") }
                val share = 100.0 * (pairs.size - missing.size) / pairs.size
                appendLine("| $group | ${pairs.size} | ${String.format(Locale.ROOT, "%.1f", share)} | ${missing.joinToString(" ")} |")
                if (share < FLOOR.getValue(group)) failures += "$group: %.1f%% under %d%%".format(Locale.ROOT, share, FLOOR.getValue(group))
            }
        }
        println("PLACES ru:\n$report")
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private val root = TestData.moduleDir.canonicalFile.parentFile

    /** The rows of the tool's table: form, counts, reading, slip, mark, outcome, place. */
    private fun tableRows(): List<List<String>> =
        File(root, "tools/make_proper_nouns_out/places_ru.txt").readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }

    /** {form in lower case: its mark} of names/ru.txt ("" for a sure name). */
    private fun listEntries(): Map<String, String> =
        File(TestData.moduleDir, "src/main/assets/names/ru.txt").readLines(Charsets.UTF_8)
            .map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() && !it.startsWith("@") }
            .map { it.split(Regex("\\s+")) }
            .associate { it[0].lowercase() to it.getOrElse(1) { "" } }

    private companion object {
        /** What the table adds to a form left out but not marked " ^" (tools/make_proper_nouns.py, #743). */
        const val NOT_CAPITAL_ONLY = "; not marked \" ^\": "

        /** Common places by group, each with a case form: #731's check, written by hand. */
        val COMMON = linkedMapOf(
            "Russia and its neighbours" to
                "Москва/Москве Петербург/Петербурге Урал/Урале Алтай/Алтае Нева/Неве Енисей/Енисее Камчатка/Камчатке " +
                "Днепр/Днепре Новосибирск/Новосибирске Екатеринбург/Екатеринбурге Казань/Казани Омск/Омске " +
                "Челябинск/Челябинске Уфа/Уфе Красноярск/Красноярске Пермь/Перми Воронеж/Воронеже Волгоград/Волгограде " +
                "Саратов/Саратове Краснодар/Краснодаре Самара/Самаре Ростов/Ростове Байкал/Байкале Мурманск/Мурманске " +
                "Владивосток/Владивостоке Иркутск/Иркутске Тюмень/Тюмени Курск/Курске Волга/Волге Сибирь/Сибири " +
                "Минск/Минске Киев/Киеве Харьков/Харькове Одесса/Одессе Днепропетровск/Днепропетровске Донецк/Донецке " +
                "Николаев/Николаеве Херсон/Херсоне Львов/Львове Гомель/Гомеле Витебск/Витебске Ереван/Ереване " +
                "Вильнюс/Вильнюсе Таллин/Таллине Ташкент/Ташкенте Бишкек/Бишкеке Астана/Астане",
            "Countries" to
                "Россия/России Украина/Украине Белоруссия/Белоруссии Беларусь/Беларуси Армения/Армении " +
                "Азербайджан/Азербайджане Молдова/Молдове Молдавия/Молдавии Чехия/Чехии Словакия/Словакии " +
                "Израиль/Израиле Германия/Германии Франция/Франции Италия/Италии Испания/Испании Польша/Польше " +
                "Казахстан/Казахстане Узбекистан/Узбекистане Латвия/Латвии Литва/Литве Эстония/Эстонии Турция/Турции " +
                "Египет/Египте Таиланд/Таиланде Китай/Китае Япония/Японии Канада/Канаде",
            "Israel" to
                "Хайфа/Хайфе Ашдод/Ашдоде Ашкелон/Ашкелоне Нетания/Нетании Хадера/Хадере Герцлия/Герцлии " +
                "Раанана/Раанане Реховот/Реховоте Холон/Холоне Нагария/Нагарии Кармиэль/Кармиэле Цфат/Цфате " +
                "Тверия/Тверии Димона/Димоне Арад/Араде Нешер/Нешере Модиин/Модиине Лод/Лоде Рамла/Рамле " +
                "Негев/Негеве Кинерет/Кинерете Иерусалим/Иерусалиме Тель-Авив/Тель-Авиве Эйлат/Эйлате Афула/Афуле " +
                "Бат-Ям/Бат-Яме Беэр-Шева/Беэр-Шеве Петах-Тиква/Петах-Тикве",
            "Cities of the world" to
                "Анталья/Анталье Пхукет/Пхукете Париж/Париже Лондон/Лондоне Берлин/Берлине Рим/Риме Прага/Праге " +
                "Нью-Йорк/Нью-Йорке Стамбул/Стамбуле Барселона/Барселоне Амстердам/Амстердаме Мадрид/Мадриде " +
                "Пекин/Пекине Цюрих/Цюрихе Мюнхен/Мюнхене Варшава/Варшаве Будапешт/Будапеште",
        )

        /**
         * The covered share (%) each group must keep, a little under #731's 100 in every group (master had
         * 14.9, 70.4, 3.6 and 76.5).
         */
        val FLOOR = mapOf("Russia and its neighbours" to 95, "Countries" to 95, "Israel" to 95, "Cities of the world" to 90)
    }
}
