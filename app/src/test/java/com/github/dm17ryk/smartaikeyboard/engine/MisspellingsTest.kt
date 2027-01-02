package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The reviewed misspellings tables (assets/misspell) and how the corrector uses them (#205). */
class MisspellingsTest {

    private val en = TestData.corrector("en")
    private val ru = TestData.corrector("ru")

    private val he = TestData.corrector("he")

    /** Languages with a table: Hebrew too since #984. */
    private val langs = listOf("en", "ru", "he")

    // ------------------------------------------------------------ loading

    @Test
    fun `a table loads its lines and skips comments and broken lines`() {
        val table = Misspellings.load(
            """
            # a comment
            вобщем	в общем
            Сдесь	Здесь   # case does not matter
            broken line without a tab
            Анкэье   # no word: no right form
            	no wrong word
            alot	a lot
            """.trimIndent().reader().buffered(),
        )
        assertEquals(3, table.size)
        assertEquals("в общем", table.fixOf("вобщем"))
        assertEquals("в общем", table.fixOf("Вобщем"))
        assertEquals("здесь", table.fixOf("сдесь"))
        assertEquals("a lot", table.fixOf("alot"))
        assertNull(table.fixOf("здесь"))
        assertEquals(setOf("анкэье"), table.noWords)
        assertNull(table.fixOf("анкэье"))
        assertEquals(setOf("вобщем", "сдесь", "alot", "анкэье"), table.leftOut)
        assertEquals(table.leftOut, table.withEndings("жте\tжьте".reader().buffered()).leftOut)
    }

    @Test
    fun `every table loads`() {
        assertTrue(TestData.misspellings("ru").size >= 100)
        assertTrue(TestData.misspellings("en").size >= 50)
        assertTrue(TestData.misspellings("he").size >= 200)
    }

    // ------------------------------------------------------------ the tables themselves

    /** Table words the dictionary file never had: misspellings reported from the phone (#497, #753). */
    private val reported = mapOf(
        "ru" to setOf(
            "дезайнер", "хотяб", "еслиб", "еслибы", "когдаб", "ктоб", "былоб", "какбы", "вродебы", "будтобы", "какбудто",
            "чеж",  // #885
            "севодня",  // #570
            "андройд", "андройда", "андройду", "андройдом", "андройде", "андройды", "андройдов", "андройдам", "андройдами",  // #906
            "проэкта", "проэкту", "проэктом", "проэкте", "проэкты", "проэктов", "проэктам", "проэктами", "проэктах",  // #803: the forms of "проэкт"
        ),
        "en" to setOf("theyd", "neednt", "mightve", "mustve", "thatll", "itd", "wholl", "whod"),  // #921
    )

    /** The words below a table's line "#not in the word list" (#984): reported ones too, told by the file itself. */
    private fun belowMark(lang: String): Set<String> = TestData.source(lang).open(LanguageEntry.MISSPELLINGS)!!.use { reader ->
        reader.readLines().dropWhile { !it.startsWith("#not in the word list") }.drop(1)
            .map { it.substringBefore('#').trim() }.filter { '\t' in it }.map { it.substringBefore('\t').trim() }.toSet()
    }

    /** The English endings after an apostrophe, and the two words that are no contraction with one (#921): the list has no word with one. */
    private val contractionEndings = setOf("t", "m", "s", "d", "re", "ve", "ll")
    private val apostropheWords = setOf("ma'am", "o'clock")

    @Test
    fun `every wrong word was in the dictionary and has left it`() {
        for (lang in langs) {
            val raw = TestData.rawLexicon(lang)
            val lexicon = TestData.lexicon(lang)
            val reportedHere = reported[lang].orEmpty() + belowMark(lang)
            for (wrong in TestData.misspellings(lang).leftOut) {
                if (wrong in reportedHere) {
                    assertFalse("$lang $wrong is in the dictionary file: not a reported word", raw.contains(wrong))
                } else {
                    assertTrue("$lang $wrong is not in the dictionary file", raw.contains(wrong))
                    assertTrue("$lang $wrong was not left out", wrong in lexicon.leftOut)
                }
                assertFalse("$lang $wrong is still a known word", lexicon.contains(wrong))
            }
        }
    }

    /** "дезайнер" (#497) is reviewed and put right, and the letter model learns nothing from it. */
    @Test
    fun `a reported misspelling is put right and teaches the letter model nothing`() {
        assertEquals("дизайнер", ru.correct("дезайнер").autoCorrection)
        assertEquals("Дизайнер", ru.correct("Дезайнер", BigramModel.START).autoCorrection)
        assertFalse("дезайнер" in TestData.lexicon("ru").leftOut)
        val whole = CharModel.train(TestData.rawLexicon("ru").countedWords())
        val model = Languages.charModel(TestData.lexicon("ru"), TestData.misspellings("ru"))
        assertEquals(whole.logProb("дезайнер"), model.logProb("дезайнер"), 1e-9)
    }

    /** The table keeps one right form per wrong word: a second line for the same word would silently win (#621 review). */
    @Test
    fun `no wrong word is listed twice`() {
        for (lang in langs) {
            val wrongs = TestData.source(lang).open(LanguageEntry.MISSPELLINGS)!!.use { reader ->
                reader.lineSequence().map { it.substringBefore('#').trim() }
                    .mapNotNull { line -> line.split('\t').takeIf { it.size <= 2 }?.first()?.trim()?.lowercase() }
                    .filter { it.isNotEmpty() }.toList()
            }
            val twice = wrongs.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
            assertTrue("$lang: $twice", twice.isEmpty())
        }
    }

    @Test
    fun `every right form is made of dictionary words`() {
        for (lang in langs) {
            val lexicon = TestData.lexicon(lang)
            val table = TestData.misspellings(lang)
            for (wrong in table.words) {
                val right = table.fixOf(wrong)!!
                for (part in right.split(' ')) {
                    if ('\'' in part && part in apostropheWords) continue
                    val ending = part.substringAfter('\'', "")
                    if (ending.isNotEmpty()) assertTrue("$lang $wrong -> $right: $ending", ending in contractionEndings)
                    assertTrue("$lang $wrong -> $right: $part", lexicon.contains(part.substringBefore('\'')))
                }
            }
        }
    }

    /**
     * A hyphenated dictionary word with the letters of a table word ("в-общем" for "вобщем") would
     * be preferred once the table word left the dictionary, and put a hyphen into the right form
     * typed with a space ("потому что" -> "потому-что"): the table must list it too.
     */
    @Test
    fun `no hyphenated dictionary word spells a table word`() {
        for (lang in langs) {
            val lexicon = TestData.lexicon(lang)
            val table = TestData.misspellings(lang)
            val letters = table.words.associateBy { it.replace("-", "") }
            for (word in lexicon.words()) {
                if ('-' !in word) continue
                val wrong = letters[word.replace("-", "")] ?: continue
                assertEquals("$lang $word spells $wrong", table.fixOf(wrong)!!.replace(' ', '-'), word)
            }
        }
    }

    // ------------------------------------------------------------ corrections

    @Test
    fun `a misspelling becomes its right form`() {
        assertEquals("в общем", ru.correct("вобщем").autoCorrection)
        assertEquals("в общем", ru.correct("вообщем").autoCorrection)
        assertEquals("в общем-то", ru.correct("вобщем-то").autoCorrection)
        assertEquals("здесь", ru.correct("сдесь").autoCorrection)
        assertEquals("извини", ru.correct("извени").autoCorrection)
        assertEquals("потому что", ru.correct("потому-что").autoCorrection)
        assertEquals("a lot", en.correct("alot").autoCorrection)
        assertEquals("definitely", en.correct("definately").autoCorrection)
        assertEquals("until", en.correct("untill").autoCorrection)
    }

    @Test
    fun `a misspelling is no known word`() {
        for (w in listOf("вобщем", "вообщем", "сдесь", "извени")) assertFalse(w, ru.isKnown(w))
        for (w in listOf("alot", "recieve", "seperate")) assertFalse(w, en.isKnown(w))
        assertFalse(ru.correct("вобщем").typedIsKnown)
    }

    @Test
    fun `the right form leads the suggestions`() {
        assertEquals("в общем", ru.correct("вобщем").suggestions.first().text)
        assertEquals(Corrector.Kind.SPLIT, ru.correct("вобщем").suggestions.first().kind)
        assertEquals("здесь", ru.correct("сдесь").suggestions.first().text)
        assertEquals(Corrector.Kind.CORRECTION, ru.correct("сдесь").suggestions.first().kind)
    }

    @Test
    fun `the case typed is kept`() {
        assertEquals("В общем", ru.correct("Вобщем").autoCorrection)
        assertEquals("В ОБЩЕМ", ru.correct("ВОБЩЕМ").autoCorrection)
        assertEquals("Здесь", ru.correct("Сдесь").autoCorrection)
        assertEquals("A lot", en.correct("Alot").autoCorrection)
        assertEquals("В общем", ru.correct("Вобщем").suggestions.first().text)
    }

    /** What the user typed while looking for the right form: never offered a table word. */
    @Test
    fun `a misspelling is never suggested`() {
        for ((c, lang) in listOf(ru to "ru", en to "en", he to "he")) {
            val table = TestData.misspellings(lang)
            for (wrong in table.words) {
                val inputs = listOf(wrong, wrong.dropLast(1), wrong.drop(1), table.fixOf(wrong)!!.replace(" ", ""))
                for (input in inputs.filter { it.length >= 2 }) {
                    val offered = c.correct(input).suggestions.map { it.text.lowercase() }
                    assertTrue("$lang $input offers ${offered.filter { it in table.words }}", offered.none { it in table.words })
                }
            }
        }
    }

    /** "через" offered the misspelling "черезвычайно" as its completion (#445). */
    @Test
    fun `a word never offers a misspelling as its completion`() {
        for (previous in listOf(null, BigramModel.START, "это")) {
            for (input in listOf("через", "Через", "черезв", "черезвыч")) {
                val offered = ru.correct(input, previous).suggestions.map { it.text.lowercase() }
                assertFalse("$input after $previous offers $offered", "черезвычайно" in offered)
            }
        }
        assertEquals("чрезвычайно", ru.correct("черезвычайно").autoCorrection)
    }

    /**
     * Misspellings found in the word lists for #445, one of each kind: none is a known word, none is
     * offered while it is typed, and each becomes its right form.
     */
    @Test
    fun `the misspellings found for 445 are put right`() {
        val cases = listOf(
            ru to ("черезвычайно" to "чрезвычайно"),
            ru to ("обьяснить" to "объяснить"),
            ru to ("сьесть" to "съесть"),
            ru to ("серъезно" to "серьезно"),
            ru to ("удасться" to "удастся"),
            ru to ("пытаеться" to "пытается"),
            ru to ("расслабтесь" to "расслабьтесь"),
            ru to ("предпологаю" to "предполагаю"),
            ru to ("одинадцать" to "одиннадцать"),
            en to ("remeber" to "remember"),
            en to ("eveything" to "everything"),
            en to ("definetly" to "definitely"),
            en to ("dissapointed" to "disappointed"),
            en to ("strenght" to "strength"),
        )
        for ((c, case) in cases) {
            val (wrong, right) = case
            assertFalse("$wrong is a known word", c.isKnown(wrong))
            assertEquals(wrong, right, c.correct(wrong).autoCorrection)
            for (n in 3 until wrong.length) {
                val offered = c.correct(wrong.take(n)).suggestions.map { it.text.lowercase() }
                assertFalse("${wrong.take(n)} offers $wrong", wrong in offered)
            }
        }
    }

    /** "ингридиент" and its forms were words of the list (#1236); words, names and words of a neighbour language stay as typed. */
    @Test
    fun `the misspellings of 1236 in the forms the list has are put right, and words like them stay`() {
        for (ending in listOf("", "а", "у", "ом", "е", "ы", "ов", "ам", "ами", "ах")) {
            assertEquals("ингредиент$ending", ru.correct("ингридиент$ending").autoCorrection)
        }
        assertEquals("бессонница", ru.correct("бессоница").autoCorrection)
        assertEquals("искусство", ru.correct("исскуство").autoCorrection)
        assertEquals("девчонками", ru.correct("девченками").autoCorrection)
        val ruTable = TestData.misspellings("ru")
        for (w in listOf("маленька", "небольша", "хорошея", "плахой", "лимузен", "ванилли", "мошина", "бабушко", "проблемо")) assertNull(w, ruTable.fixOf(w))
        val enTable = TestData.misspellings("en")
        for (w in listOf("widnes", "hendred", "stoping", "stoped", "nealy", "sergent", "sherriff", "brillant")) assertNull(w, enTable.fixOf(w))
        assertNull(en.correct("Widnes").autoCorrection)
        assertNull(en.correct("Nealy", "craig").autoCorrection)
        // "מעיינים" (springs) is "מעיין" with its plural, no "מ" before "עיינים".
        for (w in listOf("מעיינים", "ומעיינים", "שמעיינים", "המעיינים")) assertNull(w, he.correct(w).autoCorrection)
    }

    /** Every misspelling that the change note of #1236 names. */
    @Test
    fun `the examples of the note of 1236 are put right`() {
        for ((wrong, right) in listOf(
            "исскуство" to "искусство", "девченка" to "девчонка", "ингридиент" to "ингредиент", "вообщем" to "в общем",
            "врядли" to "вряд ли", "харашо" to "хорошо", "мужичек" to "мужичок", "мужичёк" to "мужичок",
        )) assertEquals(right, ru.correct(wrong).autoCorrection)
        for ((wrong, right) in listOf(
            "beatiful" to "beautiful", "completly" to "completely", "comission" to "commission", "definately" to "definitely",
            "becouse" to "because", "goodmorning" to "good morning",
        )) assertEquals(right, en.correct(wrong).autoCorrection)
        for ((wrong, right) in listOf("מכייון" to "מכיוון", "סליכה" to "סליחה", "תשובא" to "תשובה")) {
            assertEquals(right, he.correct(wrong).autoCorrection)
        }
    }

    /** As likely a slip of a commoner word as a misspelling (#1236): no line says what they are, so the word before tells. */
    @Test
    fun `a misspelling that may also be a slip of another word is judged by the word before`() {
        for ((typed, previous, right) in listOf(
            Triple("eigth", "have", "eight"), Triple("sence", "ever", "since"), Triple("ommit", "to", "commit"),
            Triple("wnat", "i", "want"), Triple("wnat", "know", "what"), Triple("theif", "a", "thief"), Triple("theif", "of", "their"),
            Triple("committe", "the", "committee"), Triple("committe", "have", "committed"),
        )) assertEquals("$previous $typed", right, en.correct(typed, previous).autoCorrection)
        for ((typed, previous, right) in listOf(
            Triple("здача", "сложная", "задача"), Triple("здать", "долго", "ждать"), Triple("зависить", "это", "зависит"),
            Triple("ребенак", "для", "ребёнка"), Triple("желудак", "болит", "желудок"), Triple("смотреш", "я", "смотрел"),
            Triple("ороль", "мой", "король"), Triple("ороль", "главную", "роль"), Triple("менно", "вот", "именно"),
            Triple("родилс", "он", "родился"), Triple("родилс", "она", "родила"), Triple("хочетс", "мне", "хочется"), Triple("хочетс", "он", "хочет с"),
        )) assertEquals("$previous $typed", right, ru.correct(typed, previous).autoCorrection)
        assertNull("the name", ru.correct("Менно", "сказал", ownCapital = true).autoCorrection)
        for (w in listOf("committe", "родилс", "хочетс", "ороль", "менно")) assertFalse(w, en.isKnown(w) || ru.isKnown(w))
    }

    /** Where a slip of another common word is as likely (#1236), the line names the words before that ask for the right form. */
    @Test
    fun `a misspelling with another likely reading is put right where the word before asks for it`() {
        for ((typed, previous, right) in listOf(
            Triple("choise", "no", "choice"), Triple("choise", "to", "choose"), Triple("peice", "a", "piece"), Triple("peice", "the", "price"),
            Triple("colleage", "my", "colleague"), Triple("colleage", "to", "college"), Triple("neice", "my", "niece"), Triple("neice", "of", "nice"),
            Triple("ninty", "hundred", "ninety"), Triple("ninty", "the", "ninth"), Triple("nineth", "the", "ninth"), Triple("nineth", "is", "ninety"),
            Triple("sieze", "to", "seize"), Triple("sieze", "the", "size"), Triple("anual", "an", "annual"), Triple("anual", "a", "manual"),
            Triple("humerous", "very", "humorous"), Triple("humerous", "the", "numerous"), Triple("conquerer", "the", "conqueror"),
            Triple("conquerer", "is", "conquered"), Triple("succeded", "he", "succeeded"), Triple("succeded", "to", "succeed"),
            Triple("sinse", BigramModel.START, "since"), Triple("sinse", "ever", "since"), Triple("sinse", "make", "sense"), Triple("sinse", "no", "sense"),
            Triple("sinse", "common", "sense"), Triple("delivey", "the", "delivery"), Triple("delivey", "to", "deliver"),
            Triple("whitch", BigramModel.START, "which"), Triple("whitch", "in", "which"), Triple("whitch", "wicked", "witch"),
        )) assertEquals("$previous $typed", right, en.correct(typed, previous).autoCorrection)
        for ((typed, previous, right) in listOf(
            Triple("колеги", "мои", "коллеги"), Triple("колеги", "на", "колени"), Triple("заниматся", "буду", "заниматься"), Triple("заниматся", "он", "занимается"),
            Triple("старатся", "надо", "стараться"), Triple("старатся", "он", "старается"), Triple("ненавидить", "могу", "ненавидеть"),
            Triple("ненавидить", "он", "ненавидит"), Triple("борятся", "они", "борются"), Triple("борятся", "не", "боятся"),
            Triple("балон", "газовый", "баллон"), Triple("балон", "на", "балкон"), Triple("компромиса", "без", "компромисса"), Triple("вернутс", "они", "вернутся"),
            Triple("страно", BigramModel.START, "странно"), Triple("страно", "это", "странно"), Triple("страно", "мне", "страшно"), Triple("страно", "не", "страшно"),
            Triple("видить", "хочу", "видеть"), Triple("видить", "тебя", "видеть"), Triple("видить", "он", "видит"),
            Triple("котороя", "женщина", "которая"), Triple("котороя", "письмо", "которое"),
        )) assertEquals("$previous $typed", right, ru.correct(typed, previous).autoCorrection)
        assertEquals("the witch is offered first", "witch", en.correct("whitch", "the").suggestions.first().text)
        for (previous in listOf(BigramModel.START, "и")) assertNull("the name after $previous", ru.correct("Балон", previous, ownCapital = true).autoCorrection)
        for (w in listOf("choise", "conquerer", "succeded", "delivey")) assertFalse(w, en.isKnown(w))
        for (w in listOf("скорбить", "ненавидить", "борятся", "балон", "вернутс", "страно", "видить", "котороя")) assertFalse(w, ru.isKnown(w))
    }

    /** A misspelling typed with a neighbouring key on top reaches the table's right form (#404). */
    @Test
    fun `a misspelling with a slip on top becomes its right form`() {
        // "Аобщем": "вобщем" with а (next to в) for в, at the start of a sentence, as on the phone.
        val start = ru.correct("Аобщем", BigramModel.START)
        assertEquals("В общем", start.autoCorrection)
        assertEquals("В общем", start.suggestions.first().text)
        assertEquals("в общем", ru.correct("аобщем", BigramModel.START).autoCorrection)
        // "recueve": "recieve" with u (next to i) for i.
        assertEquals("receive", en.correct("recueve").autoCorrection)
    }

    @Test
    fun `a misspelling with a slip on top is never offered itself`() {
        for ((c, input) in listOf(ru to "аобщем", en to "recueve")) {
            val offered = c.correct(input).suggestions.map { it.text.lowercase() }
            assertFalse("$input offers $offered", offered.any { it == "вобщем" || it == "recieve" })
        }
    }

    /** A dictionary word one slip from a misspelling ("slot": "alot") is a word of its own (#404). */
    @Test
    fun `a dictionary word one slip from a misspelling stays as typed`() {
        assertNull(en.correct("slot").autoCorrection)
        assertNull(en.correct("slot", BigramModel.START).autoCorrection)
        assertNull(ru.correct("тесно").autoCorrection)
        assertNull(ru.correct("тесно", BigramModel.START).autoCorrection)
    }

    @Test
    fun `halves of a misspelling split by a space make its right word`() {
        assertEquals("действительно", ru.tryMerge("дес", "твительно"))
        assertEquals("Здесь", ru.tryMerge("Сд", "есь"))
    }

    /** Two words whose letters spell a table word ("be live": "belive") stay two words (#209 review). */
    @Test
    fun `two words never join into the right form of a misspelling`() {
        assertNull(en.tryMerge("be", "live", "will"))
        assertNull(en.tryMerge("be", "live"))
        assertNull(en.tryMerge(listOf("be", "live"), BigramModel.START))
        // One half no word: the halves still make the right word.
        assertEquals("действительно", ru.tryMerge("дес", "твительно", BigramModel.START))
    }

    @Test
    fun `two right words typed apart stay as typed`() {
        assertNull(ru.tryMerge("в", "общем"))
        assertNull(ru.tryMerge("потому", "что"))
        assertNull(ru.tryMerge("что", "ли"))
        assertNull(en.tryMerge("a", "lot"))
    }

    // ------------------------------------------------------------ a hyphen for a space (#621)

    /** "же", "бы" and "ли" are written apart: a form joined to one by a hyphen is put right with the space. */
    @Test
    fun `a particle joined by a hyphen becomes two words`() {
        val cases = listOf(
            "всё-же" to "всё же", "все-же" to "все же", "так-же" to "так же", "что-же" to "что же",
            "что-бы" to "чтобы", "если-бы" to "если бы", "так-ли" to "так ли", "всего-лишь" to "всего лишь",
            "как-будто" to "как будто",  // #639
        )
        for ((wrong, right) in cases) {
            assertFalse("$wrong is a known word", ru.isKnown(wrong))
            for (previous in listOf(null, "как", "я")) {
                val result = ru.correct(wrong, previous)
                assertEquals("$wrong after $previous", right, result.autoCorrection)
                assertEquals("$wrong after $previous", right, result.suggestions.first().text)
            }
        }
        assertEquals("Всё же", ru.correct("Всё-же", BigramModel.START).autoCorrection)
    }

    /** The issue's check: no dictionary word is a word and a particle written apart, joined by a hyphen. */
    @Test
    fun `no dictionary word joins a particle written apart by a hyphen`() {
        val lexicon = TestData.lexicon("ru")
        // "угодно" is written apart too ("что угодно", "где угодно"), unlike "-нибудь" and "-либо".
        val particles = setOf("же", "ж", "бы", "б", "ли", "ль", "угодно")
        // "г-же" (госпоже), "б-же" (Боже) and "м-ль" (мадемуазель) are abbreviations, not a word and a particle.
        val words = setOf("г-же", "б-же", "м-ль")
        val joined = lexicon.words().filter { w ->
            '-' in w && w !in words && w.substringAfterLast('-') in particles && lexicon.contains(w.substringBeforeLast('-'))
        }
        assertTrue("$joined", joined.isEmpty())
    }

    /** Two words typed together got the hyphenated misspelling with their letters: "всеже" became "все-же" (#621). */
    @Test
    fun `particles typed together become two words, not the hyphenated misspelling`() {
        for (previous in listOf(null, "как")) {
            val result = ru.correct("всеже", previous)
            assertEquals("after $previous", "все же", result.autoCorrection)
            assertTrue("after $previous: ${result.suggestions}", result.suggestions.none { '-' in it.text })
        }
    }

    /**
     * "вмежн" after "как" (#621): the strip offered the misspelling "всё-же", two slips away, and
     * "важен" went in on the phone. The right form "всё же" is offered in its place, and never put
     * in on its own (two slips and a space left out).
     */
    @Test
    fun `a hyphen for a space two slips away is offered, never put in`() {
        val result = ru.correct("вмежн", "как")
        assertNull(result.autoCorrection)
        val strip = result.suggestions.take(2).map { it.text }
        assertTrue("$strip", "всё же" in strip)
        assertTrue("${result.suggestions}", result.suggestions.none { it.text.endsWith("-же") })
    }

    /**
     * Such a right form wins every rule but its own (#621 review): "быолбы" is "было бы" two slips
     * away, far ahead of every other reading. It is offered first and never put in, and "был бы"
     * below it does not go in either.
     */
    @Test
    fun `a far right form that wins the pick is only offered`() {
        for (previous in listOf(null, "как")) {
            val result = ru.correct("быолбы", previous)
            assertNull("after $previous", result.autoCorrection)
            assertEquals("after $previous", Corrector.Kept.OFFERED, result.kept)
            assertEquals("after $previous", "было бы", result.suggestions.first().text)
        }
    }

    /**
     * It still counts as a reading the word put in must beat (#621 review): after "как", "вмкже" reads
     * best as "все же", two slips away, so the rare word "вмаже", one slip away but scored below it,
     * does not go in (it did while the right form was set aside).
     */
    @Test
    fun `a far right form ahead of a correction keeps the typed word`() {
        val result = ru.correct("вмкже", "как")
        assertNull(result.autoCorrection)
        assertEquals("все же", result.suggestions.first().text)
        assertTrue("${result.suggestions}", result.suggestions.any { it.text == "вмаже" })
    }

    @Test
    fun `a hyphen for a space is told from other misspellings`() {
        assertTrue(Corrector.isHyphenForSpace("все-же", "все же"))
        assertTrue(Corrector.isHyphenForSpace("потому-что", "потому что"))
        assertFalse(Corrector.isHyphenForSpace("вобщем", "в общем"))
        assertFalse(Corrector.isHyphenForSpace("что-нибуть", "что-нибудь"))
        assertFalse(Corrector.isHyphenForSpace("всё-же", "все же"))
        assertFalse(Corrector.isHyphenForSpace("что-бы", "чтобы"))
    }

    @Test
    fun `a word the user kept wins over the table`() {
        val c = TestData.corrector("ru")
        assertTrue(c.addUserWord("вобщем", WordSource.HAND))
        assertTrue(c.isKnown("вобщем"))
        val result = c.correct("вобщем")
        assertNull(result.autoCorrection)
        assertTrue(result.typedIsKnown)
        assertEquals("в общем", TestData.corrector("ru").correct("вобщем").autoCorrection)
        // Forgotten again: the table applies again.
        assertTrue(c.removeUserWord("вобщем"))
        assertEquals("в общем", c.correct("вобщем").autoCorrection)
    }

    /**
     * "еслиб" is no word of the dictionary: before #753 a fresh corrector put in "если" (the particle
     * lost), and only a learned word kept it as typed (why=known in the logs). Now its right form goes
     * in, with or without a capital; so do its neighbours. The words with "б" written as one stay.
     */
    @Test
    fun `a particle glued on is put apart (753)`() {
        assertFalse(TestData.lexicon("ru").contains("еслиб"))
        for (before in listOf(null, BigramModel.START, "и", "ну")) {
            val result = ru.correct("еслиб", before)
            assertFalse(result.typedIsKnown)
            assertEquals("$before еслиб", "если б", result.autoCorrection)
        }
        assertEquals("Если б", ru.correct("Еслиб", BigramModel.START).autoCorrection)
        assertEquals("Если б", ru.correct("Еслиб", "и").autoCorrection)
        // Each of the table's ten after a word: the two words go in, never the first alone ("когда" for "когдаб").
        for ((before, typed, right) in listOf(
            Triple("ну", "еслиб", "если б"), Triple("ну", "еслибы", "если бы"), Triple("и", "хотяб", "хотя б"),
            Triple("вот", "когдаб", "когда б"), Triple("а", "ктоб", "кто б"), Triple("и", "былоб", "было б"),
            Triple("и", "какбы", "как бы"), Triple("он", "вродебы", "вроде бы"), Triple("он", "будтобы", "будто бы"),
            Triple("и", "какбудто", "как будто"),
        )) {
            assertEquals("$before $typed", right, ru.correct(typed, before).autoCorrection)
        }
        for (word in listOf("чтоб", "чтобы", "кабы", "дабы", "либо")) assertNull(word, ru.correct(word, "и").autoCorrection)
    }

    /**
     * A misspelling learned only by use (typed often and left alone, or learned before the keyboard saved
     * where a word came from) is still put right; one the user marked to keep, added by hand or put back
     * after a fix stays theirs (#753).
     */
    @Test
    fun `a misspelling learned by use only is still put right`() {
        for (source in listOf(WordSource.TYPED, WordSource.UNKNOWN)) {
            val c = TestData.corrector("ru")
            assertTrue(c.addUserWord("еслиб", source))
            assertTrue(c.isKnown("еслиб"))
            assertEquals("$source", "если б", c.correct("еслиб", "и").autoCorrection)
            assertEquals("$source", "Если б", c.correct("Еслиб", BigramModel.START).autoCorrection)
            c.mayForget = { false }
            assertNull("$source, marked to keep", c.correct("еслиб", "и").autoCorrection)
        }
        for (source in listOf(WordSource.HAND, WordSource.UNDO, WordSource.EDITED, WordSource.PICKED)) {
            val c = TestData.corrector("ru")
            assertTrue(c.addUserWord("еслиб", source))
            assertNull("$source", c.correct("еслиб", "и").autoCorrection)
        }
    }

    /** Undoing the correction of a misspelling learned by use makes it the user's: it stays as typed from then on (#753). */
    @Test
    fun `after an undo a misspelling learned by use stays as typed`() {
        val c = TestData.corrector("ru")
        val learned = mutableListOf<Pair<String, WordSource>>()
        c.onWordLearned = { word, source, _ -> learned += word to source }
        assertTrue(c.addUserWord("еслиб", WordSource.TYPED))
        assertEquals("если б", c.correct("еслиб", "и").autoCorrection)
        assertTrue(c.addUserWord("еслиб", WordSource.UNDO, inUse = true))
        assertEquals(listOf("еслиб" to WordSource.TYPED, "еслиб" to WordSource.UNDO), learned)
        assertNull(c.correct("еслиб", "и").autoCorrection)
        // Once the user's, another insisting adds nothing.
        assertFalse(c.addUserWord("еслиб", WordSource.UNDO))
        // Its saved source says so, and a rebuilt corrector reads it as the user's (CorrectorRepository).
        val words = LearnedWords()
        assertTrue(words.add("еслиб", WordSource.TYPED, 1L))
        assertTrue(words.insist("еслиб", WordSource.UNDO, 2L))
        assertEquals(WordSource.UNDO, words.get("еслиб")?.source)
        assertFalse(words.insist("еслиб", WordSource.HAND, 2L))
        assertNull(restored(words).correct("еслиб", "и").autoCorrection)
    }

    /** The saved learned words, learned back as CorrectorRepository does: by use, earlier, kept, the user's own (#753). */
    @Test
    fun `a rebuilt corrector tells the misspellings learned by use from the user's own`() {
        for ((source, kept, fixed) in listOf(
            Triple(WordSource.TYPED, false, true), Triple(WordSource.UNKNOWN, false, true),
            Triple(WordSource.TYPED, true, false), Triple(WordSource.UNKNOWN, true, false),
            Triple(WordSource.UNDO, false, false), Triple(WordSource.HAND, false, false),
        )) {
            val words = LearnedWords()
            assertTrue(words.add("еслиб", source, 1L))
            if (kept) assertTrue(words.setKept("еслиб", true))
            val c = restored(words)
            c.mayForget = { w -> words.get(w)?.kept != true }
            assertEquals("$source kept=$kept", if (fixed) "если б" else null, c.correct("еслиб", "и").autoCorrection)
        }
    }

    /**
     * An old word of unknown source may have been the user's wish, from an undo made before sources were
     * saved: it is put right once, one undo makes it theirs, and so it stays after a restart (#753).
     */
    @Test
    fun `an old word of unknown source is put right once, then an undo makes it the user's for good`() {
        val store = LearnedWords()
        assertTrue(store.add("еслиб", WordSource.UNKNOWN, 1L))
        val c = restored(store)
        // As CorrectorRepository saves what the corrector learns.
        c.onWordLearned = { word, source, _ -> assertTrue(store.add(word, source, 2L) || store.insist(word, source, 2L)) }
        assertEquals("если б", c.correct("еслиб", "ну").autoCorrection)
        assertTrue(c.addUserWord("еслиб", WordSource.UNDO, inUse = true))
        assertEquals(WordSource.UNDO, store.get("еслиб")?.source)
        assertNull(c.correct("еслиб", "ну").autoCorrection)
        assertNull(restored(store).correct("еслиб", "ну").autoCorrection)
    }

    /**
     * A fix by hand teaches the personal model the right word, untrusted; that is no reason to hold back the
     * list's fix of a misspelling learned only by use: "сдесь" goes in as "здесь" after one to three hand
     * fixes as before them (#753 review).
     */
    @Test
    fun `fixing a misspelling learned by use by hand does not keep it as typed`() {
        for ((lang, before, typed, right) in listOf(listOf("ru", "я", "сдесь", "здесь"), listOf("en", "my", "adress", "address"))) {
            for (source in listOf(WordSource.TYPED, WordSource.UNKNOWN)) for (fixes in 1..3) {
                val c = TestData.corrector(lang)
                assertTrue(c.addUserWord(typed, source))
                c.personal = PersonalModel(lang).also { m -> repeat(fixes) { m.learnFix(typed, right) } }
                assertEquals("$typed $source, fixed by hand $fixes times", right, c.correct(typed, before).autoCorrection)
            }
        }
    }

    /** Insisting on a word as it is put in (an undo, a pick) counts that use and its date, as adding it does (#753 review). */
    @Test
    fun `insisting on a word in use counts the use`() {
        val words = LearnedWords()
        assertTrue(words.add("еслиб", WordSource.TYPED, 1L, count = 3))
        assertTrue(words.insist("еслиб", WordSource.UNDO, 5L, inUse = true))
        assertEquals(LearnedWord("еслиб", WordSource.UNDO, 4, 1L, 5L, asked = 5L), words.get("еслиб"))
        assertTrue(words.add("ктоб", WordSource.UNKNOWN, 1L, count = 2))
        assertTrue(words.insist("ктоб", WordSource.HAND, 6L))
        assertEquals(LearnedWord("ктоб", WordSource.HAND, 2, 1L, 1L, asked = 6L), words.get("ктоб"))
    }

    /** A corrector built from [words] as CorrectorRepository builds it. */
    private fun restored(words: LearnedWords): Corrector = TestData.corrector("ru").also { c ->
        words.list().forEach { c.addUserWord(it.word, com.github.dm17ryk.smartaikeyboard.ime.CorrectorRepository.restoredSource(it)) }
    }

    /**
     * Unknown words are judged as before: the letter model still learns from the whole word list
     * (the words it counted: the forms #246 generated are left out either way, [Lexicon.countedWords]).
     */
    @Test
    fun `the letter model is the one of the whole word list`() {
        val whole = CharModel.train(TestData.rawLexicon("ru").countedWords())
        val model = Languages.charModel(TestData.lexicon("ru"), TestData.misspellings("ru"))
        for (w in listOf("вобода", "задумаешь", "вобщем", "лабиринтов")) assertEquals(w, whole.logProb(w), model.logProb(w), 1e-9)
    }

    @Test
    fun `without a table nothing changes`() {
        val lexicon = TestData.rawLexicon("ru")
        val c = Languages.buildCorrector(LanguageRules.builtIn("ru"), lexicon, TestData.letterRows("ru"), TestData.shiftKey("ru"))
        assertTrue(c.isKnown("вобщем"))
        assertNull(c.correct("вобщем").autoCorrection)
    }

    // ------------------------------------------------------------ Hebrew (#984)

    /** "כלכך" reads as the prefix "כ" and the word "לכך": the table wins over the prefix rule. */
    @Test
    fun `a hebrew misspelling is put right although it reads as a prefix and a word`() {
        for ((typed, right) in listOf("כלכך" to "כל כך", "מישהוא" to "מישהו", "כושב" to "חושב", "החוצא" to "החוצה", "לעזעזל" to "לעזאזל")) {
            for (previous in listOf(null, BigramModel.START, "זה")) {
                val r = he.correct(typed, previous)
                assertEquals("$typed after $previous", right, r.autoCorrection)
                assertEquals(right, r.suggestions.first().text)
                assertFalse(typed, r.typedIsKnown)
            }
            assertFalse(typed, he.isKnown(typed))
        }
    }

    @Test
    fun `every line of the hebrew and the new russian table is put right after any word`() {
        for ((c, lang) in listOf(he to "he", ru to "ru")) {
            val table = TestData.misspellings(lang)
            for (wrong in table.words) for (previous in listOf(null, BigramModel.START)) {
                assertEquals("$lang $wrong after $previous", table.written(table.fixOf(wrong)!!), c.correct(wrong, previous).autoCorrection)
            }
        }
    }

    @Test
    fun `a prefix before a hebrew misspelling stays`() {
        for ((typed, right) in listOf(
            "שכלכך" to "שכל כך", "וכלכך" to "וכל כך", "ומישהוא" to "ומישהו", "שמישהוא" to "שמישהו", "כשמישהוא" to "כשמישהו",
            "ואכשיו" to "ועכשיו", "שאצתרך" to "שאצטרך", "בתלוויזיה" to "בטלוויזיה", "החטונה" to "החתונה", "לאותובוס" to "לאוטובוס",
        )) {
            assertEquals(typed, right, he.correct(typed).autoCorrection)
            assertFalse(typed, he.isKnown(typed))
        }
    }

    /** Real words that end like a line of the table or were left out of it, both spellings of a word, and names. */
    @Test
    fun `hebrew words, prefix forms and spelling variants stay as typed`() {
        for (word in listOf(
            "לכך", "וכך", "לטאות", "מבטאות", "וידאתי", "הולי", "הנחנו", "לעסות", "שליחה", "ערוכה", "מחקה", "דוקא", "דווקא", "היתה", "הייתה",
            "פטרון", "חנוקה", "השטנית", "סופסוף", "מעוד", "טומאס", "תומאס", "כשמישהו",
        )) {
            assertTrue(word, he.isKnown(word))
            assertNull(word, he.correct(word).autoCorrection)
        }
    }

    /**
     * The table takes no word from the dictionary but its own, and no form of a prefix and a word of the whole list but
     * those of the lines in [NEVER_WRITTEN], each with the reason its other reading is no Hebrew. A new line that
     * reads as a prefix and a word fails here until it is judged by hand.
     */
    @Test
    fun `no other hebrew word becomes unknown by the table`() {
        val lexicon = TestData.lexicon("he")
        val table = TestData.misspellings("he")
        val prefixes = LanguageRules.builtIn("he").wordPrefixes
        for (word in lexicon.words()) assertTrue(word, he.isKnown(word))
        val taken = HashMap<String, String>()
        // The prefix rule reads no word of one letter ([Corrector.isKnown]).
        for (word in lexicon.words().filter { it.length >= 2 }) for (prefix in prefixes) {
            val form = prefix + word
            if (he.isKnown(form)) continue
            val line = (listOf("") + prefixes).filter(form::startsWith).map { form.drop(it.length) }.firstOrNull { table.fixOf(it) != null }
            taken[line ?: "no line"] = "$prefix+$word"
        }
        assertEquals("lines that read as a prefix and a word: $taken", NEVER_WRITTEN, taken.keys.toSet())
    }

    /**
     * The same for a word with a common ending that the word list lacks (#1010): "בלוקך" (your block) is "בלוק" and "ך",
     * and the line "לוקך" made it "בלוקח". Each line of the table, bare and behind every prefix, is read as a prefix, a word of
     * the list and an ending; only the lines of [NEVER_WRITTEN_WITH_ENDING] may read so.
     */
    @Test
    fun `no hebrew word with an ending is a line of the table behind a prefix`() {
        val table = TestData.misspellings("he")
        val words = TestData.source("he").open(LanguageEntry.WORDS)!!.useLines { lines ->
            lines.takeWhile { !it.startsWith("#") }.map { it.substringBefore('\t') }.filter { it.length >= 3 && table.fixOf(it) == null }.toSet()
        }
        val finals = mapOf('כ' to 'ך', 'מ' to 'ם', 'נ' to 'ן', 'פ' to 'ף', 'צ' to 'ץ')
        val prefixes = listOf("") + LanguageRules.builtIn("he").wordPrefixes
        val read = HashMap<String, String>()
        for (line in table.words) for (before in prefixes) {
            val form = before + line
            for (ending in ENDINGS) for (prefix in prefixes) {
                if (!form.endsWith(ending) || !form.startsWith(prefix) || form.length - ending.length - prefix.length < 3) continue
                val stem = form.substring(prefix.length, form.length - ending.length)
                // The line must hold letters of the word, not only its ending.
                if (prefix.length + stem.length <= before.length) continue
                val word = listOf(stem, stem.dropLast(1) + (finals[stem.last()] ?: stem.last())).firstOrNull { it in words } ?: continue
                read[line] = "$form = $prefix+$word+$ending"
            }
        }
        assertEquals("lines that read as a word with an ending: $read", NEVER_WRITTEN_WITH_ENDING, read.keys.toSet())
        for (form in listOf("בלוקך", "שלוקך")) for (previous in listOf(null, BigramModel.START, "את")) {
            assertNull("$form after $previous", he.correct(form, previous).autoCorrection)
        }
    }

    /** "נוהבת" (meant "נוהגת") became "אוהבת" through the line "עוהבת", one key away (#1010). */
    @Test
    fun `a typo one key from a line of the table is put right as its own word`() {
        for (previous in listOf(null, BigramModel.START, "היא")) {
            assertEquals("after $previous", "נוהגת", he.correct("נוהבת", previous).autoCorrection)
            assertEquals("after $previous", "אוהבת", he.correct("עוהבת", previous).autoCorrection)
        }
    }

    /** Forms of a prefix and a word the list lacks, and forms with a second reading, found in the review of #990. */
    @Test
    fun `forms with another right reading are no lines of the table`() {
        val table = TestData.misspellings("he")
        for (form in listOf("שמאתי", "ושמאתי", "כשמאתי", "בטוך", "בתוח", "כבוצה", "בתעות", "העפילו", "והעפילו", "מתורפת", "לאחול", "להצתער")) {
            for (prefix in listOf("") + LanguageRules.builtIn("he").wordPrefixes) {
                if (form.startsWith(prefix)) assertNull(form, table.fixOf(form.drop(prefix.length)))
            }
        }
        for (form in listOf("שמאתי", "ושמאתי", "כשמאתי")) {
            assertTrue(form, he.isKnown(form))
            for (previous in listOf(null, "השיר")) assertNull("$form after $previous", he.correct(form, previous).autoCorrection)
        }
    }

    @Test
    fun `a hebrew misspelling the user kept stays, with a prefix too`() {
        val c = TestData.corrector("he")
        assertTrue(c.addUserWord("כלכך", WordSource.UNDO))
        assertNull(c.correct("כלכך").autoCorrection)
        assertNull(c.correct("שכלכך").autoCorrection)
        assertTrue(c.isKnown("כלכך"))
        assertEquals("מישהו", c.correct("מישהוא").autoCorrection)
        assertTrue(c.removeUserWord("כלכך"))
        assertEquals("כל כך", c.correct("כלכך").autoCorrection)
    }

    /** "שכלכך" above also reads as "שכ" and "לכך": these are kept by the kept word alone. */
    @Test
    fun `a kept hebrew misspelling is kept behind a prefix that makes no other word`() {
        for ((kept, forms) in listOf("אכשיו" to listOf("ואכשיו", "שאכשיו"), "עוהב" to listOf("שעוהב", "ועוהב"), "תלפון" to listOf("התלפון", "בתלפון"))) {
            val c = TestData.corrector("he")
            for (form in forms) assertNotNull(form, c.correct(form).autoCorrection)
            assertTrue(c.addUserWord(kept, WordSource.UNDO))
            for (form in forms) {
                assertTrue(form, c.isKnown(form))
                for (previous in listOf(null, BigramModel.START, "זה")) assertNull("$form after $previous", c.correct(form, previous).autoCorrection)
            }
            assertTrue(c.removeUserWord(kept))
            for (form in forms) assertNotNull(form, c.correct(form).autoCorrection)
        }
    }

    /** A form with its own line in the table was put right whatever the user kept (#1010). */
    @Test
    fun `a kept hebrew misspelling is kept behind a prefix that has a line of its own`() {
        val table = TestData.misspellings("he")
        for ((kept, forms) in listOf(
            "מישהוא" to listOf("שמישהוא", "למישהוא"), "אכשיו" to listOf("מאכשיו"), "אזאזל" to listOf("לאזאזל"),
            "אכרונה" to listOf("לאכרונה"), "הסטכל" to listOf("להסטכל"), "התאצבן" to listOf("להתאצבן"),
        )) {
            val c = TestData.corrector("he")
            for (form in forms) {
                assertNotNull("$form has no line", table.fixOf(form))
                assertEquals(form, table.fixOf(form), c.correct(form).autoCorrection)
            }
            assertTrue(c.addUserWord(kept, WordSource.UNDO))
            for (form in forms) {
                assertTrue(form, c.isKnown(form))
                for (previous in listOf(null, BigramModel.START, "זה")) assertNull("$form after $previous", c.correct(form, previous).autoCorrection)
            }
            assertTrue(c.removeUserWord(kept))
            for (form in forms) assertEquals(form, table.fixOf(form), c.correct(form).autoCorrection)
        }
    }

    private companion object {
        /** Endings of Hebrew nouns and verbs, tried after every word of the list (#1010). */
        val ENDINGS = listOf("ך", "י", "ו", "ה", "ת", "ם", "ן", "נו", "כם", "ים", "ות")

        /**
         * Lines that read as a word with an ending, in a form nobody writes, read by hand (#1010): the word takes no such ending
         * ("פאם" + "ים", "השטן" + "ות"), or the split cuts another word ("שמעתי" + "ים", "מה" + "שלום" + "ך" without its space).
         */
        val NEVER_WRITTEN_WITH_ENDING = setOf(
            "כלכך", "מגוכך", "כלמיני", "מהשלומך", "מהשלומכם", "בעמת", "כושבת", "כושבים", "באזרת", "לכחת", "לוכחת", "לפאמים", "כודם", "מטוקה",
            "אמיטית", "מוכדם", "ברסינות", "מטחת", "מעתיים", "שוקולת", "להטחתן", "להשטנות",
            // #1236: the verb "הבנתי" takes no "ים".
            "בנתיים",
        )

        /**
         * Lines whose other reading, a prefix and a word of the list, nobody writes: "ו" (and) comes before every other
         * prefix, never after one ("כ" + "ושב"); "כ" stands before no "ל" ("כ" + "לכך"), "ב" before no "כ" ("ב" + "כיצור")
         * and before no verb ("ב" + "אמצא", I will find); and "מה" + "שלומך" is the right form itself without its space.
         */
        val NEVER_WRITTEN = setOf(
            "כלכך", "כלמיני", "באמצא", "מהשלומך", "מהשלומכם", "כושב", "כושבת", "כושבים", "לוכח", "כודם", "כולנוע", "בכיצור", "מואדון",
        )
    }

    // ------------------------------------------------------------ words with no right form (#1052)

    /** "анкэье" is "больше" garbled in the subtitles, "хбюмнбмю" is "ивановна". */
    @Test
    fun `garbled words are no known words and real words like them stay`() {
        val garbled = TestData.misspellings("ru").noWords
        assertTrue("${garbled.size}", garbled.size in 900..1100)
        assertTrue(garbled.containsAll(listOf("анкэье", "хбюмнбмю", "йюй", "ёмили")))
        assertEquals(emptyList<String>(), garbled.filter { ru.isKnown(it) })
        for (word in listOf("декс", "кхан", "люлю", "мерс", "вепр")) assertTrue(word, ru.isKnown(word))
    }

    /** The subtitles have words without their last letter ("спасиб" 174 times): as words of the dictionary they stayed as typed. */
    @Test
    fun `a word cut before its last letter is no known word and gets the letter back (#110)`() {
        for ((typed, right) in listOf("вернулс" to "вернулся", "спасиб" to "спасибо", "здес" to "здесь", "чере" to "через")) {
            assertFalse(typed, ru.isKnown(typed))
            for (previous in listOf(null, BigramModel.START, "мне")) assertEquals("$typed after $previous", right, ru.correct(typed, previous).autoCorrection)
        }
        // More than one letter may be lost: the word before tells, and without one the forms are offered.
        assertEquals("земля", ru.correct("земл", BigramModel.START).autoCorrection)
        assertEquals("жизнь", ru.correct("жизн", "всю").autoCorrection)
        val forms = ru.correct("земл", "на")
        assertNull(forms.autoCorrection)
        assertEquals(setOf("земле", "землю"), forms.suggestions.take(2).map { it.text }.toSet())
        // Names and words of other kinds that look cut stay.
        for (word in listOf("верн", "найт", "гото", "парти")) assertTrue(word, ru.isKnown(word))
    }

    @Test
    fun `a garbled word is never offered`() {
        val garbled = TestData.misspellings("ru").noWords
        val offered = garbled.flatMap { listOf(it, it.dropLast(1), it + it.last()) }.distinct().filter { it.length > 1 }.flatMap { typed ->
            val result = ru.correct(typed)
            (result.suggestions.map { it.text } + listOfNotNull(result.autoCorrection)).map { it.lowercase() }
                .filter { it in garbled && it != typed }.map { "$typed: $it" }
        }
        assertEquals(emptyList<String>(), offered)
    }

    /** Without them the scores of other rare words move ("ое" after "мы" became "он"): each still teaches the letter model. */
    @Test
    fun `the garbled words still teach the letter model`() {
        val table = TestData.misspellings("ru")
        assertEquals(emptySet<String>(), table.noWords - TestData.lexicon("ru").leftOut)
        val whole = CharModel.train(TestData.rawLexicon("ru").countedWords())
        val model = Languages.charModel(TestData.lexicon("ru"), table)
        for (word in listOf("анкэье", "ое", "эдмондс", "больше")) assertEquals(word, whole.logProb(word), model.logProb(word), 1e-9)
    }

    @Test
    fun `a garbled word the user taught the keyboard stays theirs`() {
        for (source in WordSource.entries) {
            val c = TestData.corrector("ru")
            assertTrue("$source", c.addUserWord("анкэье", source))
            assertTrue("$source", c.isKnown("анкэье"))
            assertNull("$source", c.correct("анкэье").autoCorrection)
            assertTrue("$source", c.correct("анкэь").suggestions.any { it.text == "анкэье" })
            assertEquals("$source", listOf("анкэье"), c.learnedWords())
        }
    }
}
