package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The spelling channel (#497): letters a language's writers put for others by their sound
 * ([SpellingSlips], assets/spelling), next to the keyboard's distances. "дезайнер" for "дизайнер"
 * cost as much as a far slip of the finger, so it was never put right.
 *
 * The correctors here have no misspellings table: what puts a word right is the spelling channel,
 * not a reviewed table entry ("дезайнер", "seperate" and "independant" are in the tables too).
 */
class SpellingSlipTest {

    private val ru = TestData.corrector("ru", misspellings = Misspellings.EMPTY)
    private val en = TestData.corrector("en", misspellings = Misspellings.EMPTY)

    /** The same, without the spelling channel: as before #497. */
    private val ruKeysOnly = TestData.corrector("ru", misspellings = Misspellings.EMPTY, slips = SpellingSlips.EMPTY)
    private val enKeysOnly = TestData.corrector("en", misspellings = Misspellings.EMPTY, slips = SpellingSlips.EMPTY)

    /** Russian as before #705: the soft and hard sign at the spelling channel's 0.8, nothing for the keys. */
    private val ruMaster = TestData.corrector(
        "ru", misspellings = Misspellings.EMPTY,
        slips = SpellingSlips.load("и\tе\t0.9\nа\tо\t0.9\nе\tи\t1.0\nо\tа\t1.0\nь\tъ\t0.8\nъ\tь\t0.8\n".reader().buffered()),
    )

    // ------------------------------------------------------------ the data

    @Test
    fun `a slips file loads its lines and skips comments and broken lines`() {
        val slips = SpellingSlips.load(
            """
            # a comment
            е	и	1.3
            И	Е	1.5   # case does not matter
            о	а
            оо	а	1.0
            а	о	nope
            ь	ь	1.0
            ъ	ь	0
            ь	ъ	9.0
            1	2	1.0
            """.trimIndent().reader().buffered(),
        )
        assertEquals(2, slips.size)
        assertEquals(1.3, slips.cost(meant = 'и', typed = 'е')!!, 1e-9)
        assertEquals(1.5, slips.cost(meant = 'е', typed = 'и')!!, 1e-9)
        assertNull("one direction is not the other", slips.cost(meant = 'о', typed = 'а'))
        assertEquals(listOf('и' to 1.3), slips.meantFor('е'))
        assertTrue(slips.meantFor('ю').isEmpty())
        assertTrue(SpellingSlips.EMPTY.isEmpty)
    }

    @Test
    fun `a slip marked keys is one the keys take too, and a dash is a letter left out`() {
        val slips = SpellingSlips.load(
            """
            ь	ъ	0.3	keys
            -	ъ	0.6	keys
            ъ	ь	0.8
            -	ь	0.7
            е	и	1.0	nope
            -	-	1.0	keys
            """.trimIndent().reader().buffered(),
        )
        assertEquals(2, slips.size)
        assertEquals(0.3, slips.cost(meant = 'ъ', typed = 'ь')!!, 1e-9)
        assertEquals(0.6, slips.leftOutCost('ъ')!!, 1e-9)
        assertEquals(0.7, slips.leftOutCost('ь')!!, 1e-9)
        assertNull("a fourth field other than keys", slips.cost(meant = 'и', typed = 'е'))
        assertTrue("a dash is never a typed letter", slips.meantFor('-').isEmpty())
        val keys = slips.forKeys
        assertEquals(0.3, keys.cost(meant = 'ъ', typed = 'ь')!!, 1e-9)
        assertEquals(0.6, keys.leftOutCost('ъ')!!, 1e-9)
        assertNull(keys.cost(meant = 'ь', typed = 'ъ'))
        assertNull(keys.leftOutCost('ь'))
        assertTrue(SpellingSlips.EMPTY.forKeys.isEmpty)
        assertTrue(TestData.spellingSlips("en").forKeys.isEmpty)
    }

    @Test
    fun `a slip after one letter is made only there (#906)`() {
        val slips = SpellingSlips.load(
            """
            ци	цы	0.3	keys
            Жы	жи	0.4
            жи	цы	0.3
            ши	шы
            """.trimIndent().reader().buffered(),
        )
        assertFalse(slips.isEmpty)
        assertEquals(0.3, slips.cost(meant = 'ы', typed = 'и', before = 'ц')!!, 1e-9)
        assertNull(slips.cost(meant = 'ы', typed = 'и', before = 'т'))
        assertNull(slips.cost(meant = 'ы', typed = 'и'))
        assertNull("one direction is not the other", slips.cost(meant = 'и', typed = 'ы', before = 'ц'))
        assertEquals(listOf('и' to 0.4), slips.meantFor('ы', 'ж'))
        assertTrue(slips.meantFor('ы', 'ц').isEmpty())
        // Both fields begin with the same letter, and the line has a cost.
        assertNull(slips.cost(meant = 'ы', typed = 'и', before = 'ж'))
        assertNull(slips.cost(meant = 'ы', typed = 'и', before = 'ш'))
        assertEquals(0.3, slips.forKeys.cost(meant = 'ы', typed = 'и', before = 'ц')!!, 1e-9)
        assertNull(slips.forKeys.cost(meant = 'и', typed = 'ы', before = 'ж'))
    }

    @Test
    fun `и and ы are mixed up after ц, ж and ш (#906)`() {
        for (previous in listOf(null, BigramModel.START, "и")) {
            for ((typed, right) in listOf(
                "улици" to "улицы", "огурци" to "огурцы", "жызнь" to "жизнь", "машына" to "машина",
                "цырк" to "цирк", "ошыбка" to "ошибка",
            )) {
                val r = ru.correct(typed, previous)
                assertEquals("$previous $typed: $r", right, r.autoCorrection)
            }
            for (word in listOf("цифра", "цитата", "акции", "цыган", "цыпленок", "жить", "шина")) {
                assertNull("$previous $word", ru.correct(word, previous).autoCorrection)
            }
        }
        assertEquals("Жизнь", ru.correct("Жызнь", BigramModel.START).autoCorrection)
    }

    @Test
    fun `и for ы at the end is not a word and a glued и, whatever the word before (#1019)`() {
        for (previous in listOf(null, BigramModel.START, "и", "на", "для", "из")) {
            assertEquals("$previous", "птицы", ru.correct("птици", previous).autoCorrection)
        }
        for (previous in listOf(null, "и", "на", "для", "в")) assertEquals("$previous", "месяцы", ru.correct("месяци", previous).autoCorrection)
        // No word in "-ы" there, so the space was lost.
        for (previous in listOf(null, "и", "на")) assertEquals("$previous", "американец и", ru.correct("американеци", previous).autoCorrection)
    }

    @Test
    fun `я and ю after ч and щ are а and у (#1025)`() {
        for (previous in listOf(null, BigramModel.START, "и")) {
            for ((typed, right) in listOf(
                "чясто" to "часто", "чюдо" to "чудо", "щюка" to "щука", "ищю" to "ищу", "встречя" to "встреча",
                "тысячя" to "тысяча", "хочю" to "хочу", "площядь" to "площадь", "чювство" to "чувство",
            )) {
                val r = ru.correct(typed, previous)
                assertEquals("$previous $typed: $r", right, r.autoCorrection)
            }
        }
        assertEquals("Часто", ru.correct("Чясто", BigramModel.START).autoCorrection)
    }

    @Test
    fun `two keys swapped after ч and щ are read by the keys (#1025)`() {
        for (previous in listOf(null, "на")) {
            for ((typed, right) in listOf("чюь" to "чью", "ничюь" to "ничью", "тысячюь" to "тысячью")) {
                val r = ru.correct(typed, previous)
                assertEquals("$previous $typed: $r", right, r.autoCorrection)
            }
        }
    }

    @Test
    fun `names and foreign words with я or ю after ч, щ, ж and ш stay (#1025)`() {
        for (previous in listOf(null, BigramModel.START, "и", "на")) {
            for (word in listOf("Чюмина", "Чюрлёнис", "Шымкент", "жюри", "брошюра", "парашют", "амбушюр")) {
                val r = ru.correct(word, previous)
                assertNull("$previous $word: $r", r.autoCorrection)
            }
        }
    }

    @Test
    fun `the bundled slips load, are letters of their language, and hebrew has none`() {
        for (lang in listOf("en", "ru")) {
            val slips = TestData.spellingSlips(lang)
            assertTrue(lang, slips.size >= 4)
            // A letter may sit behind a long press (Russian ъ), but the dictionary has words with it.
            val letters = TestData.lexicon(lang).words().flatMapTo(HashSet()) { it.toList() }
            for (typed in letters) for ((meant, cost) in slips.meantFor(typed)) {
                assertTrue("$lang $typed for $meant", meant in letters)
                assertTrue("$lang $typed for $meant costs $cost", cost > 0.0 && cost < Corrector.Config().farSubCost)
            }
            var listed = 0
            for (typed in letters) listed += slips.meantFor(typed).size
            assertEquals("$lang: every slip is of the language's letters", slips.size, listed)
        }
        // א/ע and the like make real words of each other ("אם", "עם"): Hebrew has no slips yet.
        assertTrue(TestData.spellingSlips("he").isEmpty)
    }

    // ------------------------------------------------------------ the issue

    @Test
    fun `an unstressed vowel written by its sound is put right (the issue)`() {
        assertNull("as before #497", ruKeysOnly.correct("дезайнер").autoCorrection)
        assertEquals("дизайнер", ru.correct("дезайнер").autoCorrection)
        assertEquals("Дизайнер", ru.correct("Дезайнер", BigramModel.START).autoCorrection)
        assertEquals("дизайнер", ru.correct("дезайнер", "хороший").autoCorrection)
        // A clean tap in the middle of е: no slip of the finger, but a slip of spelling still.
        val clean = List("дезайнер".length) { Touch(0f, 0f) }
        assertEquals("дизайнер", ru.correct("дезайнер", BigramModel.START, clean).autoCorrection)
    }

    @Test
    fun `a word one spelling slip away costs the slip, not the keys' distance`() {
        val r = ru.correct("дезайнер")
        val word = r.suggestions.first()
        assertEquals(r.suggestions.toString(), "дизайнер", word.text)
        assertEquals(TestData.spellingSlips("ru").cost(meant = 'и', typed = 'е')!!, word.cost, 1e-9)
        // By the keys alone it cost the far key's cap.
        val before = ruKeysOnly.correct("дезайнер").suggestions.first { it.text == "дизайнер" }
        assertEquals(Corrector.Config().farSubCost, before.cost, 1e-9)
    }

    @Test
    fun `other russian spelling slips are put right`() {
        for ((typed, meant) in listOf("спосибо" to "спасибо", "каторый" to "который", "извени" to "извини")) {
            assertEquals(typed, meant, ru.correct(typed).autoCorrection)
            assertEquals(typed, meant, ru.correct(typed, BigramModel.START).autoCorrection?.lowercase())
        }
    }

    @Test
    fun `english spelling slips are put right`() {
        for ((typed, meant) in listOf(
            "seperate" to "separate",
            "independant" to "independent",
            "existance" to "existence",
            "definetly" to "definitely",
        )) {
            assertTrue("$typed is a known word", !en.isKnown(typed))
            assertEquals(typed, meant, en.correct(typed).autoCorrection)
            assertEquals(typed, meant, en.correct(typed, BigramModel.START).autoCorrection?.lowercase())
        }
    }

    /**
     * "ъ" sits behind a long press of "ь", and many writers never type it (#705): "сье-" for "съе-"
     * cost a far slip, so a word with "т", the key next to "ь", won. The keys' search takes "ь" for
     * "ъ" and "ъ" left out as cheap slips, so they hold with one more slip of the finger too.
     */
    @Test
    fun `ь typed for ъ is put right, alone and with one more near slip (#705)`() {
        val cases = listOf(
            "сьел" to "съел", "обьявление" to "объявление", "подьезд" to "подъезд", "сьезд" to "съезд",
            // One more slip of the finger: н for е, д for л, щ for з, л for д.
            "сьнл" to "съел", "обьявдение" to "объявление", "подьещд" to "подъезд", "сьезл" to "съезд",
            "сьездила" to "съездила", "сьедобный" to "съедобный", "изьян" to "изъян", "разьяснить" to "разъяснить",
        )
        for ((typed, meant) in cases) {
            assertEquals(typed, meant, ru.correct(typed).autoCorrection)
            assertEquals(typed, meant, ru.correct(typed, BigramModel.START).autoCorrection?.lowercase())
        }
        // By the keys alone the first four were kept or lost to a word a key away.
        for (typed in listOf("подьезд", "сьезд", "сьездила", "изьян")) {
            assertTrue(typed, ruKeysOnly.correct(typed).autoCorrection != ru.correct(typed).autoCorrection)
        }
    }

    @Test
    fun `ъ left out is put right (#705)`() {
        for ((typed, meant) in listOf("обявление" to "объявление", "обяснить" to "объяснить", "сезд" to "съезд", "отезд" to "отъезд")) {
            assertEquals(typed, meant, ru.correct(typed).autoCorrection)
            assertEquals(typed, meant, ru.correct(typed, BigramModel.START).autoCorrection?.lowercase())
            // The keys' search takes the cheap letter left out: the word costs it, not a press missed.
            val cost = ru.correct(typed).suggestions.first { it.text == meant }.cost
            val before = ruKeysOnly.correct(typed).suggestions.first { it.text == meant }.cost
            assertEquals(typed, TestData.spellingSlips("ru").leftOutCost('ъ')!!, cost, 1e-9)
            assertTrue("$typed: $cost against $before", cost < before)
        }
        // By the keys alone "изян" was kept, or lost to "из ян", after a word and at a sentence start.
        for (previous in listOf(BigramModel.START, "на")) {
            assertEquals("изян after $previous", "изъян", ru.correct("изян", previous).autoCorrection?.lowercase())
            assertTrue("изян after $previous", ruKeysOnly.correct("изян", previous).autoCorrection?.lowercase() != "изъян")
        }
        // "подезд" stays as typed, with "подъезд" first on the strip; by the keys alone it was "поезд".
        val r = ru.correct("подезд")
        assertNull(r.autoCorrection)
        assertEquals(r.suggestions.toString(), "подъезд", r.suggestions.first().text)
        assertEquals("поезд", ruKeysOnly.correct("подезд").autoCorrection)
    }

    /** The cheap slips of the keys' search, where they meet other slips, letter cases and short words (#705). */
    @Test
    fun `ь for ъ with other slips, in capitals and with both signs (#705)`() {
        // Two slips in one word: ь for ъ and a key missed or a neighbour hit.
        assertEquals("съедобный", ru.correct("сьедобнй").autoCorrection)
        assertEquals("подъезд", ru.correct("подьехд").autoCorrection)
        // Both signs in one word.
        assertEquals("съешь", ru.correct("сьешь").autoCorrection)
        assertEquals("объясниться", ru.correct("обьясниться").autoCorrection)
        // ъ typed for ь (a long press on purpose) is the spelling channel's, at its own cost.
        for (previous in listOf(null, BigramModel.START, "на")) {
            assertEquals("пъеса after $previous", "пьеса", ru.correct("пъеса", previous).autoCorrection?.lowercase())
        }
        // All in capitals: offered first, in capitals, never put in (as any word in capitals).
        for ((typed, meant) in listOf("СЬЕЛ" to "СЪЕЛ", "ПОДЬЕЗД" to "ПОДЪЕЗД")) {
            for (previous in listOf(null, BigramModel.START)) {
                val r = ru.correct(typed, previous)
                assertNull("$typed after $previous", r.autoCorrection)
                assertEquals("$typed after $previous", meant, r.suggestions.first().text)
            }
        }
        // Short known words: read as before #705.
        for (w in listOf("сь", "бь", "ъ", "ь")) {
            for (previous in listOf(null, BigramModel.START, "на")) {
                assertEquals("$w after $previous", ruMaster.correct(w, previous).autoCorrection, ru.correct(w, previous).autoCorrection)
            }
        }
    }

    /**
     * An unknown word with "ь" that is no "ъ" word ends as it did before #705 ([ruMaster]): slang
     * ("сорьян", "ньюсы"), a rare form, the river "Обь" (the word list has the junk "объ", now a
     * cheap reading, but only offered), and unknown words of two letters.
     */
    @Test
    fun `an unknown word with ь that is no ъ word ends as before (#705)`() {
        val words = listOf(
            "обь", "Обь", "сорьян", "ньюсы", "ньюфаг", "пьянющий", "компьюторный",
            "ьа", "оь", "ъа", "аь", "ыь", "ьщ", "уь", "еь",
        )
        for (w in words) {
            assertTrue(w, !ru.isKnown(w))
            for (previous in listOf(null, BigramModel.START, "на", "в")) {
                val r = ru.correct(w, previous)
                assertEquals("$w after $previous", ruMaster.correct(w, previous).autoCorrection, r.autoCorrection)
                assertTrue("$w after $previous: ${r.autoCorrection}", r.autoCorrection?.contains('ъ', ignoreCase = true) != true)
            }
        }
        for (w in listOf("обь", "Обь", "сорьян", "ньюсы", "ньюфаг", "пьянющий")) assertNull(w, ru.correct(w, "на").autoCorrection)
    }

    /** "ъ" left out after a word: the word one slip away is put in, not kept for a form two slips away (#705). */
    @Test
    fun `ъ left out after a word is put right, as before (#705)`() {
        for (previous in listOf("на", "в")) {
            assertEquals("сезд after $previous", "съезд", ruMaster.correct("сезд", previous).autoCorrection)
            assertEquals("сезд after $previous", "съезд", ru.correct("сезд", previous).autoCorrection)
        }
    }

    /**
     * The longer-form rule acts only where a slip the keys take made the word one slip away
     * ([Corrector.byKeySlip]): "ъ" left out or "ь" for "ъ"; not the same cost, a slip elsewhere, a
     * word typed with its own "ь" or "ъ", nor any word without the keys slips (#705).
     */
    @Test
    fun `only a slip the keys take opens the longer-form rule (#705)`() {
        for ((typed, word) in listOf("сезд" to "съезд", "сьезд" to "съезд", "обявление" to "объявление", "изьян" to "изъян")) {
            assertTrue("$typed -> $word", ru.byKeySlip(typed, word))
            assertFalse("$typed -> $word without the keys slips", ruMaster.byKeySlip(typed, word))
        }
        for ((typed, word) in listOf(
            "стол" to "стол", "подъезт" to "подъезд", "пьесв" to "пьеса", "семьч" to "семья", "подезд" to "поезд",
            "домк" to "дома", "сьел" to "сел",
        )) assertFalse("$typed -> $word", ru.byKeySlip(typed, word))
        for ((typed, word) in listOf("carz" to "cars", "walkd" to "walked", "teh" to "the")) assertFalse("$typed -> $word", en.byKeySlip(typed, word))
    }

    /**
     * Outside the slips the keys take, a word's form with one letter more at the end (an English
     * "-s" or "-ed", a Russian case ending, a Hebrew suffix) still counts against the word one slip
     * away, and a word of three letters ends the same: as on master (#705).
     */
    @Test
    fun `a longer form outside ъ still counts, as before (#705)`() {
        val he = TestData.corrector("he", misspellings = Misspellings.EMPTY)
        val cases = listOf(
            Triple(en, "carz", null) to null, Triple(en, "carz", BigramModel.START) to "cars", Triple(en, "carz", "the") to "car",
            Triple(en, "walkd", null) to null, Triple(en, "walkd", "two") to "walks", Triple(en, "walkd", "i") to "walked",
            Triple(en, "helpd", null) to null, Triple(en, "helpd", "the") to "help", Triple(en, "helpd", "i") to "helped",
            Triple(en, "cra", null) to null, Triple(en, "cra", "the") to "car", Triple(en, "dgo", null) to "dog",
            Triple(ru, "книгк", null) to "книгу", Triple(ru, "книгк", "на") to null, Triple(ru, "книгк", "в") to "книге",
            Triple(ru, "домк", null) to null, Triple(ru, "домк", "в") to "доме", Triple(ru, "домк", "у") to "дома",
            Triple(ru, "котк", null) to null, Triple(ru, "котк", "у") to "кота", Triple(ru, "котк", "мой") to "кот",
            Triple(he, "ילג", null) to "ילד", Triple(he, "כלג", null) to null, Triple(he, "דבד", null) to "דבר",
            Triple(he, "ספרימ", null) to "ספרים", Triple(he, "ספרימ", "את") to "הספרים", Triple(he, "ילדימ", "את") to "הילדים",
        )
        for ((input, expected) in cases) {
            val (c, w, previous) = input
            assertEquals("$w after $previous", expected, c.correct(w, previous).autoCorrection)
            if (c === ru) assertEquals("$w after $previous", ruMaster.correct(w, previous).autoCorrection, ru.correct(w, previous).autoCorrection)
        }
    }

    /** A dictionary word is searched by the keys alone: "сел" never nears "съел", "пьеса" stays. */
    @Test
    fun `a dictionary word with ь, or one ъ away from another, stays as before (#705)`() {
        for (w in listOf("сел", "сели", "сесть", "пьеса", "семья", "статья", "вьюга", "бьет", "пьет", "друзья", "подъезд", "съел")) {
            assertTrue(w, ru.isKnown(w))
            for (previous in listOf(null, BigramModel.START, "я")) {
                assertEquals("$w after $previous", ruKeysOnly.correct(w, previous).autoCorrection, ru.correct(w, previous).autoCorrection)
            }
        }
    }

    // ------------------------------------------------------------ harm

    /** A real word a vowel away from another is meant as typed: context alone may change it, as before. */
    @Test
    fun `a dictionary word a spelling slip from another stays as typed`() {
        val cases = listOf(
            ru to listOf("мера", "мира", "село", "сила", "лесной", "тело", "пила", "пела", "рад", "род", "сало"),
            en to listOf("better", "bitter", "sell", "sill", "bed", "bad", "letter", "litter", "pen", "pin", "lend", "land"),
        )
        for ((c, words) in cases) {
            val keysOnly = if (c === ru) ruKeysOnly else enKeysOnly
            for (w in words) {
                assertTrue(w, c.isKnown(w))
                for (previous in listOf(null, BigramModel.START)) {
                    assertEquals("$w after $previous", keysOnly.correct(w, previous).autoCorrection, c.correct(w, previous).autoCorrection)
                }
            }
        }
    }

    /** A capitalised word inside a sentence may be a name: offered, never put in by a spelling slip. */
    @Test
    fun `a likely name stays as typed`() {
        val r = ru.correct("Дезайнер", "наш")
        assertNull(r.autoCorrection)
        assertEquals(r.suggestions.toString(), "Дизайнер", r.suggestions.first().text)
        assertNull(en.correct("Seperate", "the").autoCorrection)
    }

    @Test
    fun `a word the user kept stays`() {
        val c = TestData.corrector("ru", misspellings = Misspellings.EMPTY)
        assertTrue(c.addUserWord("дезайнер"))
        assertNull(c.correct("дезайнер").autoCorrection)
    }

    @Test
    fun `a never suggest word is not put in`() {
        val c = TestData.corrector("ru", misspellings = Misspellings.EMPTY)
        c.blocked = BlockedWords.of(listOf("дизайнер"))
        val r = c.correct("дезайнер")
        assertTrue(r.autoCorrection != "дизайнер")
        assertTrue(r.suggestions.none { it.text == "дизайнер" })
    }

    @Test
    fun `a latin word after another script is only offered`() {
        val r = en.correct("seperate", "про")
        assertNull(r.autoCorrection)
        assertNotNull(r.suggestions.firstOrNull { it.text == "separate" })
    }

    @Test
    fun `a gentle setting keeps a slip that only just leads`() {
        val c = TestData.corrector("ru", misspellings = Misspellings.EMPTY)
        c.strength = -20.0
        assertNull(c.correct("дезайнер").autoCorrection)
        assertEquals("дизайнер", c.correct("дезайнер").suggestions.first().text)
    }

    /** "ключивые" and "дезайн" read like words, so they stayed though nothing else is near (#1122). */
    @Test
    fun `an unknown word with one vowel by its sound in the stem is put right (#1122)`() {
        for (c in listOf(ru, TestData.corrector("ru"))) {
            for ((typed, meant) in listOf("дезайн" to "дизайн", "ключивые" to "ключевые")) {
                for (before in listOf(null, BigramModel.START, "в", "и", "это")) {
                    assertEquals("$typed after $before", meant, c.correct(typed, before).autoCorrection)
                }
            }
        }
    }

    /** A name, a form of another word, a slip in the ending and a gentle setting: as before. */
    @Test
    fun `a sound-alike word that is not clear stays as typed (#1122)`() {
        assertNull("a capital may be a name", ru.correct("Ключивые", "и").autoCorrection)
        for (word in listOf("перифразировать", "интраверт", "парезы", "придонное", "гарная")) for (before in listOf(null, BigramModel.START, "и")) {
            assertNull("a real word: $word after $before", ru.correct(word, before).autoCorrection)
        }
        for ((form, before) in listOf("встретившейся" to "марины", "пересекающееся" to null)) {
            assertFalse("$form: the dictionary knows it now, take another form it lacks", ru.isKnown(form))
            assertNull("another form of the word", ru.correct(form, before).autoCorrection)
        }
        val gentle = TestData.corrector("ru", misspellings = Misspellings.EMPTY)
        gentle.strength = -1.0
        assertNull("fewer corrections", gentle.correct("ключивые", "в").autoCorrection)
        assertEquals("ключевые", gentle.correct("ключивые", "в").suggestions.first().text)
    }

    /** A language without slips (Hebrew) corrects exactly as before. */
    @Test
    fun `without slips nothing changes`() {
        val he = TestData.corrector("he")
        val heKeysOnly = TestData.corrector("he", slips = SpellingSlips.EMPTY)
        for (w in listOf("עם", "אם", "עוהב", "אוהב", "שלומ", "תודה")) {
            assertEquals(w, heKeysOnly.correct(w), he.correct(w))
        }
    }
}
