package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.settings.AutocorrectStrength
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        // All capitals are offered in capitals; an acronym is never put in on its own (#108).
        assertEquals("ПРИВЕТ", ru.correct("ПРИВКТ").suggestions.first().text)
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
        // Карманы -15.26, Кармане -17.57, typed -21.95) and "м" a little towards "т". "Карта"
        // needs that slip and one more, but is far more common: it scored within autoMargin of
        // "Карма", and the typo stayed. Completions longer by two letters never take part.
        val touches = listOf(null, null, Touch(-0.71f, 0f), Touch(0.2f, 0f), null)
        val r = TestData.corrector("ru", Corrector.Config(maxResults = 8)).correct("Каома", BigramModel.START, touches)
        fun score(w: String) = r.suggestions.first { it.text == w }.score
        assertEquals(-17.38, score("Карма"), 0.02)
        assertEquals(-15.26, score("Карманы"), 0.02)
        assertEquals(-21.95, r.typedScore, 0.02)
        assertTrue(r.suggestions.toString(), abs(score("Карта") - score("Карма")) < Corrector.Config().autoMargin)
        assertEquals(r.suggestions.toString(), "Карма", r.autoCorrection)
        assertNull(r.kept)
        // Without touches "Карма" leads "Карта" by more than autoMargin.
        assertEquals("Карма", ru.correct("Каома", BigramModel.START).autoCorrection)
    }

    @Test
    fun `a near-exact touch wins a close call over a word one slip further (#509)`() {
        // "вема" after "и", the touch on м right by с, as on the phone: "веса" (с for м, read almost
        // exactly by the touch) and the commoner "весна" (that and an н more, 1.4 slips more) scored
        // within autoMargin. "веса" led keeping the typed word by less than closeCallLead, so the
        // fewer-slips rule did not settle the close call and the typo stayed (why=margin).
        val config = Corrector.Config()
        val ru8 = TestData.corrector("ru", Corrector.Config(maxResults = 8))
        val r = ru8.correct("вема", "и", listOf(null, null, Touch(-0.8f, 0f), null))
        assertTrue(r.suggestions.toString(), costOf(r, "веса") < config.nearExactCost)
        assertTrue(r.suggestions.toString(), costOf(r, "весна") - costOf(r, "веса") >= config.closeCallSlip)
        assertTrue(r.suggestions.toString(), abs(scoreOf(r, "весна") - scoreOf(r, "веса")) < config.autoMargin)
        assertTrue("${r.typedScore} ${r.suggestions}", scoreOf(r, "веса") - r.typedScore < config.closeCallLead)
        assertEquals(r.suggestions.toString(), "веса", r.autoCorrection)
        assertNull(r.kept)
        // A touch about on the border reads "веса" no better than "вема": the close call stays.
        val border = ru8.correct("вема", "и", listOf(null, null, Touch(-0.4f, 0f), null))
        assertTrue(border.suggestions.toString(), costOf(border, "веса") >= config.nearExactCost)
        assertNull(border.suggestions.toString(), border.autoCorrection)
        assertEquals(Corrector.Kept.MARGIN, border.kept)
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
        assertEquals(Corrector.Kept.NAME, en.correct("GOP").kept)
        assertEquals(listOf("none", "cost", "farSlips", "otherScript", "typed", "short", "margin", "known", "stretched", "abbreviation", "name", "prefixed", "rareSplit", "shortSplit", "shortTail", "unpairedSplit", "blocked", "form", "offered", "otherLanguage"),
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

    /**
     * Touches of [typed] on the border of each key [meant] names (index to the letter meant), half
     * way to that letter's key, as on the phone of #543; the other letters hit at their centres.
     */
    private fun towards(lang: String, typed: String, meant: Map<Int, Char>): List<Touch?> {
        val g = TestData.geometry(lang)
        return typed.indices.map { i ->
            val m = meant[i] ?: return@map null
            val (tx, ty) = g.center(typed[i])!!
            val (mx, my) = g.center(m)!!
            Touch(((mx - tx) / 2).toFloat(), ((my - ty) / 2).toFloat())
        }
    }

    @Test
    fun `a word five slips away is offered, not put in, with touches on the key edges (#543)`() {
        // Seen on the phone: a made-up word ("таблероне") typed with slips, its touches on the edges
        // of the keys, so each slip costs little. The word in the strip is five slips away, costs
        // about autoMaxCost (3.4) and leads every other reading by about 7: under farSlipLead for
        // each slip past nearSlips.
        val config = Corrector.Config()
        val typed = "ьаблерлне"
        val touches = towards("ru", typed, mapOf(0 to 'т', 5 to 'т', 6 to 'о', 8 to 'к'))
        val bold = TestData.corrector("ru", Corrector.Config(nearSlips = Int.MAX_VALUE))
        for (previous in listOf(null, BigramModel.START)) {
            val r = ru.correct(typed, previous, touches)
            val top = r.suggestions.first()
            assertEquals(r.suggestions.toString(), "таблеток", top.text)
            assertEquals(5, Corrector.slipCount(typed, top.text))
            assertTrue("cost ${top.cost}", top.cost <= config.autoMaxCost + 0.5)
            assertNull(r.suggestions.toString(), r.autoCorrection)
            assertEquals(Corrector.Kept.FAR_SLIPS, r.kept)
            // Without the lead per slip it went in, as on the phone.
            assertEquals("without farSlipLead", "таблеток", bold.correct(typed, previous, touches).autoCorrection)
        }
    }

    @Test
    fun `the word meant comes before a word five slips away once the dictionary has it (#543)`() {
        // The other phone word: "песпттание" for "печатание", then missing from the dictionary (#246),
        // went in as "печатаете", five slips away. With "печатание" in the dictionary it is three
        // slips away and comes first. With the same touches it leads "печатаете" by only 2.1, under
        // farSlipLead for its third slip, so it is offered; typed with the keys hit at their centres
        // it leads by 4.2 and goes in (the regression set, ru-far-1).
        val typed = "песпттание"
        val touches = towards("ru", typed, mapOf(2 to 'ч', 3 to 'а', 7 to 'е', 8 to 'т'))
        val bold = TestData.corrector("ru", Corrector.Config(nearSlips = Int.MAX_VALUE))
        for (previous in listOf(null, BigramModel.START)) {
            val r = ru.correct(typed, previous, touches)
            assertEquals(r.suggestions.toString(), listOf("печатание", "печатаете"), r.suggestions.take(2).map { it.text })
            assertEquals(3, Corrector.slipCount(typed, "печатание"))
            assertNull(r.suggestions.toString(), r.autoCorrection)
            assertEquals(Corrector.Kept.FAR_SLIPS, r.kept)
            assertEquals("without farSlipLead", "печатание", bold.correct(typed, previous, touches).autoCorrection)
            assertEquals("печатание", ru.correct(typed, previous).autoCorrection)
        }
    }

    @Test
    fun `a short word three slips away is offered when a completion scores close (#648)`() {
        // Seen on the phone: "приип" after "на" went in as "приёме" (three slips) on a lead of
        // 0.71 over "примерно", a word still being typed, and was undone. A completion longer than
        // one lost letter never replaces the word, so it was no rival for the lead the third slip
        // needs (#543): the lead was counted over the typed word alone. The same shape from the
        // several-slips typos: "לץין" (for "למתים") at a sentence start, two keys pressed on their
        // edges, went in as "לעתים", three slips away, with a longer word close behind.
        val typed = "לץין"
        val touches = listOf(null, Touch(-0.5f, 0f), null, Touch(0.5f, 0f))
        val wide = TestData.corrector("he", Corrector.Config(maxResults = 20))
        val r = wide.correct(typed, BigramModel.START, touches)
        val top = r.suggestions.filter { it.kind == Corrector.Kind.CORRECTION }.maxByOrNull { it.score }!!
        assertEquals(r.suggestions.toString(), "לעתים", top.text)
        assertEquals(3, Corrector.slipCount(typed, top.text))
        assertTrue(r.suggestions.toString(), r.suggestions.any {
            it.kind == Corrector.Kind.COMPLETION && it.text.length > typed.length + 1 && !it.text.startsWith(top.text) &&
                top.score - it.score < Corrector.Config().farSlipLead
        })
        assertNull(r.suggestions.toString(), r.autoCorrection)
        assertEquals(Corrector.Kept.FAR_SLIPS, r.kept)
        // A word one slip away needs no lead over a completion.
        assertEquals("привет", ru.correct("привкт").autoCorrection)
    }

    @Test
    fun `long words a slip or two away are still corrected (#543)`() {
        assertEquals("пожалуйста", ru.correct("пожлуйста").autoCorrection)
        assertEquals("достопримечательность", ru.correct("достопримечательость").autoCorrection)
        assertEquals("информация", ru.correct("информацыя").autoCorrection)
        assertEquals("accommodation", en.correct("acommodation").autoCorrection)
        // Two slips: x for c and u for i.
        assertEquals(2, Corrector.slipCount("rexommendatuon", "recommendation"))
        assertEquals("recommendation", en.correct("rexommendatuon").autoCorrection)
        // Three slips with a lead far over farSlipLead (#194).
        assertEquals("Пользователь", ru.correct("Пользоапль", BigramModel.START).autoCorrection)
    }

    @Test
    fun `slips are counted whatever the keys (#543)`() {
        assertEquals(0, Corrector.slipCount("word", "word"))
        assertEquals(1, Corrector.slipCount("wprd", "word")) // a letter for another
        assertEquals(1, Corrector.slipCount("wrd", "word")) // left out
        assertEquals(1, Corrector.slipCount("worrd", "word")) // added
        assertEquals(1, Corrector.slipCount("wrod", "word")) // swapped
        assertEquals(3, Corrector.slipCount("пользоапль", "пользователь"))
        // A final form and its letter are two keys of the Hebrew layout: "שלמו" is "שלום" with two
        // letters typed in place of others (מ for ו, ו for ם), not a swap.
        assertEquals(2, Corrector.slipCount("שלמו", "שלום"))
        assertEquals(1, Corrector.slipCount("שלומ", "שלום"))
        assertEquals(1, Corrector.slipCount("לך", "לכ"))
        // ё and е are one where the language says so (Corrector.sameKey); without that, two letters.
        assertEquals(0, Corrector.slipCount("все", "всё", sameKey = mapOf('ё' to 'е')))
        assertEquals(1, Corrector.slipCount("все", "всё"))
        // A hyphen left out is no slip (hyphenMissCost); one typed in excess is.
        assertEquals(0, Corrector.slipCount("ктото", "кто-то"))
        assertEquals(1, Corrector.slipCount("ктотл", "кто-то"))
        assertEquals(1, Corrector.slipCount("кто-то", "ктото"))
        assertEquals(4, Corrector.slipCount("", "word"))
        assertEquals(4, Corrector.slipCount("word", ""))
        // A completion: its ending is no slip (#576's "клавиатуре" after "на").
        assertEquals(3, Corrector.slipCount("клпвиаьур", "клавиатуре"))
        assertEquals(2, Corrector.slipCount("клпвиаьур", "клавиатуре", prefix = true))
        assertEquals(1, Corrector.slipCount("wprd", "words", prefix = true))
    }

    @Test
    fun `a pick is not held back by the same word with a letter more (#543)`() {
        // #576's phone case with one slip more: "кдпвиаьур" (д for л, п for а, ь for т) after
        // "обычных" is three slips from "клавиатур". The next readings, "клавиатуре" and
        // "клавиатуры", are that word with one letter more: they need the same three slips and
        // one more, so they do not dispute them. "клавиатур" led "клавиатуре" by 2.496, just
        // under the 2.5 its third slip needs, and was only offered; the lead now counts over the
        // typed word and readings that read the keys another way.
        assertEquals(3, Corrector.slipCount("кдпвиаьур", "клавиатур"))
        val plain = ru.correct("кдпвиаьур", "обычных")
        assertEquals(plain.suggestions.toString(), "клавиатур", plain.autoCorrection)
        // The user writes "клавиатуры" often and the touches lean towards а and т: "клавиатуры"
        // comes within 1.8 and is still no rival.
        val c = TestData.corrector("ru")
        c.personal = PersonalModel("ru").apply { repeat(5) { learnWord(null, "клавиатуры") } }
        val lean = Touch(-0.45f, 0f)
        val touches = listOf(null, null, lean, null, null, null, lean, null, null)
        val r = c.correct("кдпвиаьур", "обычных", touches)
        assertEquals(r.suggestions.toString(), "клавиатур", r.autoCorrection)
    }

    @Test
    fun `a known misspelling typed with a slip counts its slips from the misspelling (#404, #543)`() {
        // "tommorpw" is "tommorow" (a known misspelling of "tomorrow") with p for o: one slip, not
        // three from "tomorrow".
        assertEquals(3, Corrector.slipCount("tommorpw", "tomorrow"))
        assertEquals(1, Corrector.slipCount("tommorpw", "tommorow"))
        val r = en.correct("tommorpw")
        assertEquals(r.suggestions.toString(), "tomorrow", r.autoCorrection)
        // "tomorrow" leads by far more than 2.5, so the step is raised past any lead: counted as
        // three slips it would be held back (farSlips), counted as one it needs no lead at all.
        val strict = TestData.corrector("en", config = Corrector.Config(farSlipLead = 100.0))
        val s = strict.correct("tommorpw")
        assertEquals(s.suggestions.toString(), "tomorrow", s.autoCorrection)
    }

    @Test
    fun `a hyphen left out is no slip for the several-slips rule (#543)`() {
        // "помлемк": л for о and к for у, and the hyphen of "по-моему" left out. The typing cost
        // charges the hyphen half a letter (hyphenMissCost): two slips, not three.
        assertEquals(2, Corrector.slipCount("помлемк", "по-моему"))
        val strict = TestData.corrector("ru", config = Corrector.Config(farSlipLead = 100.0))
        val r = strict.correct("помлемк")
        assertEquals(r.suggestions.toString(), "по-моему", r.autoCorrection)
        // A third slip besides the hyphen needs the lead: with this step none is enough.
        val far = strict.correct("кдпвиаьур", "обычных")
        assertEquals(far.suggestions.toString(), Corrector.Kept.FAR_SLIPS, far.kept)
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
        // The dictionary has "микроволны" but not "микроволна": a typo ending in "а" (в -> а) is
        // the form in "а", and that form typed right stays. ("хризантема" was the case before #246
        // added the missing forms of the dictionary's words; the morphology does not know this one.)
        assertTrue(ru.isKnown("микроволны"))
        assertEquals(false, ru.isKnown("микроволна"))
        assertEquals("микроволна", ru.correct("микроаолна").autoCorrection)
        assertEquals("микроволна", ru.correct("микроаолна", "белая").autoCorrection)
        assertNull(ru.correct("микроволна").autoCorrection)
        assertNull(ru.correct("микроволна", "одна").autoCorrection)
    }

    @Test
    fun `the typed ending picks the form in english and hebrew too (#284)`() {
        // "ruminate" is listed, "ruminated" is not: a slip in its ending (e -> w) is the past tense,
        // not the base form, and the past tense typed right stays.
        assertTrue(en.isKnown("ruminate"))
        assertEquals(false, en.isKnown("ruminated"))
        assertEquals("ruminated", en.correct("ruminatwd").autoCorrection)
        assertEquals("innovated", en.correct("innovatwd").autoCorrection)
        assertNull(en.correct("ruminated").autoCorrection)
        // Only the plural "נוירונים" is listed: the singular typed right stays.
        assertEquals(false, he.isKnown("נוירון"))
        assertTrue(he.isKnown("נוירונים"))
        assertNull(he.correct("נוירון").autoCorrection)
    }

    @Test
    fun `an ending the dictionary's words do not take makes no form (#284)`() {
        // No word changes "ы" for "в" or "s" for "d" after these letters: still typos of the word.
        assertEquals("хризантемы", ru.correct("хризантемв").autoCorrection)
        assertEquals("flowers", en.correct("flowerd").autoCorrection)
    }

    // ------------------------------------------------------------ the word before picks the form (#416)

    @Test
    fun `a preposition picks the case of a noun typed without its last letter (#416)`() {
        // "адвокато" and "партнеро": the last letter never typed, so the forms in "ом" (instrumental)
        // and in "ов" (genitive plural) explain the keys equally well. The pair data has neither
        // after these prepositions, so how common each form is decided: "адвокатом" after "без".
        // The endings seen after the preposition decide now: "без" and "для" ask for the genitive.
        assertEquals("адвокатов", ru.correct("адвокато", "без").autoCorrection)
        assertEquals("партнеров", ru.correct("партнеро", "для").autoCorrection)
        // "с" asks for the instrumental.
        assertEquals("адвокатом", ru.correct("адвокато", "с").autoCorrection)
        assertEquals("партнером", ru.correct("партнеро", "с").autoCorrection)
    }

    @Test
    fun `an adjective picks the agreeing noun among words as many slips away (#416)`() {
        // "корваии": "кровати" (two letters swapped, т for и) and "коровами" (о left out, и for м)
        // are both two slips away and cost the same. "кровати" is far more common and wins with no
        // word before, but only "коровами" agrees with "длинными" (instrumental plural).
        val alone = ru.correct("корваии")
        val r = ru.correct("корваии", "длинными")
        assertEquals(alone.suggestions.toString(), "кровати", alone.autoCorrection)
        val meant = r.suggestions.first { it.text == "коровами" }
        val other = r.suggestions.first { it.text == "кровати" }
        assertEquals(r.suggestions.toString(), meant.cost, other.cost, 0.05)
        assertEquals(r.suggestions.toString(), "коровами", r.autoCorrection)
    }

    @Test
    fun `equally close forms move apart by the word before, and only they (#416)`() {
        // Made-up words: "bez" is followed by words in "on", "sa" by words in "om". The pair data
        // has neither form of "kalo-" after them, so without the endings the more common "kalom"
        // would win after both.
        val lexicon = Lexicon.build(mapOf(
            "bez" to 1000L, "sa" to 1000L,
            "alpon" to 200L, "beton" to 200L, "gamon" to 200L, "alpom" to 200L, "betom" to 200L, "gamom" to 200L,
            "kalom" to 300L, "kalon" to 100L, "kaloon" to 200L,
        ))
        val pairs = BigramModel.load(listOf(
            "bez alpon\t60", "bez beton\t50", "bez gamon\t40", "bez alpom\t2",
            "sa alpom\t60", "sa betom\t50", "sa gamom\t40", "sa beton\t2",
        ).joinToString("\n").reader().buffered(), lexicon)
        val corrector = Corrector(lexicon, TestData.geometry("en"), bigrams = pairs)
        val alone = corrector.correct("kalo")
        assertEquals(alone.suggestions.toString(), "kalom", alone.autoCorrection)
        fun score(r: Corrector.Result, word: String) = r.suggestions.first { it.text == word }.score
        // "kalom" and "kalon" both miss their last letter: the word before moves them apart, one
        // up and the other down.
        val afterBez = corrector.correct("kalo", "bez")
        assertEquals(afterBez.suggestions.toString(), "kalon", afterBez.autoCorrection)
        assertEquals("kalom", corrector.correct("kalo", "sa").autoCorrection)
        // The word that leads after the endings takes exactly the score the best word had before
        // they were weighed (kalom's score, in this context): the bar against keeping what was
        // typed sees the same best score.
        val unseen = pairs.unseenLogWeight(pairs.contextId("bez")!!)
        assertEquals(score(alone, "kalom") + unseen, score(afterBez, "kalon"), 1e-9)
        // "kaloon" misses two letters: farther from what was typed, it is not judged by its ending,
        // which the word before favours too. Moved with the others, it would lead the suggestions.
        assertEquals(score(alone, "kaloon") + unseen, score(afterBez, "kaloon"), 1e-9)
        assertEquals(afterBez.suggestions.toString(), "kalon", afterBez.suggestions.first().text)
    }

    @Test
    fun `the word before does not decide between words at different distances (#416)`() {
        // A word with a lost last letter does not outscore the word itself however its ending fits
        // the word before (#206): only equally close candidates are judged by their endings.
        val r = ru.correct("нлрм", "все")
        assertEquals(r.suggestions.toString(), "норм", r.autoCorrection)
        // Whether to correct at all is judged as before: a word typed right stays.
        assertNull(ru.correct("адвокатов", "без").autoCorrection)
        assertNull(ru.correct("адвокатом", "без").autoCorrection)
    }

    @Test
    fun `the word before keeps a typo from becoming a form it does not take (#322)`() {
        // Debug log 2026-12-12: "потемтит" after "Надо", "поместить" meant. The learned words
        // "потестим" and "потестил" explain the keys with fewer slips ("поместить" needs one more
        // key and a lost "ь"), and "потестим" replaced the typo. After "надо" a word in "ть" is ten
        // times as likely as after any word and one in "им" or "ил" a tenth as likely, but the
        // endings only weighed words as close to what was typed (#416), and a learned word scores
        // the same after any word. The dictionary has the verb's forms since #246 ("потестит" is
        // one slip away): the case is read with the dictionary of the log, which lacked them.
        val forms = TestData.lexicon("ru").words().filterTo(HashSet()) { it.startsWith("потест") }
        val c = TestData.correctorWithout("ru", forms).apply { addUserWord("потестим"); addUserWord("потестил") }
        val touches = listOf(null, null, Touch(-0.45f, 0f), null, Touch(-0.45f, 0f), null, null, Touch(-0.45f, 0f))
        val alone = c.correct("потемтит", touches = touches)
        assertEquals(alone.suggestions.toString(), "потестим", alone.autoCorrection)
        val r = c.correct("потемтит", "Надо", touches)
        val finite = r.suggestions.first { it.text == "потестим" }
        val infinitive = r.suggestions.first { it.text == "поместить" }
        assertTrue(r.suggestions.toString(), finite.cost < infinitive.cost - 1.0)
        // The typo stays, and the form the word before asks for leads the strip.
        assertNull(r.suggestions.toString(), r.autoCorrection)
        assertEquals(Corrector.Kept.FORM, r.kept)
        assertEquals(r.suggestions.toString(), "поместить", r.suggestions.first().text)
        // Where the word before asks for the finite form, it still replaces the typo.
        assertEquals("потестим", c.correct("потемтит", "мы", touches).autoCorrection)
    }

    /**
     * A made-up language on the English keys (#322): "bez" is followed by words in "on", "sa" by
     * words in "om", "mi" by words of other endings ("li" among them). [words] (with their counts)
     * and [pairs] ("first second<TAB>count") are added to it.
     */
    private class MadeUp(words: Map<String, Long>, pairs: List<String> = emptyList()) {
        val lexicon = Lexicon.build(mapOf(
            "bez" to 1000L, "sa" to 1000L, "mi" to 1000L,
            "alpon" to 200L, "beton" to 200L, "gamon" to 200L, "alpom" to 200L, "betom" to 200L, "gamom" to 200L,
            "alpa" to 200L, "beta" to 200L, "gama" to 200L, "delta" to 200L, "zeta" to 200L, "beli" to 200L, "gali" to 200L,
        ) + words)
        val bigrams = BigramModel.load((listOf(
            "bez alpon\t60", "bez beton\t50", "bez gamon\t40",
            "sa alpom\t60", "sa betom\t50", "sa gamom\t40",
            "mi alpa\t300", "mi beta\t300", "mi gama\t300", "mi delta\t300", "mi zeta\t300", "mi beli\t300", "mi gali\t300",
        ) + pairs).joinToString("\n").reader().buffered(), lexicon)

        fun corrector(lead: Double = Corrector.Config().formLead, userWordLogProb: Double = Corrector.Config().userWordLogProb) =
            Corrector(lexicon, TestData.geometry("en"), Corrector.Config(formLead = lead, userWordLogProb = userWordLogProb), bigrams = bigrams)

        /** The score of [word] in [r] read after [previous] with its ending's weight ([BigramModel.formLogProb]). */
        fun inContext(r: Corrector.Result, word: String, previous: String): Double {
            val ctx = bigrams.contextId(previous)!!
            val id = lexicon.rank(word)
            val shift = if (id == null) bigrams.endingLogRatio(ctx, word) else bigrams.formLogProb(ctx, id) - bigrams.logProb(ctx, id)
            return r.suggestions.first { it.text == word }.score + shift
        }
    }

    @Test
    fun `dictionary words are weighed by their endings alone, in any language (#322)`() {
        // "kakom" is one near key from "kalom" and two from the more common "kalon"; the pair data
        // has neither after "bez" or "sa".
        val data = MadeUp(mapOf("kalom" to 100L, "kalon" to 600L))
        val c = data.corrector()
        assertEquals("kalom", c.correct("kakom").autoCorrection)
        // "sa" asks for "kalom"'s ending: it stays the correction.
        assertEquals("kalom", c.correct("kakom", "sa").autoCorrection)
        // "bez" asks for "kalon"'s: the typo stays, and "kalon" leads the strip.
        val r = c.correct("kakom", "bez")
        assertNull(r.suggestions.toString(), r.autoCorrection)
        assertEquals(Corrector.Kept.FORM, r.kept)
        assertEquals("kalon", r.suggestions.first().text)
        // Dictionary words are read by their scores and endings only: with no pair, each gains its
        // ending's ratio, and no share for unseen words (that is for learned words).
        val ctx = data.bigrams.contextId("bez")!!
        val lead = r.suggestions.first { it.text == "kalon" }.score + data.bigrams.endingLogRatio(ctx, "kalon") -
            (r.suggestions.first { it.text == "kalom" }.score + data.bigrams.endingLogRatio(ctx, "kalom"))
        assertEquals(Corrector.Kept.FORM, data.corrector(lead - 0.01).correct("kakom", "bez").kept)
        assertEquals("kalom", data.corrector(lead + 0.01).correct("kakom", "bez").autoCorrection)
        // A word the user never wants suggested asks for nothing (#45): the strip could not show it.
        c.blocked = BlockedWords.of(listOf("kalon"))
        assertEquals("kalom", c.correct("kakom", "bez").autoCorrection)
    }

    @Test
    fun `a learned word is read after the word before as a word the pairs never saw there (#322)`() {
        // "kalom" learned, as common as a dictionary word of 100 would be: it scores the same after
        // every word, so it is first read with the share of words never seen after "bez".
        val withKalom = MadeUp(mapOf("kalom" to 100L, "kalon" to 600L))
        val data = MadeUp(mapOf("kalon" to 600L))
        fun learner(lead: Double) = data.corrector(lead, userWordLogProb = withKalom.lexicon.logProb("kalom")!!)
            .apply { addUserWord("kalom") }
        val r = learner(Corrector.Config().formLead).correct("kakom", "bez")
        val unseen = data.bigrams.unseenLogWeight(data.bigrams.contextId("bez")!!)
        val lead = data.inContext(r, "kalon", "bez") - (data.inContext(r, "kalom", "bez") + unseen)
        assertEquals(Corrector.Kept.FORM, learner(lead - 0.01).correct("kakom", "bez").kept)
        assertEquals("kalom", learner(lead + 0.01).correct("kakom", "bez").autoCorrection)
    }

    @Test
    fun `a pair the data has speaks by its count, not again by its ending (#322)`() {
        // "bez kalom" was seen once: "kalom" scores by that count after "bez", and its ending, rare
        // there, takes next to nothing more off it ([BigramModel.formLogProb]). Read by the ending's
        // ratio alone, it would lose the ending's weight twice.
        val data = MadeUp(mapOf("kalom" to 100L, "kalon" to 600L), pairs = listOf("bez kalom\t1"))
        val r = data.corrector().correct("kakom", "bez")
        val lead = data.inContext(r, "kalon", "bez") - data.inContext(r, "kalom", "bez")
        val ctx = data.bigrams.contextId("bez")!!
        val byRatio = r.suggestions.first { it.text == "kalon" }.score + data.bigrams.endingLogRatio(ctx, "kalon") -
            (r.suggestions.first { it.text == "kalom" }.score + data.bigrams.endingLogRatio(ctx, "kalom"))
        assertTrue("lead $lead, by the ratio $byRatio", byRatio - lead > 1.0)
        assertEquals(Corrector.Kept.FORM, data.corrector(lead - 0.01).correct("kakom", "bez").kept)
        assertEquals("kalom", data.corrector(lead + 0.01).correct("kakom", "bez").autoCorrection)
    }

    @Test
    fun `a word with a lost last letter may be the form asked for, only where it may be read (#322)`() {
        // "kalo": "kali" is one near key away (o for i), "kalon" lost its last letter. "kali" is
        // ten times as common and replaces it; after "bez", which asks for words in "on", "kalon"
        // leads the strip and the typo stays.
        val data = MadeUp(mapOf("kali" to 10000L, "kalon" to 1000L))
        val c = data.corrector()
        assertEquals("kali", c.correct("kalo").autoCorrection)
        val r = c.correct("kalo", "bez")
        assertEquals(Corrector.Kind.COMPLETION, r.suggestions.first { it.text == "kalon" }.kind)
        assertNull(r.suggestions.toString(), r.autoCorrection)
        assertEquals(Corrector.Kept.FORM, r.kept)
        assertEquals("kalon", r.suggestions.first().text)
        // A dictionary word typed ("kalo", rare) is no word with a lost letter: its correction by
        // context ("kali") is not held back by "kalon".
        val known = MadeUp(mapOf("kali" to 10000L, "kalon" to 1000L, "kalo" to 1L)).corrector()
        assertEquals("kali", known.correct("kalo", "bez").autoCorrection)
    }

    @Test
    fun `the word before keeps a Hebrew typo from a form it does not take (#322)`() {
        // "לפעםם" after "זאת" (a typo of "לפעם" in the context eval): "לפעמים" was put in. The
        // endings after "זאת" favour "לפעם", which now leads the strip; the typo stays.
        val off = TestData.corrector("he", Corrector.Config(formLead = Double.POSITIVE_INFINITY))
        assertEquals("לפעמים", off.correct("לפעםם", "זאת").autoCorrection)
        val r = he.correct("לפעםם", "זאת")
        assertNull(r.suggestions.toString(), r.autoCorrection)
        assertEquals(Corrector.Kept.FORM, r.kept)
        assertEquals("לפעם", r.suggestions.first().text)
    }

    @Test
    fun `a typo is never put in as a word the far-key word outscores (#453)`() {
        // "ללכט" after "אפשר": "ללכת" (ט for ת, keys far apart, at the capped cost of #321) scored
        // 3.9 above "ללכוד" (ו for ט and a lost "ד") and led the strip, but it does not lead by
        // farSubLead: judged at its cost by distance it fell out of the pick, and "ללכוד" went in.
        val r = he.correct("ללכט", "אפשר")
        val far = r.suggestions.first { it.text == "ללכת" }
        val lower = r.suggestions.first { it.text == "ללכוד" }
        assertTrue(r.suggestions.toString(), far.score - lower.score in Corrector.Config().autoMargin..Corrector.Config().farSubLead)
        assertEquals(r.suggestions.toString(), "ללכת", r.suggestions.first().text)
        assertEquals(r.suggestions.toString(), "ללכת", r.autoCorrection)
    }

    @Test
    fun `a typo stays when a far-key word outscores a pick two edits away but is not clear itself (#453)`() {
        // "уешает" after "том" ("утешает" meant, a lost т): "убегает" (two edits) went in, while
        // "решает" (р for у, far keys) scored higher. "решает" does not lead clearly enough to go in
        // itself, so the typo stays.
        val r = ru.correct("уешает", "том")
        assertTrue(r.suggestions.toString(), scoreOf(r, "решает") > scoreOf(r, "убегает"))
        assertNull(r.suggestions.toString(), r.autoCorrection)
    }

    @Test
    fun `a pick one edit away stays under a better far-key word (#453)`() {
        // The reading the evals bear out: "wagts" (one slip from "watts") stays "watts", though
        // "wants" (g for n, keys far apart) scores higher.
        val r = TestData.corrector("en", withContext = false).correct("wagts")
        assertTrue(r.suggestions.toString(), scoreOf(r, "wants") > scoreOf(r, "watts"))
        assertEquals(r.suggestions.toString(), "watts", r.autoCorrection)
    }

    /**
     * A made-up language on the English keys for the bounds of #453, "lamos" typed with the "o"
     * hit near "i" ([nearI]): "qamos" is one edit away on a far key (q for l); "qamis" is that and
     * i for o (two edits); "lamist" is i for o and a lost "t" (two edits); "lamis" is i for o alone
     * (one edit).
     */
    private fun farKeyCorrector(words: Map<String, Long>) = Corrector(
        Lexicon.build(mapOf("the" to 500_000_000L, "and" to 300_000_000L, "you" to 200_000_000L) + words),
        TestData.geometry("en"),
        Corrector.Config(maxResults = 10),
    )

    private val nearI = listOf(null, null, null, Touch(-0.6f, 0f), null)

    private fun farKeyResult(words: Map<String, Long>) = farKeyCorrector(words).correct("lamos", touches = nearI)

    /** [r]'s [word] leads keeping the typed word by less than [Corrector.Config.farSubLead]. */
    private fun assertBelowFarSubLead(r: Corrector.Result, word: String) =
        assertTrue(r.suggestions.toString(), scoreOf(r, word) - r.typedScore < Corrector.Config().farSubLead)

    @Test
    fun `a far-key word one edit away replaces a lower pick two edits away, in any language (#453)`() {
        val r = farKeyResult(mapOf("qamos" to 10_000L, "lamist" to 10L))
        assertBelowFarSubLead(r, "qamos")
        assertTrue(r.suggestions.toString(), scoreOf(r, "qamos") - scoreOf(r, "lamist") > Corrector.Config().autoMargin)
        assertEquals(r.suggestions.toString(), "qamos", r.autoCorrection)
    }

    @Test
    fun `a far-key word two edits away is still judged by key distance when a pick is replaced (#453)`() {
        // "qamis" (a far key and a slip) scores above "qamos" (the far key alone), which scores
        // above "lamist". Judged by key distance, "qamis" is too far to go in (#321), and so it stays
        // when "qamos" replaces "lamist": the pool judged as it is would have put "qamis" in.
        val r = farKeyResult(mapOf("qamos" to 10_000L, "lamist" to 10L, "qamis" to 100_000L))
        assertBelowFarSubLead(r, "qamis")
        assertTrue(r.suggestions.toString(), scoreOf(r, "qamis") - scoreOf(r, "qamos") > Corrector.Config().autoMargin)
        assertTrue(r.suggestions.toString(), scoreOf(r, "qamos") > scoreOf(r, "lamist"))
        assertEquals(r.suggestions.toString(), "qamos", r.autoCorrection)
    }

    @Test
    fun `the same far-key word still needs farSubLead with no pick or a pick one edit away (#453)`() {
        // With no other reading, "qamos" leads keeping "lamos" by less than farSubLead: it is offered only.
        val alone = farKeyResult(mapOf("qamos" to 10_000L))
        assertBelowFarSubLead(alone, "qamos")
        assertNull(alone.suggestions.toString(), alone.autoCorrection)
        // A pick one edit away ("lamis") goes in, though "qamos" scores higher.
        val oneEdit = farKeyResult(mapOf("qamos" to 10_000L, "lamis" to 5L))
        assertBelowFarSubLead(oneEdit, "qamos")
        assertTrue(oneEdit.suggestions.toString(), scoreOf(oneEdit, "qamos") > scoreOf(oneEdit, "lamis"))
        assertEquals(oneEdit.suggestions.toString(), "lamis", oneEdit.autoCorrection)
    }

    private fun scoreOf(r: Corrector.Result, word: String) = r.suggestions.first { it.text == word }.score

    // ------------------------------------------------------------ fewer slips, the same length (#466)

    private fun costOf(r: Corrector.Result, word: String) = r.suggestions.first { it.text == word }.cost

    /**
     * Asserts that in [r] the word with more slips, [more], is the top word and leads [fewer] (same
     * length, neighbour slips only, a whole slip fewer) by more than [Corrector.Config.autoMargin],
     * no close call, but by less than [Corrector.Config.sameLengthSlipLead] per slip. Returns the lead.
     */
    private fun assertLeadsBelowSameLengthLead(r: Corrector.Result, more: String, fewer: String): Double {
        val slips = costOf(r, more) - costOf(r, fewer)
        val lead = scoreOf(r, more) - scoreOf(r, fewer)
        assertEquals(r.suggestions.toString(), more, r.suggestions.first().text)
        assertTrue("$slips ${r.suggestions}", slips >= Corrector.Config().closeCallSlip)
        assertTrue("$lead ${r.suggestions}", lead > Corrector.Config().autoMargin)
        assertTrue("$lead ${r.suggestions}", lead < Corrector.Config().sameLengthSlipLead * slips)
        return lead / slips
    }

    @Test
    fun `a word with one neighbour slip beats a same-length word with two that context favours (#466)`() {
        // "модныц" after "самый": "мощный" (д for щ and ц for й, both neighbours) led "модный" (ц
        // for й alone) by 5.5 on the phone and went in; "модный" was meant. With the touch on ц
        // towards й, as on the phone, and without touches.
        val ru8 = TestData.corrector("ru", Corrector.Config(maxResults = 8))
        for (touches in listOf(null, listOf(null, null, null, null, null, Touch(-0.6f, 0f)))) {
            val r = ru8.correct("модныц", "самый", touches)
            // More than the lead per slip #447 asks of a word that drops or adds a letter.
            val perSlip = assertLeadsBelowSameLengthLead(r, "мощный", "модный")
            assertTrue("$perSlip ${r.suggestions}", perSlip > Corrector.Config().neighbourSlipLead)
            assertEquals(r.suggestions.toString(), "модный", r.autoCorrection)
        }
        // The phone's own figures (its debug log): "модный" is within the margin of "мощный".
        val phoneTop = Corrector.Suggestion("мощный", -10.80, 1.52, Corrector.Kind.CORRECTION)
        val phoneMeant = Corrector.Suggestion("модный", -16.26, 0.32, Corrector.Kind.CORRECTION)
        assertTrue(phoneTop.score - phoneMeant.score < ru.sameLengthMargin("модныц", phoneTop, phoneMeant))
    }

    @Test
    fun `the same in English and Hebrew (#466)`() {
        // "the alarm swnt": "went" (s for w and w for e) is the common phrase, "sent" (w for e) was meant.
        val en8 = TestData.corrector("en", Corrector.Config(maxResults = 8))
        val alarm = en8.correct("swnt", "alarm")
        assertLeadsBelowSameLengthLead(alarm, "went", "sent")
        assertEquals(alarm.suggestions.toString(), "sent", alarm.autoCorrection)
        // "עשוי לקנוץ": "לשנות" (ש for ק and ת for ץ) is the common phrase, "לקנות" (ת for ץ) was meant.
        val he8 = TestData.corrector("he", Corrector.Config(maxResults = 8))
        val buy = he8.correct("לקנוץ", "עשוי")
        assertLeadsBelowSameLengthLead(buy, "לשנות", "לקנות")
        assertEquals(buy.suggestions.toString(), "לקנות", buy.autoCorrection)
    }

    @Test
    fun `a word only the wider margin brings in does not undo a close call the usual margin settles (#466)`() {
        // "בדתל" after "מסתגרת": "בדלת" (ת and ל swapped) scores within autoMargin of "בגלל" and
        // needs a whole slip fewer, so it goes in. "בשתל" (ש for ד, one slip) is within
        // sameLengthMargin only; judged in one pass with that margin it joined the close call,
        // "בדלת" no longer needed a whole slip more than it, and the typo stayed.
        val r = TestData.corrector("he", Corrector.Config(maxResults = 8)).correct("בדתל", "מסתגרת")
        assertTrue(r.suggestions.toString(), scoreOf(r, "בגלל") - scoreOf(r, "בשתל") > Corrector.Config().autoMargin)
        assertEquals(r.suggestions.toString(), "בדלת", r.autoCorrection)
        assertEquals("בדלת", he.correct("בדתל", "מסתגרת").autoCorrection)
        // From the corrector eval, with no context: "באוהל" (ל for ח) stayed as typed the same way.
        val noContext = TestData.corrector("he", withContext = false).correct("באוהח")
        assertEquals(noContext.suggestions.toString(), "באוהל", noContext.autoCorrection)
    }

    @Test
    fun `a same-length word with more slips still wins when context leads it clearly (#466)`() {
        // The user often writes "самый мощный": its lead grows past sameLengthSlipLead per slip.
        val corrector = TestData.corrector("ru", Corrector.Config(maxResults = 8))
        corrector.personal = PersonalModel("ru").apply { repeat(50) { learnWord("самый", "мощный") } }
        val r = corrector.correct("модныц", "самый")
        val slips = costOf(r, "мощный") - costOf(r, "модный")
        assertTrue(r.suggestions.toString(), scoreOf(r, "мощный") - scoreOf(r, "модный") > Corrector.Config().sameLengthSlipLead * slips)
        assertEquals(r.suggestions.toString(), "мощный", r.autoCorrection)
        // With no word before, "модный" leads by itself.
        assertEquals("модный", ru.correct("модныц").autoCorrection)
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

    // ------------------------------------------------------------ a short abbreviation in context (#508)

    private val ruAbbr by lazy { TestData.corrector("ru", withAbbreviations = true) }
    private val enAbbr by lazy { TestData.corrector("en", withAbbreviations = true) }

    @Test
    fun `a short abbreviation steps aside for a one-slip word the word before asks for (#508)`() {
        // After "что", "тв" is "ты" with в for ы (neighbours): it goes in, and "ТВ" stays one tap away.
        for (previous in listOf("что", BigramModel.START, "как")) {
            val r = ruAbbr.correct("тв", previous)
            assertEquals("$previous тв: ${r.suggestions}", "ты", r.autoCorrection)
            val others = r.suggestions.map { it.text }.filter { it != r.autoCorrection }
            assertEquals("$previous тв: ${r.suggestions}", "ТВ", others.first())
        }
        // The same in English: "un" after "is" is "in".
        assertEquals("in", enAbbr.correct("un", "is").autoCorrection)
    }

    @Test
    fun `a short abbreviation the word before does not argue against is written as such (#508)`() {
        // Alone, and after words that go with it ("по ТВ", "смотреть ТВ"), "тв" is the abbreviation.
        for (previous in listOf(null, "по", "смотреть")) {
            assertEquals("$previous тв", "ТВ", ruAbbr.correct("тв", previous).autoCorrection)
        }
        assertEquals("UN", enAbbr.correct("un").autoCorrection)
        assertEquals("ИИ", ruAbbr.correct("ии", "что").autoCorrection)
        // One of three letters or more is meant as typed, even where the word before prefers a word
        // one slip away ("i got", "to us").
        assertEquals("GPT", enAbbr.correct("gpt", "i").autoCorrection)
        assertEquals("USA", enAbbr.correct("usa", "to").autoCorrection)
    }

    // ------------------------------------------------------------ a short abbreviation at a sentence start (#605)

    @Test
    fun `at a sentence start the capital is no evidence for a short abbreviation (#605)`() {
        // One fix of "тв" to "ты" by hand is never trusted for a dictionary word (#498): it kept "тв",
        // and "ТВ" went in at the start of a sentence. "Ты", far more common there, goes in instead.
        val c = TestData.corrector("ru", withAbbreviations = true)
        c.personal = PersonalModel("ru").apply { learnFix("тв", "ты") }
        val r = c.correct("Тв", BigramModel.START, autoCapital = true)
        assertEquals("${r.suggestions}", "Ты", r.autoCorrection)
        assertEquals("${r.suggestions}", listOf("Ты", "ТВ"), r.suggestions.take(2).map { it.text })
        // Typed with Shift, the capital is the user's: this rule leaves the word alone, and the held-back
        // "ты" keeps "ТВ" out (#615), as "ты" itself would without the learned fix (#508).
        val shift = c.correct("Тв", BigramModel.START)
        assertNull("${shift.suggestions}", shift.autoCorrection)
        assertEquals("${shift.suggestions}", listOf("Ты", "ТВ"), shift.suggestions.take(2).map { it.text })
        // The same where nothing kept the word, and in English: "Un" there is "In".
        assertEquals("Ты", ruAbbr.correct("Тв", BigramModel.START, autoCapital = true).autoCorrection)
        assertEquals("In", enAbbr.correct("Un", BigramModel.START, autoCapital = true).autoCorrection)
    }

    @Test
    fun `a capital typed with Shift is the user's, so the abbreviation goes in (#605)`() {
        // With "Capitalize the start of sentences" off, the user's own Shift put the capital in.
        assertEquals("UN", enAbbr.correct("Un", BigramModel.START).autoCorrection)
        assertEquals("ИИ", ruAbbr.correct("Ии", BigramModel.START).autoCorrection)
        // The same request but for the Shift's source is not answered from the last one.
        assertEquals("In", enAbbr.correct("Un", BigramModel.START, autoCapital = true).autoCorrection)
        assertEquals("UN", enAbbr.correct("Un", BigramModel.START, autoCapital = false).autoCorrection)
    }

    @Test
    fun `without a context model nothing tells a sentence start, so the abbreviation goes in (#605)`() {
        // The words' overall frequency says nothing of a sentence start.
        val plain = TestData.corrector("en", withContext = false, withAbbreviations = true)
        assertEquals("UN", plain.correct("Un", BigramModel.START, autoCapital = true).autoCorrection)
        val ru = TestData.corrector("ru", withContext = false, withAbbreviations = true)
        assertEquals("ТВ", ru.correct("Тв", BigramModel.START, autoCapital = true).autoCorrection)
    }

    @Test
    fun `an abbreviation typed in capitals or away from a sentence start stays (#605)`() {
        val c = TestData.corrector("ru", withAbbreviations = true)
        c.personal = PersonalModel("ru").apply { learnFix("тв", "ты") }
        for (corrector in listOf(ruAbbr, c)) {
            for (typed in listOf("ТВ", "ИИ")) {
                val r = corrector.correct(typed, BigramModel.START, autoCapital = true)
                assertNull("$typed: ${r.suggestions}", r.autoCorrection)
                assertEquals(typed, Corrector.Kept.ABBREVIATION, r.kept)
            }
        }
        // Alone, where the case may be meant, and with a touch away from ы: at 0.25 of a key toward а,
        // "Ты" costs more than a correction of a word of two letters may (1.2); at 0.3 it is not found.
        assertEquals("ТВ", ruAbbr.correct("Тв").autoCorrection)
        for (dx in listOf(0.25f, 0.3f)) {
            val r = ruAbbr.correct("Тв", BigramModel.START, listOf(Touch(0f, 0f), Touch(dx, 0f)), autoCapital = true)
            assertEquals("$dx: ${r.suggestions}", "ТВ", r.autoCorrection)
        }
        // No word one key away is far more common: the abbreviation goes in.
        assertEquals("РФ", ruAbbr.correct("Рф", BigramModel.START, autoCapital = true).autoCorrection)
        assertEquals("AI", enAbbr.correct("Ai", BigramModel.START, autoCapital = true).autoCorrection)
        assertEquals("TV", enAbbr.correct("Tv", BigramModel.START, autoCapital = true).autoCorrection)
    }

    @Test
    fun `sentence case is a capital first letter at a sentence start (#605)`() {
        assertTrue(Corrector.isSentenceCase("Тв", BigramModel.START))
        assertFalse(Corrector.isSentenceCase("ТВ", BigramModel.START))
        assertFalse(Corrector.isSentenceCase("тв", BigramModel.START))
        assertFalse(Corrector.isSentenceCase("Тв", null))
        assertFalse(Corrector.isSentenceCase("Тв", "что"))
        assertFalse(Corrector.isSentenceCase("Т", BigramModel.START))
    }

    // ------------------------------------------------------------ a held-back learned fix and a short abbreviation (#615)

    /** The Russian corrector with abbreviations, after one fix of "тв" to "ты" by hand. */
    private fun ruAbbrAfterFix() = TestData.corrector("ru", withAbbreviations = true).also {
        it.personal = PersonalModel("ru").apply { learnFix("тв", "ты") }
    }

    @Test
    fun `a pick held back for a learned fix still keeps a short abbreviation out (#615)`() {
        // After "что" the corrector picks "ты" for "тв" (#508), but holds it back: one fix the user made
        // by hand is never trusted for a dictionary word (#498). "ТВ" went in in its place.
        val c = ruAbbrAfterFix()
        for (previous in listOf("что", "как")) {
            val r = c.correct("тв", previous)
            assertEquals("$previous тв: ${r.suggestions}", null, r.autoCorrection)
            // The held-back word leads the strip, the abbreviation right after it.
            assertEquals("$previous тв: ${r.suggestions}", listOf("ты", "ТВ"), r.suggestions.take(2).map { it.text })
        }
    }

    @Test
    fun `after a learned fix an abbreviation typed in capitals stays (#615)`() {
        val c = ruAbbrAfterFix()
        for (previous in listOf("что", null, BigramModel.START)) {
            val r = c.correct("ТВ", previous)
            assertNull("$previous ТВ: ${r.suggestions}", r.autoCorrection)
            assertEquals("$previous ТВ", Corrector.Kept.ABBREVIATION, r.kept)
        }
    }

    @Test
    fun `a learned fix alone leaves the sentence-start rule and the words that ask for the abbreviation as they were (#615)`() {
        // A model that learned the fix and nothing else.
        val c = ruAbbrAfterFix()
        // #605: with auto caps, "Тв" at a sentence start is "Ты", as before.
        assertEquals("Ты", c.correct("Тв", BigramModel.START, autoCapital = true).autoCorrection)
        // Where nothing picks "ты", nothing argues against the abbreviation (#508): with no word
        // before, and after a word that goes with it.
        for (previous in listOf(null, "по", "смотреть")) {
            assertEquals("$previous тв", "ТВ", c.correct("тв", previous).autoCorrection)
        }
    }

    @Test
    fun `with the word the fix taught counted, тв stays as typed alone and after по too (#615)`() {
        // Learning a fix also counts the word it put in (FinalEditLearner: learnWord). With "ты" counted,
        // the corrector picks it for a lone "тв" too ([commonNeighbour]), the fix holds it back (#498),
        // and the held-back pick keeps "ТВ" out: "тв" stays, "ты" and "ТВ" lead the strip.
        val c = TestData.corrector("ru", withAbbreviations = true)
        c.personal = PersonalModel("ru").apply { learnFix("тв", "ты"); learnWord(null, "ты") }
        // The same after words that go with the abbreviation ("по тв"): "ты" is picked there as well.
        for (previous in listOf(null, "по", "смотреть", "что")) {
            val r = c.correct("тв", previous)
            assertNull("$previous тв: ${r.suggestions}", r.autoCorrection)
            assertEquals("$previous тв: ${r.suggestions}", listOf("ты", "ТВ"), r.suggestions.take(2).map { it.text })
        }
    }

    @Test
    fun `a held-back pick does not keep out an abbreviation of three letters or more (#615)`() {
        // "i gpt": the corrector picks "got" (one slip), and a fix of "gpt" to "got" holds it back...
        // ("gpt" is rarer than 2 in a million: the user has written it too, or the fix would not hold
        // the pick back, #512.)
        val plain = TestData.corrector("en")
        plain.personal = PersonalModel("en").apply { learnFix("gpt", "got"); learnWord("i", "gpt") }
        assertEquals("got", TestData.corrector("en").correct("gpt", "i").autoCorrection)
        // Having written "gpt" alone still lets "got" in: the fix is what holds it back below.
        val wrote = TestData.corrector("en")
        wrote.personal = PersonalModel("en").apply { learnWord("i", "gpt") }
        assertEquals("got", wrote.correct("gpt", "i").autoCorrection)
        val held = plain.correct("gpt", "i")
        assertNull("${held.suggestions}", held.autoCorrection)
        assertEquals(Corrector.Kept.KNOWN, held.kept)
        // ...but one that long is typed on purpose (#508): "GPT" goes in as before.
        val c = TestData.corrector("en", withAbbreviations = true)
        c.personal = PersonalModel("en").apply { learnFix("gpt", "got"); learnWord("i", "gpt") }
        assertEquals("GPT", c.correct("gpt", "i").autoCorrection)
        // So it does after the fix alone, "gpt" never written (the pick is no longer held back, #512).
        val fixOnly = TestData.corrector("en", withAbbreviations = true)
        fixOnly.personal = PersonalModel("en").apply { learnFix("gpt", "got") }
        assertEquals("GPT", fixOnly.correct("gpt", "i").autoCorrection)
    }

    @Test
    fun `in English a held-back learned fix keeps a short abbreviation out too (#615)`() {
        val c = TestData.corrector("en", withAbbreviations = true)
        c.personal = PersonalModel("en").apply { learnFix("un", "in") }
        val r = c.correct("un", "is")
        assertNull("${r.suggestions}", r.autoCorrection)
        assertEquals("${r.suggestions}", listOf("in", "UN"), r.suggestions.take(2).map { it.text })
    }

    @Test
    fun `a held-back fix of another word is still held back (#615, #498)`() {
        // Only a short abbreviation steps aside: no abbreviation, and the pick stays held back as before.
        val c = TestData.corrector("ru", withAbbreviations = true)
        c.personal = PersonalModel("ru").apply { learnFix("это", "эту") }
        for (previous in listOf(null, "на", BigramModel.START)) {
            val r = c.correct("это", previous)
            assertEquals("$previous это: ${r.suggestions}", null, r.autoCorrection)
        }
    }

    // ------------------------------------------------------------ a known short word typed as meant (#523)

    @Test
    fun `a known short word is not completed on context alone (#523)`() {
        // "на сво" (debug log): "сво", a dictionary word, became "свой", read as the word with its last
        // letter lost because "на свой" is far more likely. After "с" it stayed.
        assertTrue(ru.isKnown("сво"))
        for (previous in listOf("на", "с")) {
            val r = ru.correct("сво", previous)
            assertNull("$previous сво: ${r.suggestions}", r.autoCorrection)
            assertEquals("$previous сво", Corrector.Kept.KNOWN, r.kept)
        }
        // One rule for every language: "the ide" is not "the idea", "המשטרה עצר" not "המשטרה עצרה".
        for ((c, previous, typed) in listOf(Triple(en, "the", "ide"), Triple(he, "המשטרה", "עצר"))) {
            assertTrue(typed, c.isKnown(typed))
            val r = c.correct(typed, previous)
            assertNull("$previous $typed: ${r.suggestions}", r.autoCorrection)
            assertEquals("$previous $typed", Corrector.Kept.KNOWN, r.kept)
        }
        // "and rim" was not "and rima", nor "מה שתו" "מה שתום": those names no longer lead there at all (#1119).
        for ((c, previous, typed) in listOf(Triple(en, "and", "rim"), Triple(he, "מה", "שתו"))) {
            assertTrue(typed, c.isKnown(typed))
            val r = c.correct(typed, previous)
            assertNull("$previous $typed: ${r.suggestions}", r.autoCorrection)
            assertEquals("$previous $typed", Corrector.Kept.TYPED, r.kept)
        }
    }

    @Test
    fun `a known word out of place is still read as a longer word with its last letter lost (#523, #110)`() {
        // "наша школ": the word before does not take a word in "ол" (the dictionary's "школ" is a
        // genitive plural). "the wor": "wor" is no more at home after "the" than "word" is.
        // "заключил пар": "пар" fits there, but "заключил" all but names "пари". Each is a dropped
        // last letter, and each is put right as before.
        assertEquals("школа", ru.correct("школ", "наша").autoCorrection)
        assertEquals("word", en.correct("wor", "the").autoCorrection)
        assertEquals("пари", ru.correct("пар", "заключил").autoCorrection)
    }

    @Test
    fun `the user's own words may still complete a known short word (#523)`() {
        // The user has written "на свой" before and never "на сво": their words, not the context alone, say so.
        val c = TestData.corrector("ru")
        val model = PersonalModel("ru")
        repeat(3) { model.learnWord("на", "свой") }
        c.personal = model
        assertEquals("свой", c.correct("сво", "на").autoCorrection)
        // Once they have written "на сво" as often, it stays.
        repeat(3) { model.learnWord("на", "сво") }
        assertNull(c.correct("сво", "на").autoCorrection)
    }

    @Test
    fun `the user's own words complete a known short word however often both pairs were written (#523)`() {
        // The pair bonus stops growing after some 40 uses: 100 times "на свой" and 50 times "на сво"
        // score alike, but the user still writes the longer pair twice as often.
        val c = TestData.corrector("ru")
        val model = PersonalModel("ru")
        repeat(100) { model.learnWord("на", "свой") }
        repeat(50) { model.learnWord("на", "сво") }
        c.personal = model
        assertEquals("свой", c.correct("сво", "на").autoCorrection)
    }

    // ------------------------------------------------------------ a lost last letter (#110)

    @Test
    fun `a dictionary word with its last letter lost is read as the longer word in context (#110)`() {
        // "теб", "понравилс" and "wil" are dictionary words (subtitle typos), and the longer word is
        // among their most frequent completions, so it was never read as the word with its last
        // letter lost: only a word the search found as a correction ("the wor" -> "word") was.
        for ((c, words, meant) in listOf(
            Triple(ru, "у теб", "тебя"), Triple(ru, "видеть теб", "тебя"),
            Triple(ru, "тебе понравилс", "понравился"), Triple(en, "i wil", "will"),
        )) {
            val (previous, typed) = words.split(' ')
            assertTrue(typed, c.isKnown(typed))
            val r = c.correct(typed, previous)
            assertEquals("$words: ${r.suggestions}", meant, r.autoCorrection)
        }
        // With no word before, a dictionary word stays as typed.
        assertNull(ru.correct("теб").autoCorrection)
    }

    // ------------------------------------------------------------ a completion's untyped ending (#576)

    @Test
    fun `a letter never typed earns a completion no lead over the word of the typed length (#576)`() {
        // Phone log 2026-12-18: "клпвиаьур" after "обычных" (genitive plural), the touches on п and
        // ь leaning towards а and т. "клавиатур" (nine letters, as typed, and the genitive plural)
        // and "клавиатуры" (a tenth letter never typed) read the nine keys at the same cost. The
        // user writes "клавиатуры" often, and its ending, priced as a word still being typed, made
        // it lead by more than autoMargin: it went in, and the user put back "клавиатур".
        val c = TestData.corrector("ru")
        c.personal = PersonalModel("ru").apply { repeat(5) { learnWord(null, "клавиатуры") } }
        val lean = Touch(-0.45f, 0f)
        val touches = listOf(null, null, lean, null, null, null, lean, null, null)
        val r = c.correct("клпвиаьур", "обычных", touches)
        val longer = r.suggestions.first { it.text == "клавиатуры" }
        val typedLength = r.suggestions.first { it.text == "клавиатур" }
        assertEquals(r.suggestions.toString(), Corrector.Kind.COMPLETION, longer.kind)
        assertEquals(r.suggestions.toString(), longer.cost, typedLength.cost, 1e-9)
        assertTrue(r.suggestions.toString(), longer.score - typedLength.score > Corrector.Config().autoMargin)
        assertEquals(r.suggestions.toString(), "клавиатур", r.autoCorrection)
        // With no word before too: the typed length decides between the two.
        assertEquals("клавиатур", c.correct("клпвиаьур", null, touches).autoCorrection)
        // A form the word before clearly asks for still goes in: "на" takes the prepositional.
        assertEquals("клавиатуре", c.correct("клпвиаьур", "на", touches).autoCorrection)
    }

    // ------------------------------------------------------------ a name typed in lower case (#464)

    private val ruNames by lazy { TestData.corrector("ru", withNames = true) }
    private val enNames by lazy { TestData.corrector("en", withNames = true) }

    @Test
    fun `a name typed in lower case inside a sentence gives way to the common word one key away (#464)`() {
        // "Ну зоя" (debug log): the dictionary has "зоя" only as the name Зоя, and "зря" (р for о,
        // neighbours) scored higher after "ну", but the name was kept as a word typed on purpose. With
        // the touch on о towards р, as on the phone, and without touches.
        for (touches in listOf(null, listOf(null, Touch(-0.6f, 0f), null))) {
            val r = ruNames.correct("зоя", "ну", touches)
            assertEquals(r.suggestions.toString(), "зря", r.autoCorrection)
        }
        // English: "Jim" is a name only; "him" (h for j, neighbours) after "to" ("Jim" before).
        val jim = enNames.correct("jim", "to")
        assertEquals(jim.suggestions.toString(), "him", jim.autoCorrection)
    }

    @Test
    fun `a name stays at a sentence start, with its capital, or once kept in lower case (#464)`() {
        // At a sentence's start every word may have been typed without Shift: judged as before.
        assertEquals("Jim", enNames.correct("jim", BigramModel.START).autoCorrection)
        // A capital inside a sentence: the name was meant (#108).
        assertNull(ruNames.correct("Зоя", "ну").autoCorrection)
        assertNull(enNames.correct("Jim", "to").autoCorrection)
        // The user kept the lower-case word before (an undo): it stays, the name only offered.
        for ((lang, typed, previous) in listOf(Triple("ru", "зоя", "ну"), Triple("en", "jim", "to"))) {
            val c = TestData.corrector(lang, withNames = true)
            c.addUserWord(typed, WordSource.UNDO)
            val r = c.correct(typed, previous)
            assertNull(r.suggestions.toString(), r.autoCorrection)
        }
    }

    @Test
    fun `with Capitalize names off a name typed in lower case stays as typed (#464)`() {
        // Off, every word stays in the case typed (#370): a name in lower case is the user's choice.
        for ((lang, typed, previous) in listOf(Triple("ru", "зоя", "ну"), Triple("en", "jim", "to"))) {
            val c = TestData.corrector(lang, withNames = true)
            c.capitalizeNames = false
            val r = c.correct(typed, previous)
            assertNull(r.suggestions.toString(), r.autoCorrection)
            assertEquals(Corrector.Kept.TYPED, r.kept)
        }
    }

    @Test
    fun `only a name that is no ordinary word gives way, and only to an ordinary word that leads (#464)`() {
        // Also an ordinary word ("Rex ?", "Иуда ?" in the lists): judged as any dictionary word. As
        // names only they would give way to "red" and "туда", one key away and higher there.
        assertNull(enNames.correct("rex", "the").autoCorrection)
        assertNull(ruNames.correct("иуда", "ну").autoCorrection)
        val rexOnly = TestData.corrector("en", names = ProperNouns(listOf(ProperNouns.Entry("Rex", ambiguous = false))))
        assertEquals("red", rexOnly.correct("rex", "the").autoCorrection)
        val iudaOnly = TestData.corrector("ru", names = ProperNouns(listOf(ProperNouns.Entry("Иуда", ambiguous = false))))
        assertEquals("туда", iudaOnly.correct("иуда", "ну").autoCorrection)
        // Two letters are one slip from too many words: "mr" is "Mr", not "me".
        assertEquals("Mr", enNames.correct("mr", "with").autoCorrection)
        // No word one key away scores higher: the name gets its capital, as before.
        val paris = enNames.correct("paris", "to")
        assertEquals("Paris", paris.autoCorrection)
        assertTrue(paris.capitalized)
        // The word one key away is a name only too: "tim" is not "tom" (Tom), but would be were "tom" a word. After "whether":
        // the pairs have Tom no more often than ordinary text has (#1119), so not after "but".
        assertEquals("Tim", enNames.correct("tim", "whether").autoCorrection)
        val names = TestData.properNouns("en")
        val noTom = TestData.corrector("en", names = ProperNouns(listOf("Tim", "Jim").map { ProperNouns.Entry(it, ambiguous = false) }))
        assertTrue(names.isName("tom"))
        assertEquals("tom", noTom.correct("tim", "whether").autoCorrection)
    }

    @Test
    fun `however bold the setting a name gives way only to a word that scores higher (#464)`() {
        // Strong autocorrection, and the most boldness the corrector learns: the bar drops, but never
        // below the name's own score. "vary" and "tiny" (one key away) score lower than "gary" and
        // "tony" there; "зря" and "him" score higher than "зоя" and "jim".
        val bolder = listOf<Pair<String, (Corrector, String) -> Unit>>(
            "default" to { _, _ -> },
            "strong" to { c, _ -> c.strength = AutocorrectStrength.STRONG.boldness },
            // Every typo left alone that the user fixed makes the keyboard bolder, up to 1.5.
            "learned" to { c, lang -> c.personal = PersonalModel(lang).apply { repeat(20) { learnMissedCorrection() } } },
        )
        for ((how, setUp) in bolder) {
            val en = TestData.corrector("en", withNames = true).also { setUp(it, "en") }
            val ru = TestData.corrector("ru", withNames = true).also { setUp(it, "ru") }
            for ((typed, previous, want) in listOf(
                Triple("gary", "to", "Gary"), Triple("tony", "the", "Tony"), Triple("jim", "to", "him"),
            )) {
                val r = en.correct(typed, previous)
                assertEquals("$how $previous $typed ${r.suggestions}", want, r.autoCorrection)
            }
            val r = ru.correct("зоя", "ну")
            assertEquals("$how ну зоя ${r.suggestions}", "зря", r.autoCorrection)
        }
    }

    @Test
    fun `a name stays when another word one slip away comes within the one-slip lead (#464)`() {
        // After "ну" "зря" leads "зов" (я for в, one slip) by about 4.1: a lead asked above that
        // keeps the name (with its capital, as before), one below lets "зря" in.
        val strict = TestData.corrector("ru", Corrector.Config(oneSlipLead = 4.5), withNames = true)
        assertEquals("Зоя", strict.correct("зоя", "ну").autoCorrection)
        val loose = TestData.corrector("ru", Corrector.Config(oneSlipLead = 3.5), withNames = true)
        assertEquals("зря", loose.correct("зоя", "ну").autoCorrection)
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
        for ((c, typed, meant) in listOf(Triple(en, "sevin", "seven"), Triple(en, "dovelop", "develop"), Triple(he, "ענחנו", "אנחנו"))) {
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
        // "спасибо" (о and а three keys apart) leads by 5.8, under farSubLead: by the keys alone it
        // is offered first, and the typed word stays (by key distance the correction costs too much).
        val keysOnly = TestData.corrector("ru", slips = SpellingSlips.EMPTY)
        val sposibo = keysOnly.correct("спосибо")
        assertEquals(sposibo.suggestions.toString(), "спасибо", sposibo.suggestions.first().text)
        assertNull(sposibo.autoCorrection)
        // An unstressed "а" written "о" is a slip of spelling, not of the finger (#497): it goes in.
        assertEquals("спасибо", ru.correct("спосибо").autoCorrection)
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
    fun `a two-letter slip after a word in another language is fixed when the user types the common word (#657)`() {
        // Seen on the phone: "ге" after the English "keys" (no context: the pair data has no "keys")
        // was kept; the user then typed "не" by hand. The user types "не": fixed, also after undos (#647).
        val types = TestData.corrector("ru")
        val model = PersonalModel("ru").apply { repeat(20) { learnWord(null, "не") } }
        types.personal = model
        assertEquals("не", types.correct("ге", "keys").autoCorrection)
        assertEquals("не", types.correct("ге", null).autoCorrection)
        model.learnRejectedCorrection()
        assertEquals("не", types.correct("ге", "keys").autoCorrection)
        // One fix of it by hand is enough: learning a fix also counts the word it put in (FinalEditLearner).
        val fixed = TestData.corrector("ru")
        fixed.personal = PersonalModel("ru").apply { learnFix("ге", "не"); learnWord(null, "не") }
        assertEquals("не", fixed.correct("ге", "keys").autoCorrection)
        // Without the user's words, a two-letter word stays with no context (#244, #512).
        assertNull(ru.correct("ге", "keys").autoCorrection)
        // Two-letter words typed on purpose stay: one the user has written, and any other rare one.
        model.learnWord("keys", "ге")
        assertNull(types.correct("ге", "keys").autoCorrection)
        assertNull(types.correct("фа", "keys").autoCorrection)
    }

    @Test
    fun `an undone fix of another word does not keep a rare word the user's words point away from (#647)`() {
        // Seen on the phone: "таи" with no word before it (the start of a message) stayed, while
        // after a word it went in as "там". A fix of another word undone that day had made the
        // user's boldness negative, and that alone kept every rare word one key from a common one.
        val c = TestData.corrector("ru")
        val model = PersonalModel("ru").apply { repeat(5) { learnWord(null, "там") } }
        c.personal = model
        assertEquals("там", c.correct("таи").autoCorrection)
        model.learnRejectedCorrection()
        assertEquals("там", c.correct("таи").autoCorrection)
        assertEquals("там", c.correct("таи", BigramModel.START).autoCorrection)
        repeat(4) { model.learnRejectedCorrection() }
        assertEquals("там", c.correct("таи").autoCorrection)
        // The gentle setting still keeps it (#244), and so does the user having written it (#108).
        c.strength = AutocorrectStrength.GENTLE.boldness
        assertNull(c.correct("таи").autoCorrection)
        c.strength = AutocorrectStrength.NORMAL.boldness
        model.learnWord(null, "таи")
        assertNull(c.correct("таи").autoCorrection)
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
    fun `a very rare dictionary word gives way to a far more common one a slip away in context (#512)`() {
        // "кхал" (32 in the corpus, 0.21 in a million) for "ехал" (2079): к and е are neighbours, and
        // "ехал" is far likelier after "Сейчас". No word of the user's is needed for a word this rare.
        val khal = ru.correct("кхал", "Сейчас")
        assertEquals(khal.suggestions.toString(), "ехал", khal.autoCorrection)
        // The same in English: "ber" after "in" is "her".
        assertEquals("her", en.correct("ber", "in").autoCorrection)
        // The start of a message or sentence is read as a word before: "Кхал" there is "Ехал".
        assertEquals("Ехал", ru.correct("Кхал", BigramModel.START).autoCorrection)
        // With no word before to read it after (a comma before it, or a word the dictionary lacks),
        // it is only offered first.
        val alone = ru.correct("кхал")
        assertNull(alone.autoCorrection)
        assertEquals(alone.suggestions.toString(), "ехал", alone.suggestions.first().text)
        // Where the word pair data has the rare word after the word before, the common word must be
        // 20 times as likely there: "я пожарил" (fried) stays, though "подарил" is 6 times as likely.
        assertNull(ru.correct("пожарил", "я").autoCorrection)
        assertNull(en.correct("retch", "to").autoCorrection)
        // Two letters are one slip from many words: "ое" (0.17 in a million) after "мы" is no "он".
        assertNull(ru.correct("ое", "мы").autoCorrection)
        assertNull(en.correct("ws", "so").autoCorrection)
        // Personal suggestions off: never, as #244 (the user's words that keep a word are not read).
        val off = TestData.corrector("ru")
        off.usePersonal = false
        assertNull(off.correct("кхал", "Сейчас").autoCorrection)
        // A word the user has written before, or kept as typed, stays; so does a likely name.
        val wrote = TestData.corrector("ru")
        wrote.personal = PersonalModel("ru").apply { learnWord("сейчас", "кхал") }
        assertNull(wrote.correct("кхал", "Сейчас").autoCorrection)
        val kept = TestData.corrector("ru")
        kept.addUserWord("кхал")
        assertNull(kept.correct("кхал", "Сейчас").autoCorrection)
        assertNull(ru.correct("Кхал", "сейчас").autoCorrection)
        // Gentle autocorrect keeps it.
        val gentle = TestData.corrector("ru")
        gentle.strength = AutocorrectStrength.GENTLE.boldness
        assertNull(gentle.correct("кхал", "Сейчас").autoCorrection)
        // Rare words that are not that rare stay without the user's words (#244): "ана" (5.5 in a
        // million) for "ага", and in English and Hebrew.
        assertNull(ru.correct("ана", "и").autoCorrection)
        assertNull(ru.correct("Ана", BigramModel.START).autoCorrection)
        assertNull(en.correct("ate", "i").autoCorrection)
        assertNull(he.correct("מושא", "את").autoCorrection)
    }

    @Test
    fun `a fix by hand of a rare word to the word one key away is not held back (#512, #498)`() {
        // "ге" (rare: under 2 in a million) for "не" (г and н are neighbours) after "я": the corrector
        // picks "не", but one fix of "ге" to "не" by hand held it back as for any dictionary word
        // (#498), and "ге" stayed.
        val c = TestData.corrector("ru")
        c.personal = PersonalModel("ru").apply { learnFix("ге", "не") }
        val ge = c.correct("ге", "я")
        assertEquals(ge.suggestions.toString(), "не", ge.autoCorrection)
        // The same for "кхал" fixed to "ехал" by hand.
        val khal = TestData.corrector("ru")
        khal.personal = PersonalModel("ru").apply { learnFix("кхал", "ехал") }
        assertEquals("ехал", khal.correct("кхал", "Сейчас").autoCorrection)
        // A word the user has also written stays held back, and so do words less rare: "тв" (16 in a
        // million) after a fix to "ты" (#615), and a fix of another word ("это" to "эту").
        val wrote = TestData.corrector("ru")
        wrote.personal = PersonalModel("ru").apply { learnFix("ге", "не"); learnWord("я", "ге") }
        assertNull(wrote.correct("ге", "я").autoCorrection)
        val tv = TestData.corrector("ru")
        tv.personal = PersonalModel("ru").apply { learnFix("тв", "ты") }
        assertNull(tv.correct("тв", "что").autoCorrection)
        val eto = TestData.corrector("ru")
        eto.personal = PersonalModel("ru").apply { learnFix("это", "эту") }
        assertNull(eto.correct("это", "на").autoCorrection)
    }

    // ------------------------------------------------------------ correctly typed words are kept (#108)

    @Test
    fun `an all-caps word of two letters or more is never auto-corrected (#108)`() {
        // "GOP" became "GO" (or "TOP"): an acronym. The corrections are still offered, in capitals.
        val gop = en.correct("GOP")
        assertNull(gop.suggestions.toString(), gop.autoCorrection)
        assertEquals(Corrector.Kept.NAME, gop.kept)
        assertTrue(gop.suggestions.toString(), gop.suggestions.any { it.text == "GO" || it.text == "TOP" })
        assertNull(en.correct("GOP", BigramModel.START).autoCorrection)
        // Even a clear typo in capitals: the word is offered, not put in.
        assertNull(ru.correct("ПРИВКТ").autoCorrection)
        assertTrue(Corrector.isAcronym("GOP"))
        assertTrue(Corrector.isAcronym("ПК"))
        assertEquals(false, Corrector.isAcronym("I"))
        assertEquals(false, Corrector.isAcronym("Gop"))
        assertEquals(false, Corrector.isAcronym("שלום"))
    }

    @Test
    fun `a capitalised word inside a sentence is kept unless the typo is obvious (#108)`() {
        // "Осакой" (a city) after "с" became "Собакой", two edits away. The places of #731 made it a
        // known word, kept as typed.
        val osaka = ru.correct("Осакой", "с")
        assertEquals(true, osaka.typedIsKnown)
        assertNull(osaka.suggestions.toString(), osaka.autoCorrection)
        // An unknown word of the same shape, two edits from a frequent one ("Такой": a letter more, one
        // changed): a likely name stays, and the word is offered.
        val unknown = ru.correct("Оракой", "с")
        assertEquals(false, unknown.typedIsKnown)
        assertNull(unknown.suggestions.toString(), unknown.autoCorrection)
        assertEquals(Corrector.Kept.NAME, unknown.kept)
        assertEquals(unknown.suggestions.toString(), "Такой", unknown.suggestions.first().text)
        // A dictionary word with a capital inside a sentence is meant as typed.
        assertNull(en.correct("Fur", "for").autoCorrection)
        // Obvious: an unknown word one edit from a word that leads every other reading by nameLead.
        assertEquals("Привет", ru.correct("Привкт", "и").autoCorrection)
        assertEquals("Hello", en.correct("Hrllo", "the").autoCorrection)
        // The same typo with nameLead out of reach: offered, not put in.
        val strict = TestData.corrector("en", Corrector.Config(nameLead = 100.0)).correct("Hrllo", "the")
        assertNull(strict.autoCorrection)
        assertEquals(Corrector.Kept.NAME, strict.kept)
        assertEquals("Hello", strict.suggestions.first().text)
        // At the start of a sentence every word has a capital: judged as usual.
        assertEquals("Hello", en.correct("Hrllo", BigramModel.START).autoCorrection)
    }

    @Test
    fun `an unknown word with a capital after an unknown name is the rest of that name (#1261)`() {
        val ruNames = TestData.corrector("ru", withNames = true)
        val enNames = TestData.corrector("en", withNames = true)
        for ((c, first, typed) in listOf(Triple(ruNames, "Зорблат", "Привкт"), Triple(enNames, "Zorblat", "Hrllo"))) {
            val r = c.correct(typed, first)
            assertNull("$first $typed", r.autoCorrection)
            assertEquals(Corrector.Kept.NAME, r.kept)
            assertTrue("offered: ${r.suggestions}", r.suggestions.first().text in listOf("Привет", "Hello"))
        }
        // A name of the list is still put in.
        assertEquals("Москва", ruNames.correct("Москаа", "Зорблат").autoCorrection)
        assertEquals("London", enNames.correct("Londom", "Zorblat").autoCorrection)
        // Nothing but an unknown word with a capital, in the same letters and the same sentence, is such a name.
        for (before in listOf("и", "Всем", "зорблат", "ЗОРБЛАТ", "Zorblat", BigramModel.START, null)) {
            assertEquals("$before", "Привет", ruNames.correct("Привкт", before).autoCorrection)
        }
        // Nor is a name that the list keeps only for a capital typed by hand ("Вове ^", #743): it is known.
        for (before in listOf("Вове", "Васе")) {
            assertEquals(before, false, ruNames.isKnown(before))
            assertEquals(before, "Привет", ruNames.correct("Привкт", before).autoCorrection)
        }
        // A word in lower case after the name is an ordinary one.
        assertEquals("привет", ruNames.correct("привкт", "Зорблат").autoCorrection)
    }

    @Test
    fun `a typo in a text written in capitals is put right in capitals (#1262)`() {
        assertEquals("ПРИВЕТ", ru.correct("ПРИВКТ", "ВСЕМ").autoCorrection)
        assertEquals("ГРЕЮТСЯ", ru.correct("ГРКЮТСЯ", "ДЕТИ").autoCorrection)
        assertEquals("HELLO", en.correct("HRLLO", "SAY").autoCorrection)
        assertEquals("HAPPY", en.correct("HAPPU", "VERY").autoCorrection)
        // A word in capitals between ordinary ones, at a sentence start, or after an unknown one in capitals stays.
        for (before in listOf("всем", "Всем", "ЗРКВ", BigramModel.START, null)) assertNull("$before", ru.correct("ПРИВКТ", before).autoCorrection)
        for (before in listOf("say", "Say", "NVDQ", BigramModel.START, null)) assertNull("$before", en.correct("HRLLO", before).autoCorrection)
        // A word of one letter tells nothing of capitals: "I" always has one, "Я" at the start of a sentence.
        for (before in listOf("Я", "И")) assertNull(before, ru.correct("ПРИВКТ", before).autoCorrection)
        for (before in listOf("I", "A")) assertNull(before, en.correct("HRLLO", before).autoCorrection)
        // Abbreviations stay, known and short unknown ones, also inside such a text and two in a row.
        for ((before, typed) in listOf("НАШ" to "СНИЛС", "НАШ" to "ГРКЗ", "НАШ" to "ЗРКВ", "ЗРКВ" to "ГРКЗ")) assertNull(typed, ru.correct(typed, before).autoCorrection)
        for ((before, typed) in listOf("THE" to "GOP", "THE" to "NRAA", "THE" to "NASDAQ", "NRA" to "NVDA")) assertNull(typed, en.correct(typed, before).autoCorrection)
    }

    /** "US", "IT", "ВОЗ" are ordinary words too, but written in capitals in any text. */
    @Test
    fun `an abbreviation that is a word too is no proof of a text in capitals (#1262)`() {
        val enFull = TestData.corrector("en", withAbbreviations = true, withNames = true)
        val ruFull = TestData.corrector("ru", withAbbreviations = true, withNames = true)
        for (before in listOf("US", "IT", "WHO", "AIDS")) {
            assertTrue(before, enFull.isOrdinaryWord(before))
            assertNull(before, enFull.correct("HRLLO", before).autoCorrection)
        }
        for (before in listOf("ВОЗ", "ИП", "УК")) {
            assertTrue(before, ruFull.isOrdinaryWord(before))
            assertNull(before, ruFull.correct("ПРИВКТ", before).autoCorrection)
        }
        // A text really in capitals: "THIS IS WROGN", "ВОТ ТАК ПРИВКТ".
        assertEquals("WRONG", enFull.correct("WROGN", "IS").autoCorrection)
        assertEquals("ПРИВЕТ", ruFull.correct("ПРИВКТ", "ТАК").autoCorrection)
    }

    @Test
    fun `a dictionary word is not replaced by a correction that scores lower (#108)`() {
        // "логи" after "а": "они" (-13.2) scored lower than the typed word read as a word of its own
        // (-10.7), and a bold setting let the context replace it. It never does now.
        val c = TestData.corrector("ru")
        c.strength = AutocorrectStrength.STRONG.boldness
        val logi = c.correct("логи", "а")
        assertTrue(logi.typedIsKnown)
        assertTrue(logi.suggestions.toString(), logi.suggestions.first { it.text == "они" }.score < logi.typedScore)
        assertNull(logi.suggestions.toString(), logi.autoCorrection)
        // However bold the setting, the context bar cannot drop under keeping the typed word: "чего"
        // (one edit from "его" after "и") scores lower than the typed word's own reading.
        val bold = TestData.corrector("ru")
        bold.strength = 40.0
        val ego = bold.correct("его", "и")
        assertTrue(ego.suggestions.toString(), ego.suggestions.first { it.text == "чего" }.score < ego.typedScore)
        assertNull(ego.suggestions.toString(), ego.autoCorrection)
        assertEquals(Corrector.Kept.KNOWN, ego.kept)
        // "fur" after "for": "four" is one letter more and far more common there (it led the typed
        // word in context by 5.25), but not by realWordMargin.
        val fur = en.correct("fur", "for")
        assertNull(fur.suggestions.toString(), fur.autoCorrection)
        assertTrue(fur.suggestions.toString(), fur.suggestions.any { it.text == "four" })
        // A real typo of one real word into another still gives way to a clear context.
        assertEquals("привет", ru.correct("приет", "всем").autoCorrection)
    }

    @Test
    fun `a dictionary word two edits from the correction needs a clear win (#108)`() {
        // "они" is two edits from "логи": context alone does not swap them.
        assertEquals(false, Corrector.isOneEdit("логи", "они"))
        assertNull(ru.correct("логи", "а").autoCorrection)
        // "todd" after "have": "to" (two letters fewer) wins the context by more than realWordMargin,
        // but not by realWordFarLead on top of it. Without that extra lead it would be replaced.
        assertEquals(false, Corrector.isOneEdit("todd", "to"))
        val todd = en.correct("todd", "have")
        assertNull(todd.suggestions.toString(), todd.autoCorrection)
        assertEquals(Corrector.Kept.KNOWN, todd.kept)
        assertEquals("to", TestData.corrector("en", Corrector.Config(realWordFarLead = 0.0)).correct("todd", "have").autoCorrection)
    }

    @Test
    fun `a hebrew prefix letter added or dropped is not a correction of a dictionary word (#108)`() {
        // "הישיבה" after "מקומות" became "ישיבה": both are words, the article dropped. "ישיבה" leads
        // in context by 5.4; with the margin it had then (5) only the prefix rule keeps the word.
        assertNull(he.correct("הישיבה", "מקומות").autoCorrection)
        val r = TestData.corrector("he", Corrector.Config(realWordMargin = 5.0)).correct("הישיבה", "מקומות")
        assertTrue(r.typedIsKnown)
        assertEquals(r.suggestions.toString(), "ישיבה", r.suggestions.first().text)
        assertNull(r.suggestions.toString(), r.autoCorrection)
        assertEquals(Corrector.Kept.KNOWN, r.kept)
        // "חלו" at the start of a message became "לו" or "החלו".
        assertNull(he.correct("חלו", BigramModel.START).autoCorrection)
    }

    @Test
    fun `a typo in a hebrew word with a prefix the dictionary lacks with it is put right (#504)`() {
        // The dictionary has "מרגרינה" but not "במרגרינה"; the typo had no candidate at all. More in HebrewPrefixTest.
        val r = he.correct("במרגרינב", "השתמשה")
        assertEquals(r.suggestions.toString(), "במרגרינה", r.autoCorrection)
        assertEquals("במרגרינה", r.suggestions.first().text)
        assertNull(he.correct("במרגרינה", "השתמשה").autoCorrection)
    }

    @Test
    fun `one edit is one letter typed for another, left out, added, or two swapped (#108)`() {
        assertTrue(Corrector.isOneEdit("hrllo", "hello"))
        assertTrue(Corrector.isOneEdit("fur", "four"))
        assertTrue(Corrector.isOneEdit("fourr", "four"))
        assertTrue(Corrector.isOneEdit("teh", "the"))
        assertEquals(false, Corrector.isOneEdit("осакой", "собакой"))
        assertEquals(false, Corrector.isOneEdit("abc", "bca"))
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
        val hebrew = Inflections(Lexicon.build(emptyMap()), LanguageRules.builtIn("he").finalForms)
        assertEquals("מלך", hebrew.join("מלכ", ""))
        assertEquals("מלכים", hebrew.join("מלך", "ים"))
        val russian = Inflections(Lexicon.build(emptyMap()), LanguageRules.builtIn("ru").finalForms)
        assertEquals("хризантема", russian.join("хризантем", "а"))
        // A language without final forms joins its letters as they are.
        assertEquals("מלכ", Inflections(Lexicon.build(emptyMap())).join("מלכ", ""))
    }

    // ------------------------------------------------------------ space errors

    @Test
    fun `glued words are split`() {
        assertEquals("привет как", ru.correct("приветкак").autoCorrection)
        assertEquals("hello world", en.correct("helloworld").autoCorrection)
        assertEquals("сюда бы", ru.correct("сюдабы").autoCorrection)
        assertEquals("of the", en.correct("ofthe").autoCorrection)
        assertEquals("תודה רבה", he.correct("תודהרבה").autoCorrection)
        // Below one per million, but distinctive enough to identify by its letters (#397).
        assertEquals("дочка пианистка", ru.correct("дочкапианистка").autoCorrection)
    }

    @Test
    fun `a rare word that only barely reads as two words stays whole (#551)`() {
        // "activewear" is no dictionary word, and the word pair data never has "active wear": the
        // split led keeping the word by 0.05.
        val r = en.correct("activewear")
        assertNull(r.toString(), r.autoCorrection)
        assertEquals(Corrector.Kept.UNPAIRED_SPLIT, r.kept)
        // Still offered first: one tap puts the space in.
        assertEquals(r.toString(), "active wear", r.suggestions.first().text)
    }

    @Test
    fun `a split the word pair data never has must lead keeping the typed word (#551)`() {
        // A word of one letter is common, as most are ("e" here).
        val lexicon = Lexicon.build(mapOf("kormidan" to 2000L, "owel" to 2000L, "e" to 100_000L, "a" to 1_000_000L))
        val geometry = TestData.geometry("en")
        val model = CharModel.train(lexicon.words())
        // The out-of-dictionary prior is set so that the typed word scores [typedOverSplit] above the split.
        fun corrector(split: String, pairs: String, typedOverSplit: Double): Corrector {
            val bigrams = BigramModel.load(pairs.reader().buffered(), lexicon)
            val typed = split.replace(" ", "")
            val found = Corrector(lexicon, geometry, Corrector.Config(), model, bigrams = bigrams).correct(typed)
                .suggestions.first { it.kind == Corrector.Kind.SPLIT }
            assertEquals(split, found.text)
            val config = Corrector.Config(oovLogPrior = found.score + typedOverSplit - model.logProb(typed))
            return Corrector(lexicon, geometry, config, model, bigrams = bigrams)
        }
        val lead = Corrector.Config().unpairedSplitLead
        val split = "kormidan owel"
        // The word pair data has other pairs, never these two together: a narrow lead keeps the word.
        val narrow = corrector(split, "a kormidan\t5", typedOverSplit = -lead / 2).correct("kormidanowel")
        assertNull(narrow.toString(), narrow.autoCorrection)
        assertEquals(Corrector.Kept.UNPAIRED_SPLIT, narrow.kept)
        assertEquals(narrow.toString(), split, narrow.suggestions.first().text)
        // A clear lead still splits, and so does a narrow one for a pair the data has.
        assertEquals(split, corrector(split, "a kormidan\t5", typedOverSplit = -lead - 0.3).correct("kormidanowel").autoCorrection)
        assertEquals(split, corrector(split, "kormidan owel\t5", typedOverSplit = -lead / 2).correct("kormidanowel").autoCorrection)
        // A word of one letter is a missed space far more often than a word's ending.
        assertEquals("kormidan e", corrector("kormidan e", "a kormidan\t5", typedOverSplit = -lead / 2).correct("kormidane").autoCorrection)
    }

    @Test
    fun `a common word cannot carry a very rare split half (#397)`() {
        // Taps away from the neighbouring keys for "שהיא" and "זהיר" put the split first.
        val touches = listOf(Touch(0f, 0.35f), null, Touch(0.35f, 0f), Touch(0.35f, 0f))
        for (corrector in listOf(he, TestData.corrector("he", withContext = false))) {
            val result = corrector.correct("זהחא", touches = touches)
            assertNull("זהחא: ${result.suggestions}", result.autoCorrection)
            assertEquals(Corrector.Kept.RARE_SPLIT, result.kept)
            assertTrue(result.suggestions.any { it.text == "זה חא" && it.kind == Corrector.Kind.SPLIT })
        }
    }

    @Test
    fun `either rare half needs support for the pair (#397)`() {
        val lexicon = Lexicon.build(mapOf("hello" to 2_000_000L, "world" to 1L))
        val geometry = TestData.geometry("en")
        val pairs = BigramModel.load("hello world\t2".reader().buffered(), lexicon)
        val corrector = Corrector(lexicon, geometry, bigrams = pairs)
        assertEquals("hello world", corrector.correct("helloworld").autoCorrection)
        assertEquals(Corrector.Kept.RARE_SPLIT, corrector.correct("worldhello").kept)
        // A letter hit instead of Space goes through the same check.
        assertEquals(Corrector.Kept.RARE_SPLIT, corrector.correct("worldbhello").kept)
        assertEquals("hello world", corrector.correct("hellobworld").autoCorrection)
        corrector.personal = PersonalModel("en").apply { repeat(2) { learnFix("worldhello", "world hello") } }
        assertEquals("world hello", corrector.correct("worldhello").autoCorrection)
    }

    @Test
    fun `an unknown prefixed word is not split at its prefix (#369)`() {
        // Made-up words of a prefix that is also a word (a preposition) and a known verb: the
        // dictionary lacks them, and the word pair data never has the verb right after the
        // preposition. The split is offered, not put in.
        for ((c, typed, split) in listOf(
            Triple(ru, "надсказал", "над сказал"),
            Triple(ru, "безхотел", "без хотел"),
            Triple(en, "overwanted", "over wanted"),
            Triple(en, "underasked", "under asked"),
        )) {
            val r = c.correct(typed, BigramModel.START)
            assertEquals(false, r.typedIsKnown)
            assertNull("$typed: ${r.suggestions}", r.autoCorrection)
            // Read in context (#293), a split after a word it never follows may already score
            // too low to replace the word (#384); either way it stays.
            assertTrue("$typed: ${r.kept}", r.kept == Corrector.Kept.PREFIXED || r.kept == Corrector.Kept.TYPED)
            assertTrue("$typed: ${r.suggestions}", r.suggestions.any { it.text == split })
        }
        // Glued words that are a common pair still split, the first one a prefix word or not, and so
        // does a word after a one-letter word.
        assertEquals("не знал", ru.correct("незнал", BigramModel.START).autoCorrection)
        assertEquals("над морем", ru.correct("надморем", BigramModel.START).autoCorrection)
        assertEquals("за дверью", ru.correct("задверью", BigramModel.START).autoCorrection)
        assertEquals("в доме", ru.correct("вдоме", BigramModel.START).autoCorrection)
        assertEquals("up there", en.correct("upthere", BigramModel.START).autoCorrection)
        assertEquals("out now", en.correct("outnow", BigramModel.START).autoCorrection)
    }

    @Test
    fun `prefix words are the words that start many other words (#369)`() {
        val lexicon = Lexicon.build(mapOf(
            "under" to 50L, "over" to 40L, "go" to 30L, "take" to 20L, "stand" to 20L, "line" to 10L,
            "undergo" to 5L, "undertake" to 5L, "understand" to 5L, "underline" to 5L, "overtake" to 5L,
        ))
        assertEquals(setOf("under"), Corrector.prefixWords(lexicon, minWords = 3))
        // "under" + "go": the rest must keep MIN_PREFIXED_REST letters.
        assertEquals(emptySet<String>(), Corrector.prefixWords(lexicon, minWords = 4))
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

    @Test
    fun `a space typed for a letter is merged when the word has one more slip (#499)`() {
        // A space for "и", and "у" for its neighbour "ц".
        assertEquals("анимация", ru.tryMerge("ан", "мауия"))
        // A space for "т", and "о" for its neighbour "р".
        assertEquals("работает", ru.tryMerge("оабо", "ает"))
        // A long word may need two slips more: a space for "ь", "р" for "о" and "п" for "а".
        assertEquals("пользователя", ru.tryMerge("пол", "зрвптеля"))
    }

    @Test
    fun `merges with nothing else wrong are made as before (#499)`() {
        assertEquals("всегда", ru.tryMerge("в", "егда"))
        assertEquals("открытия", ru.tryMerge("о", "крытия"))
        assertEquals("шрифты", ru.tryMerge("шр", "фты"))
        assertEquals("привет", ru.tryMerge("пр", "ивет"))
    }

    @Test
    fun `two real words are not merged into a word a slip away (#499)`() {
        for ((left, right) in listOf("мама" to "мыла", "на" to "столе", "он" to "сказал", "не" to "знаю")) {
            assertNull("$left $right", ru.tryMerge(left, right))
        }
        for ((left, right) in listOf("in" to "the", "on" to "time", "it" to "was", "to" to "be")) {
            assertNull("$left $right", en.tryMerge(left, right))
        }
    }

    @Test
    fun `a merge reads a piece already corrected as corrected (#507)`() {
        // "ро" went in as "по"; the space was pressed for "т".
        assertEquals("потом", ru.tryMerge(listOf("ро", "ом"), "но", committed = listOf("по", "ом")))
        // A piece left as typed merges as before.
        assertEquals("всегда", ru.tryMerge(listOf("в", "егда"), committed = listOf("в", "егда")))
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
        // "graduates" leads by 5.2 in context: past the margin of 5 this test was written with, under
        // the default since #108 (5.5).
        val c = TestData.corrector("en", Corrector.Config(realWordMargin = 5.0))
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
