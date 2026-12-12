package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.settings.AutocorrectStrength
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CorrectorTest {

    private val en = TestData.corrector("en")
    private val ru = TestData.corrector("ru")
    private val he = TestData.corrector("he")

    // ------------------------------------------------------------ geometry

    @Test
    fun `neighbour keys are closer than distant keys`() {
        val g = TestData.geometry("en")
        assertEquals(1.0, g.distance('q', 'w')!!, 0.01)
        assertTrue(g.distance('q', 'p')!! > 8)
        assertTrue(g.spaceDistance('b')!! < g.spaceDistance('q')!!)
    }

    // ------------------------------------------------------------ single-word corrections

    @Test
    fun `neighbour-key typos are auto-corrected`() {
        assertEquals("hello", en.correct("hrllo").autoCorrection)
        assertEquals("привет", ru.correct("привкт").autoCorrection)
    }

    @Test
    fun `missing, doubled and swapped letters are auto-corrected`() {
        assertEquals("the", en.correct("teh").autoCorrection)
        assertEquals("пожалуйста", ru.correct("пожлуйста").autoCorrection)
        assertEquals("спасибо", ru.correct("спассибо").autoCorrection)
    }

    @Test
    fun `known words are never auto-corrected`() {
        for (w in listOf("the", "form", "мама", "ты", "то", "שלום")) {
            val c = listOf(en, ru, he).first { it.isKnown(w) }
            assertNull("$w must stay", c.correct(w).autoCorrection)
        }
    }

    @Test
    fun `common misspellings in the dictionary are corrected (#205)`() {
        assertEquals("в общем", ru.correct("вобщем").autoCorrection)
        assertEquals("здесь", ru.correct("сдесь").autoCorrection)
        assertEquals("a lot", en.correct("alot").autoCorrection)
    }

    @Test
    fun `capitalisation of the typed word is kept`() {
        assertEquals("Hello", en.correct("Hrllo").autoCorrection)
        assertEquals("ПРИВЕТ", ru.correct("ПРИВКТ").autoCorrection)
    }

    @Test
    fun `hebrew final letter forms and neighbour keys`() {
        assertEquals("שלום", he.correct("שלומ").autoCorrection)
        assertEquals("תודה", he.correct("תודנ").autoCorrection)
    }

    // ------------------------------------------------------------ close calls (#193, #194)

    @Test
    fun `е and ё spellings of one word do not block a correction`() {
        // "вме" for "все": "все" and "всё" score within autoMargin of each other, but either one
        // fixes the typo; the runner-up that counts is the next really different word.
        for (previous in listOf("здесь", "нет")) {
            val r = ru.correct("вме", previous)
            val (top, second) = r.suggestions
            assertEquals("$previous вме: ${r.suggestions}", "все", top.text)
            assertEquals("$previous вме: ${r.suggestions}", "всё", second.text)
            assertTrue("$previous вме must be a close call", top.score - second.score < Corrector.Config().autoMargin)
            assertEquals("$previous вме: ${r.suggestions}", "все", r.autoCorrection)
        }
    }

    @Test
    fun `two different words that tie are not auto-corrected`() {
        // "ночь" and "ночи" (each a word one letter longer, its last letter never registered) are
        // within autoMargin of each other: guessing between two words is left to the user.
        val noch = ru.correct("ноч")
        assertEquals(noch.suggestions.toString(), setOf("ночь", "ночи"), noch.suggestions.take(2).map { it.text }.toSet())
        assertNull(noch.suggestions.toString(), noch.autoCorrection)
        assertEquals(Corrector.Kept.MARGIN, noch.kept)
    }

    @Test
    fun `a word with a lost last letter does not block the word itself`() {
        // "нлрм" after "все" (#206): "норм" (one near key) and "норме" (the same key, and a last
        // letter that never registered) were within autoMargin, so the clear typo stayed. The
        // reading with no lost press wins, whichever of the two scores higher.
        val r = ru.correct("нлрм", "все")
        val norm = r.suggestions.first { it.text == "норм" }
        val norme = r.suggestions.first { it.text == "норме" }
        assertTrue("норм ${norm.score}, норме ${norme.score}", norme.score > norm.score)
        assertTrue("норм ${norm.score}, норме ${norme.score}", norme.score - norm.score < Corrector.Config().autoMargin)
        assertEquals(r.suggestions.toString(), "норм", r.autoCorrection)
        assertNull(r.kept)
        // "far" and "farm" for "fsr" the same way (before #206 a tie left to the user).
        val fsr = en.correct("fsr", "a")
        assertEquals(fsr.suggestions.toString(), listOf("far", "farm"), fsr.suggestions.take(2).map { it.text })
        assertEquals(fsr.suggestions.toString(), "far", fsr.autoCorrection)
    }

    @Test
    fun `a word that needs a slip more does not block a one-slip fix`() {
        // "Каома" at the start of a message (#247), "о" hit near "р" as on the phone (Карма -17.38,
        // Карманы -15.26, Кармане -17.57, typed -22.81: the letter model learns from the dictionary's
        // words, -21.95 before #246 added forms) and "м" a little towards "т". "Карта"
        // needs that slip and one more, but is far more common: it scored within autoMargin of
        // "Карма", and the typo stayed. Completions longer by two letters never take part.
        val touches = listOf(null, null, Touch(-0.71f, 0f), Touch(0.2f, 0f), null)
        val r = TestData.corrector("ru", Corrector.Config(maxResults = 8)).correct("Каома", BigramModel.START, touches)
        fun score(w: String) = r.suggestions.first { it.text == w }.score
        assertEquals(-17.38, score("Карма"), 0.02)
        assertEquals(-15.26, score("Карманы"), 0.02)
        assertEquals(-22.81, r.typedScore, 0.02)
        assertTrue(r.suggestions.toString(), abs(score("Карта") - score("Карма")) < Corrector.Config().autoMargin)
        assertEquals(r.suggestions.toString(), "Карма", r.autoCorrection)
        assertNull(r.kept)
        // Without touches "Карма" leads "Карта" by more than autoMargin.
        assertEquals("Карма", ru.correct("Каома", BigramModel.START).autoCorrection)
    }

    @Test
    fun `the result names the rule that kept the typed word`() {
        // Read in the debug log's word event (#206).
        assertEquals(Corrector.Kept.COST, ru.correct("сеьоднч").kept)
        assertEquals(Corrector.Kept.OTHER_SCRIPT, en.correct("regex", "про").kept)
        assertEquals(Corrector.Kept.KNOWN, ru.correct("мама").kept)
        assertEquals(Corrector.Kept.TYPED, en.correct("xq").kept)
        assertEquals(Corrector.Kept.NO_CANDIDATE, en.correct("zxqv").kept)
        assertNull(en.correct("hrllo").kept)
        assertEquals(Corrector.Kept.STRETCHED, en.correct("nooo").kept)
        assertEquals(
            Corrector.Kept.ABBREVIATION,
            TestData.corrector("en", withAbbreviations = true).correct("CSS", "the").kept,
        )
        assertEquals(listOf("none", "cost", "otherScript", "typed", "short", "margin", "known", "stretched", "abbreviation"),
            Corrector.Kept.entries.map { it.tag })
    }

    @Test
    fun `a long word with three slips is corrected when its lead is clear`() {
        // "Пользоапль" at the start of a sentence (#194): "в" and "е" left out and "п" for "т". The
        // correction costs more than autoMaxCost, but in a 10-letter word, with a lead of several
        // points over every other reading.
        val r = ru.correct("Пользоапль", BigramModel.START)
        val top = r.suggestions.first()
        assertEquals(r.suggestions.toString(), "Пользователь", top.text)
        assertTrue("cost ${top.cost} must be over autoMaxCost", top.cost > Corrector.Config().autoMaxCost)
        assertEquals(r.suggestions.toString(), "Пользователь", r.autoCorrection)
    }

    @Test
    fun `a short word over the cost cap is not corrected even with a clear lead`() {
        // "сеьоднч" (ь for г, ч for я): "сегодня" is the only candidate and leads keeping the input
        // by far more than longWordLead, but up to autoMaxCostLetters letters the cost cap does not
        // grow: it is only offered. ("сеьодня" alone, ь for г, is one far key since #321: 2.5.)
        val config = Corrector.Config()
        val r = ru.correct("сеьоднч")
        val top = r.suggestions.single()
        assertEquals("сеьоднч".length, config.autoMaxCostLetters)
        assertTrue("cost ${top.cost} must be over autoMaxCost", top.cost > config.autoMaxCost)
        assertTrue("lead ${top.score - r.typedScore}", top.score - r.typedScore > config.longWordLead)
        assertNull(r.suggestions.toString(), r.autoCorrection)
    }

    @Test
    fun `a long word over the cost cap needs a clear lead`() {
        // The same slips with a lead under longWordLead: offered, not put in.
        val strict = TestData.corrector("ru", Corrector.Config(longWordLead = 100.0))
        val r = strict.correct("Пользоапль", BigramModel.START)
        assertEquals(r.suggestions.toString(), "Пользователь", r.suggestions.first().text)
        assertNull(r.suggestions.toString(), r.autoCorrection)
    }

    // ------------------------------------------------------------ a word in another script (#195)

    @Test
    fun `a latin term after a russian word is kept`() {
        // "gpt" became "got" in the middle of a Russian sentence; it is a dictionary word now, and
        // "got" stays on the strip.
        assertTrue(en.isKnown("gpt"))
        val r = en.correct("gpt", "про")
        assertNull(r.suggestions.toString(), r.autoCorrection)
        assertTrue(r.suggestions.toString(), "got" in r.suggestions.map { it.text })
    }

    @Test
    fun `after another script only a clear correction replaces the word`() {
        // "regex" is not in the dictionary and "reflex" leads by less than otherScriptLead: after a
        // Russian word it is offered, not put in.
        val config = Corrector.Config()
        val term = en.correct("regex", "про")
        assertEquals(term.suggestions.toString(), "reflex", term.suggestions.first().text)
        assertNull(term.suggestions.toString(), term.autoCorrection)
        // A typo with a lead under otherScriptLead too ("mesage"): offered, not put in.
        val unclear = en.correct("mesage", "про")
        assertEquals(unclear.suggestions.toString(), "message", unclear.suggestions.first().text)
        assertTrue(unclear.suggestions.first().score - unclear.typedScore < config.otherScriptLead)
        assertNull(unclear.suggestions.toString(), unclear.autoCorrection)
        // A clear English typo is still fixed after a Russian word.
        assertEquals("because", en.correct("becuase", "про").autoCorrection)
        assertEquals("hello", en.correct("hrllo", "про").autoCorrection)
    }

    @Test
    fun `english text with no script switch is corrected as before`() {
        assertEquals("message", en.correct("mesage").autoCorrection)
        assertEquals("message", en.correct("mesage", "the").autoCorrection)
        assertEquals("reflex", en.correct("regex").autoCorrection)
        assertEquals("because", en.correct("becuase", "said").autoCorrection)
    }

    @Test
    fun `a russian word after an english term is corrected as usual`() {
        // "вышел gpt 3 ...": the Russian word after the term is an ordinary word of the text.
        assertEquals("привет", ru.correct("привкт", "gpt").autoCorrection)
        assertEquals("пожалуйста", ru.correct("пожлуйста", "api").autoCorrection)
    }

    @Test
    fun `only a latin word after another script counts as a script switch`() {
        assertTrue(Corrector.isLatinAfterOtherScript("про", "gpt"))
        assertTrue(Corrector.isLatinAfterOtherScript("שלום", "hi"))
        assertTrue(Corrector.isLatinAfterOtherScript("Привет", "API"))
        assertEquals(false, Corrector.isLatinAfterOtherScript("gpt", "про"))
        assertEquals(false, Corrector.isLatinAfterOtherScript("hi", "שלום"))
        assertEquals(false, Corrector.isLatinAfterOtherScript("the", "gpt"))
        assertEquals(false, Corrector.isLatinAfterOtherScript(BigramModel.START, "gpt"))
        assertEquals(false, Corrector.isLatinAfterOtherScript(BigramModel.START, "привет"))
        assertEquals(false, Corrector.isLatinAfterOtherScript(null, "gpt"))
        assertEquals(false, Corrector.isLatinAfterOtherScript("про", "123"))
        assertEquals(false, Corrector.isLatinAfterOtherScript("123", "gpt"))
    }

    @Test
    fun `suggestions include completions of a word in progress`() {
        val texts = ru.correct("спаси").suggestions.map { it.text }
        assertTrue(texts.toString(), "спасибо" in texts)
    }

    // ------------------------------------------------------------ forms the dictionary lacks (#284)

    @Test
    fun `the typed ending picks the form of the word the dictionary lacks (#284)`() {
        // The dictionary has "хризантемы" but not "хризантема": a typo ending in "а" (е -> н) is
        // the form in "а", and that form typed right stays.
        assertTrue(ru.isKnown("хризантемы"))
        assertEquals(false, ru.isKnown("хризантема"))
        assertEquals("хризантема", ru.correct("хризантнма").autoCorrection)
        assertEquals("хризантема", ru.correct("хризантнма", "белая").autoCorrection)
        assertNull(ru.correct("хризантема").autoCorrection)
        assertNull(ru.correct("хризантема", "одна").autoCorrection)
    }

    @Test
    fun `the typed ending picks the form in english and hebrew too (#284)`() {
        // "pontificate" is listed, "pontificated" is not: a slip in its ending (e -> w) is the past
        // tense, not the base form, and the past tense typed right stays. ("ruminated" was the
        // example until #246 added it to the list.)
        assertTrue(en.isKnown("pontificate"))
        assertEquals(false, en.isKnown("pontificated"))
        assertEquals("pontificated", en.correct("pontificatwd").autoCorrection)
        assertEquals("innovated", en.correct("innovatwd").autoCorrection)
        assertNull(en.correct("pontificated").autoCorrection)
        // Only the plural "צבעונים" is listed: the singular typed right stays. ("נוירון" was the
        // example until #246 added it.)
        assertEquals(false, he.isKnown("צבעון"))
        assertTrue(he.isKnown("צבעונים"))
        assertNull(he.correct("צבעון").autoCorrection)
    }

    @Test
    fun `an ending the dictionary's words do not take makes no form (#284)`() {
        // No word changes "ы" for "в" or "s" for "d" after these letters: still typos of the word.
        assertEquals("хризантемы", ru.correct("хризантемв").autoCorrection)
        assertEquals("flowers", en.correct("flowerd").autoCorrection)
    }

    // ------------------------------------------------------------ a word one key away (#197, #244)

    @Test
    fun `a plausible-looking non-word loses to the real word one slip away (#197)`() {
        // "мегала" is made of common pieces, so the letter model rated it above "мешала" (г and ш
        // are neighbours): the unknown word scored -11.60, "мешала" -16.68, and the typo stayed.
        val megala = ru.correct("мегала")
        assertTrue(megala.suggestions.toString(), megala.typedScore - megala.suggestions.first().score > 4.0)
        assertEquals(megala.suggestions.toString(), "мешала", megala.autoCorrection)
        assertNull(megala.kept)
        // "тюрьмя": я and ы are neighbours.
        assertEquals("тюрьмы", ru.correct("тюрьмя").autoCorrection)
        // The same in English and Hebrew: a neighbouring key, and a letter left out.
        assertEquals("wheel", en.correct("wheek").autoCorrection)
        assertEquals("wheel", en.correct("wheek", "the").autoCorrection)
        assertEquals("sudden", en.correct("dudden").autoCorrection)
        assertEquals("פריחה", he.correct("פרילה").autoCorrection)
        assertEquals("הטיפול", he.correct("הטילול").autoCorrection)
    }

    @Test
    fun `an unknown word stays when the word one slip away is not the clear reading (#197, #108)`() {
        // Context can prefer another word: after "она", "смешала" (two slips) leads "мешала".
        assertNull(ru.correct("мегала", "она").autoCorrection)
        // A capital letter inside a sentence or all capitals: a name or an acronym.
        assertNull(ru.correct("Мегала", "и").autoCorrection)
        assertNull(ru.correct("МЕГАЛА", BigramModel.START).autoCorrection)
        // A form the dictionary lacks of a word it has is no slip (#284).
        assertNull(ru.correct("хризантема").autoCorrection)
        // A different attached prefix letter makes another form, not a slip (#108).
        assertEquals(false, he.isKnown("ישוסף"))
        assertNull(he.correct("ישוסף").autoCorrection)
        // Two letters are one slip from too many words.
        assertEquals(Corrector.Kept.TYPED, en.correct("xq").kept)
    }

    // ------------------------------------------------------------ a word one letter away on a far key (#321)

    @Test
    fun `a word one letter away on a far key is offered (#321)`() {
        // "токун" after "и", у hit cleanly (debug log 2026-12-12), "токен" meant: у and е are two
        // keys apart. Rarer words, completions and a split explain the keys more cheaply and lead,
        // and the unknown word stays, but "токен" is among the two words the strip shows.
        val touches = listOf(null, null, null, Touch(0f, 0.38f), null)
        val tokun = ru.correct("токун", "и", touches)
        assertTrue(tokun.suggestions.toString(), tokun.suggestions.take(2).any { it.text == "токен" })
        assertNull(tokun.suggestions.toString(), tokun.autoCorrection)
        // A vowel for a vowel the same way: English e and i are five keys apart, Hebrew א and ע two
        // and a half. A far key costs less than an extra letter and a missed one together.
        val extraAndMissed = Corrector.Config().let { it.extraCost + it.missCost }
        for ((c, typed, meant) in listOf(Triple(en, "sevin", "seven"), Triple(en, "dovelop", "develop"), Triple(he, "עוהב", "אוהב"))) {
            val r = c.correct(typed)
            assertTrue("$typed: ${r.suggestions}", r.suggestions.take(2).any { it.text == meant })
            assertTrue("$typed: ${r.suggestions}", r.suggestions.first { it.text == meant }.cost < extraAndMissed)
        }
    }

    @Test
    fun `a far key alone replaces a word only with a clear lead (#321)`() {
        // No other word comes near: "сегодня" (ь for г, keys two rows apart) leads every other
        // reading, keeping the typed word included, by 25.
        assertEquals("сегодня", ru.correct("сеьодня").autoCorrection)
        // "спасибо" (о and а three keys apart) leads by 5.8, under farSubLead: it is offered first,
        // and the typed word stays as before (by key distance the correction costs too much).
        val sposibo = ru.correct("спосибо")
        assertEquals(sposibo.suggestions.toString(), "спасибо", sposibo.suggestions.first().text)
        assertNull(sposibo.autoCorrection)
        // "seven" for "sevin" leads "devin" (s and d are neighbours) by only 0.3, and the unknown
        // word by less than its lead: it is offered, not put in.
        val sevin = en.correct("sevin")
        assertEquals(sevin.suggestions.toString(), "seven", sevin.suggestions.first().text)
        assertTrue(sevin.suggestions.toString(), sevin.autoCorrection != "seven")
        // A neighbouring key still wins over a far one: i and o are neighbours.
        assertEquals("tokens", en.correct("tikens").autoCorrection)
    }

    @Test
    fun `a rare dictionary word gives way to a far more common one the user types (#244)`() {
        // "Ана" at the start of a message: "ага" (Н and Г are neighbours) is 80 times as common, and
        // more likely there too. The user types "ага" and never wrote "ана".
        val c = TestData.corrector("ru")
        c.personal = PersonalModel("ru").apply { repeat(3) { learnWord(BigramModel.START, "ага"); learnWord(null, "на") } }
        assertEquals("Ага", c.correct("Ана", BigramModel.START).autoCorrection)
        // "га" with no word before it to judge it by (the word before was not a dictionary word).
        assertEquals("на", c.correct("га").autoCorrection)
        assertEquals("на", c.correct("га", "и").autoCorrection)
        // Gentle autocorrect keeps the rare word: the user's words do not override the setting.
        c.strength = AutocorrectStrength.GENTLE.boldness
        assertNull(c.correct("Ана", BigramModel.START).autoCorrection)
        c.strength = AutocorrectStrength.STRONG.boldness
        assertEquals("Ага", c.correct("Ана", BigramModel.START).autoCorrection)
    }

    @Test
    fun `a rare dictionary word stays unless the user's own words point to the common one (#244, #108)`() {
        // With no word of the user's to go by, the common word only leads the strip: in the evals,
        // bigram context alone changed about as many correct words as it fixed typos.
        val ana = ru.correct("Ана", BigramModel.START)
        assertNull(ana.autoCorrection)
        assertEquals(ana.suggestions.toString(), "Ага", ana.suggestions.first().text)
        assertNull(ru.correct("га").autoCorrection)
        assertNull(he.correct("מושא", "את").autoCorrection) // #108: "מושא" is a word ("מושג" is far more common)

        val c = TestData.corrector("ru")
        val model = PersonalModel("ru").apply { repeat(3) { learnWord(BigramModel.START, "ага") } }
        c.personal = model
        // A capital inside a sentence: a name. All capitals: an acronym.
        assertNull(c.correct("Ана", "и").autoCorrection)
        assertNull(c.correct("АНА", BigramModel.START).autoCorrection)
        // Another reading as likely as the common word ("анна", one more letter) makes it a close
        // call for the user, as for any typo: the common word only takes the typed word's place.
        val close = c.correct("ана", "и")
        val anna = close.suggestions.first { it.text == "анна" }
        val aga = close.suggestions.first { it.text == "ага" }
        assertTrue(close.suggestions.toString(), kotlin.math.abs(anna.score - aga.score) < Corrector.Config().autoMargin)
        assertNull(close.autoCorrection)
        // Personal suggestions off: the user's words do not count.
        c.usePersonal = false
        assertNull(c.correct("Ана", BigramModel.START).autoCorrection)
        c.usePersonal = true
        // A word the user has written before, or kept as typed, stays.
        model.learnWord(BigramModel.START, "ана")
        assertNull(c.correct("Ана", BigramModel.START).autoCorrection)
        val kept = TestData.corrector("ru")
        kept.personal = PersonalModel("ru").apply { repeat(3) { learnWord(BigramModel.START, "ага") } }
        kept.addUserWord("ана")
        assertNull(kept.correct("Ана", BigramModel.START).autoCorrection)
        // Context that favours the rare word: "i ate" is likelier than "i are".
        val e = TestData.corrector("en")
        e.personal = PersonalModel("en").apply { repeat(3) { learnWord("we", "are") } }
        assertNull(e.correct("ate", "i").autoCorrection)
    }

    @Test
    fun `one slip is one letter typed for another or one left out`() {
        assertTrue(Corrector.isOneSlip("мегала", "мешала"))
        assertTrue(Corrector.isOneSlip("oston", "boston"))
        assertTrue(Corrector.isOneSlip("днй", "дней"))
        assertTrue(Corrector.isOneSlip("можн", "можно"))
        assertEquals(false, Corrector.isOneSlip("teh", "the"))
        assertEquals(false, Corrector.isOneSlip("мешала", "мешала"))
        assertEquals(false, Corrector.isOneSlip("мгла", "мешала"))
        assertEquals(false, Corrector.isOneSlip("bostons", "boston"))
    }

    @Test
    fun `endings are joined with the letter written as at the end of a word`() {
        assertEquals("מלך", Inflections.join("מלכ", ""))
        assertEquals("מלכים", Inflections.join("מלך", "ים"))
        assertEquals("хризантема", Inflections.join("хризантем", "а"))
    }

    // ------------------------------------------------------------ space errors

    @Test
    fun `glued words are split`() {
        assertEquals("привет как", ru.correct("приветкак").autoCorrection)
        assertEquals("hello world", en.correct("helloworld").autoCorrection)
    }

    @Test
    fun `accidental space inside a word is merged`() {
        assertEquals("привет", ru.tryMerge("пр", "ивет"))
        assertEquals("hello", en.tryMerge("hel", "lo"))
    }

    @Test
    fun `space hit instead of a bottom-row letter is merged`() {
        assertEquals("спасибо", ru.tryMerge("спаси", "о"))
    }

    @Test
    fun `two real words are not merged`() {
        assertNull(ru.tryMerge("и", "так"))
        assertNull(en.tryMerge("i", "am"))
        assertNull(ru.tryMerge("как", "дела"))
    }

    @Test
    fun `a word is not glued to fragments that make a word of their own (#109)`() {
        // "No o e": the space hit instead of "n" broke "one", not "noone".
        assertNull(en.tryMerge(listOf("No", "o", "e")))
        assertEquals("one", en.tryMerge(listOf("o", "e"), "No"))
        // "не т о": "не то" with an extra space in "то", not "нечто".
        assertNull(ru.tryMerge(listOf("не", "т", "о")))
        assertEquals("то", ru.tryMerge(listOf("т", "о"), "не"))
    }

    @Test
    fun `fragments of one word are still merged across three tokens (#109)`() {
        assertEquals("привет", ru.tryMerge(listOf("при", "в", "ет")))
        assertEquals("hello", en.tryMerge(listOf("he", "l", "lo")))
    }

    // ------------------------------------------------------------ personal words

    @Test
    fun `user words stop being corrected`() {
        val c = TestData.corrector("ru")
        val typed = "шломик"
        c.addUserWord(typed)
        assertTrue(c.isKnown(typed))
        assertNull(c.correct(typed).autoCorrection)
    }

    @Test
    fun `a dictionary word the user kept is not real-word corrected again`() {
        val c = TestData.corrector("en")
        assertEquals("graduates", c.correct("graduated", "university").autoCorrection)
        c.addUserWord("graduated")
        assertNull(c.correct("graduated", "university").autoCorrection)
    }

    @Test
    fun `the letter model uses the longest history`() {
        // After "abc" only "d" was seen; a 3-letter history must tell "abcd" from "abcz".
        val model = CharModel.train(listOf("abcd", "xbcz"))
        assertTrue(model.logProb("abcd") > model.logProb("abcz") + 1.0)
    }

    @Test
    fun `learned words carry over to a rebuilt corrector`() {
        val first = TestData.corrector("en")
        first.addUserWord("graduated") // a dictionary word kept as typed
        first.addUserWord("Zorbly")    // an unknown word
        assertEquals(listOf("graduated", "zorbly"), first.learnedWords())

        val rebuilt = TestData.corrector("en")
        first.learnedWords().forEach(rebuilt::addUserWord)
        assertNull(rebuilt.correct("graduated", "university").autoCorrection)
        assertTrue(rebuilt.isKnown("zorbly"))
    }
}
