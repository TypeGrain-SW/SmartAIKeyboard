package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.settings.AutocorrectStrength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test

/**
 * A missed space with a slip in one of the two words (#293, and in a frequent pair #414), and an
 * unknown word replaced only by a candidate that leads keeping it clearly (#384).
 */
class SplitCorrectionTest {

    private val ru = TestData.corrector("ru")
    private val en = TestData.corrector("en")
    private val he = TestData.corrector("he")

    private fun assertAuto(c: Corrector, expected: String?, typed: String, previous: String? = null) {
        val r = c.correct(typed, previous)
        assertEquals("$previous $typed: $r", expected, r.autoCorrection)
    }

    @Test
    fun `a missed space and one slip in one of the words are both put right`() {
        assertAuto(ru, "Это эльфы", "Жтоэльфы", BigramModel.START) // ж for э
        assertAuto(ru, "Для телефона", "Длятелефога", BigramModel.START) // г for н
        assertAuto(ru, "сюда быстрый", "сюдабысьрый", "поставь") // ь for т
        assertAuto(en, "of the", "ofthw")
        assertAuto(en, "hello world", "hellloworld") // a key pressed twice
        assertAuto(en, "hello world", "hellowrold") // two letters swapped
        assertAuto(he, "תודה רבה", "תודנרבה") // נ for ה
    }

    @Test
    fun `a split with a slip is offered behind a doubtful split (#397)`() {
        // "реди для" (м typed for the space) has a very rare half: it is only offered, and the
        // split with the slip ("д" for "ж") comes right after it instead of nothing.
        val r = ru.correct("редимдля")
        assertEquals(r.toString(), listOf("реди для", "режим для"), r.suggestions.take(2).map { it.text })
        assertNull(r.toString(), r.autoCorrection)
    }

    @Test
    fun `a split with a rare half and no pair evidence is offered, not made (#397)`() {
        // "лесные" is below one in a million and the pair is not in the pair data.
        val r = ru.correct("лесныедители")
        assertEquals(r.toString(), "лесные жители", r.suggestions.first().text)
        assertNull(r.toString(), r.autoCorrection)
    }

    @Test
    fun `a word one slip away is not turned into a split`() {
        assertAuto(en, "hello", "hrllo")
        assertAuto(en, "about", "abour")
        assertAuto(ru, "привет", "привкт")
        assertAuto(ru, "сегодня", "сегодгя")
        assertAuto(he, "תודה", "תודנ")
    }

    @Test
    fun `a long unknown word is not broken into a word and a word with a slip`() {
        assertAuto(ru, null, "чернорабочим") // not "верно рабочим"
        assertAuto(he, null, "אנימטור") // not "אני מטורף" or "אני מכור"
    }

    @Test
    fun `a split with a slip does not cut the lead a correction needs after another script (#293)`() {
        // "devastated but" and "pick voice" came close enough behind to keep the words as typed.
        val noContext = TestData.corrector("en", withContext = false)
        assertAuto(noContext, "devastated buy", "devastatedbuy", "про")
        assertAuto(noContext, "puck voice", "puckvoice", "про")
    }

    @Test
    fun `a frequent pair glued with a slip in a word of two letters is put right (#414)`() {
        // ь next to т: "тоесть" is in the misspellings table (#404), which already reaches this one.
        assertAuto(ru, "То есть", "Ьоесть", BigramModel.START)
        // The same from the pair data alone, with no table: p for o, ח for ל.
        assertAuto(en, "to the", "tpthe")
        assertAuto(en, "to the", "tpthe", BigramModel.START)
        assertAuto(he, "לא יודע", "חאיודע", BigramModel.START)
    }

    @Test
    fun `a far key in a frequent glued pair is offered first where it does not lead clearly (#414)`() {
        // а for я is no neighbour key. With no word before it "хотя бы" hardly leads keeping the typed word.
        val r = ru.correct("хотабы")
        assertEquals(r.toString(), "хотя бы", r.suggestions.first().text)
        assertNull(r.toString(), r.autoCorrection)
    }

    @Test
    fun `a far key in a frequent glued pair is put right (#414)`() {
        assertAuto(ru, "хотя бы", "хотабы", BigramModel.START)
        assertAuto(en, "know that", "knxwthat", "to") // x for o
        assertAuto(he, "אני רוצה", "אנירשצה", BigramModel.START) // ש for ו
    }

    @Test
    fun `a hyphen typed in a frequent pair is no far key, the two words are only offered (#414, #621)`() {
        for (typed in listOf("может-быть", "так-себе")) {
            val r = ru.correct(typed, BigramModel.START)
            assertEquals(r.toString(), typed.replace('-', ' '), r.suggestions.first().text)
            assertNull(r.toString(), r.autoCorrection)
        }
    }

    @Test
    fun `a near key in each word of a frequent glued pair is read (#414)`() {
        // Too many errors to go in without the touches, but the pair leads the strip.
        for ((c, typed, meant) in listOf(Triple(ru, "вскде", "все же"), Triple(ru, "Жтоде", "Это же"), Triple(en, "woththw", "with the"))) {
            val r = c.correct(typed, BigramModel.START)
            assertEquals(r.toString(), meant, r.suggestions.first().text)
            assertNull(r.toString(), r.autoCorrection)
        }
        assertAuto(ru, "мне нравится", "мнкеравится", BigramModel.START)
    }

    @Test
    fun `a letter for the space and a near key are both put right in a frequent pair (#414)`() {
        assertAuto(ru, "может быть", "можеттбытб", "не")
        assertAuto(en, "our school", "ourvschopl", BigramModel.START)
        assertAuto(he, "צריך ללכת", "צריךמללכצ", "היה")
    }

    @Test
    fun `two missed spaces around a frequent pair are put back (#414)`() {
        assertAuto(ru, "что ты предлагаешь", "чтотыпредлагаешь", BigramModel.START)
        assertAuto(ru, "ты был там", "тыюылтам", "зачем") // ю for б
        assertAuto(en, "thanks for the", "thanksforthe", "offer")
        assertAuto(he, "על הכפתור הזה", "עלהכפתורהזה", "פעם")
    }

    @Test
    fun `two missed spaces where the third word was never seen beside the pair are only offered (#414)`() {
        val r = ru.correct("Конечножкдумал", BigramModel.START) // к for е
        assertEquals(r.toString(), "Конечно же думал", r.suggestions.first().text)
        assertNull(r.toString(), r.autoCorrection)
    }

    @Test
    fun `a word of one letter glued to a word with a slip is not dropped (#414)`() {
        assertAuto(ru, "я говорил", "яговооил", BigramModel.START) // "говорил" was all there was
        assertAuto(ru, "к делу", "клелу", "относящихся")
        assertAuto(en, "i must", "imist", BigramModel.START)
    }

    @Test
    fun `nor is it dropped in a pair that is not frequent (#414)`() {
        assertAuto(ru, "я вызову", "яввзову", BigramModel.START) // в for ы; was "вызову"
        assertAuto(ru, "и луной", "илуноц", "солнцем") // the slip at the end
        assertAuto(ru, "новостью о", "ноаостьюо", "удивлён") // the letter after the word
        assertAuto(en, "a traveller", "atravellrr", "of")
        // Three readings are close: none goes in, and the two words are on the strip.
        val r = ru.correct("вдорогк", BigramModel.START)
        assertNull(r.toString(), r.autoCorrection)
        assertTrue(r.toString(), r.suggestions.any { it.text == "в дороге" })
    }

    @Test
    fun `two slips in a pair that is not frequent are read (#414)`() {
        assertAuto(en, "this flower", "tjisglower", BigramModel.START) // a near key in each word
        assertAuto(en, "will answer", "willvsnswer", "i") // a letter for the space and a near key
        val r = ru.correct("этусчоду", BigramModel.START) // too many errors to go in without the touches
        assertEquals(r.toString(), "эту воду", r.suggestions.first().text)
        assertNull(r.toString(), r.autoCorrection)
        // Two words the pair data does not have together are no reading of so many slips.
        assertAuto(ru, null, "самамвыздлравливай", BigramModel.START)
    }

    @Test
    fun `one long unknown word is not read as three (#414)`() {
        assertAuto(ru, null, "автоинспекция")
        assertAuto(en, null, "pupusas")
        assertAuto(en, null, "agronomists")
    }

    @Ignore(
        "Open (#414): two missed spaces and a lost letter. At the start of a sentence \"в общем без\" " +
            "would score about -31.0 (log P -20.2, cost 3.6) and \"вообще без\" (a lost letter and one " +
            "missed space) scores -21.9: in the pair data \"в общем\" is followed by a comma, so " +
            "log P(без | общем) is -8.9. \"вобще\" is also a known misspelling of \"вообще\".",
    )
    @Test
    fun `two missed spaces in a frequent pair and a word are put back (#414)`() {
        assertAuto(ru, "в общем без", "вобщебез", BigramModel.START)
    }

    @Test
    fun `words near a frequent pair stay as typed (#414)`() {
        // A rare word with a far key from "по тебе" and "на той": offered at most, never put in.
        assertAuto(ru, null, "потехе", BigramModel.START)
        assertAuto(ru, null, "фатой", BigramModel.START)
        // Dictionary words one slip from a glued frequent pair ("то есть", "to the").
        assertAuto(ru, null, "поесть", BigramModel.START)
        assertAuto(ru, null, "тесть", BigramModel.START)
        assertAuto(en, null, "tithe")
    }

    @Test
    fun `a frequent pair typed right but for the space does not lose to a word with a far key (#1062)`() {
        for (previous in listOf(null, BigramModel.START, "говорит", "и", "были")) {
            val r = ru.correct("теже", previous)
            assertEquals("$previous: $r", "те же", r.autoCorrection)
        }
        // Every key hit in its middle, as in the log.
        assertEquals("те же", ru.correct("теже", BigramModel.START, List(4) { Touch(0f, 0f) }).autoCorrection)
        for (previous in listOf(BigramModel.START, "и")) assertEquals("та же", ru.correct("таже", previous).autoCorrection)
        for (word in listOf("тоже", "туже")) assertNull(word, ru.correct(word, BigramModel.START).autoCorrection)
        assertEquals("same thing", en.correct("samething", "is").autoCorrection)
        assertEquals("האם כל", he.correct("האםכל", "על").autoCorrection)
        // A spelling slip is no far key, and a pair that is not a frequent one leaves the word alone.
        assertEquals("нибудь", ru.correct("небудь", "как").autoCorrection)
    }

    @Test
    fun `a frequent pair one near key away is offered where the word needs a farther key (#1062)`() {
        for (previous in listOf(null, BigramModel.START, "и")) {
            val r = ru.correct("теде", previous)
            assertEquals("$previous: $r", "тебе", r.autoCorrection)
            assertEquals("$previous: $r", "те же", r.suggestions[1].text)
        }
    }

    @Test
    fun `a frequent pair one near key away goes in, not two words never seen together (#756)`() {
        val s = BigramModel.START
        for ((typed, right) in listOf("тыде" to "ты же", "твмне" to "ты мне", "хачто" to "за что")) assertEquals(typed, right, ru.correct(typed, s).autoCorrection)
        for ((typed, right) in listOf("whatus" to "what is", "wecam" to "we can", "thereus" to "there is")) assertEquals(typed, right, en.correct(typed, s).autoCorrection)
        for ((typed, right) in listOf("תםלי" to "תן לי", "אמיבן" to "אני בן")) assertEquals(typed, right, he.correct(typed, s).autoCorrection)
        // Typed right but for the space, two words never seen together still split.
        assertEquals("вещь твоя", ru.correct("вещьтвоя", null).autoCorrection)
        assertEquals("last her", en.correct("lasther", "at").autoCorrection)
    }

    @Test
    fun `a pair glued with two errors does not become a rare word (#756)`() {
        for (previous in listOf(null, BigramModel.START, "а", "ну", "и", "они")) {
            val r = ru.correct("какионп", previous)
            assertNull("$previous: $r", r.autoCorrection)
            assertEquals("$previous: $r", "как она", r.suggestions.first().text)
        }
        // A slip in one of the words is still put right with the space.
        assertEquals("онлайн каждое", ru.correct("онлайникаждое", null).autoCorrection)
        assertEquals("вот сейчас", ru.correct("воттсейчас", BigramModel.START).autoCorrection)
    }

    @Ignore(
        "Open question (#384): \"виппер\" leads keeping \"виспер\" by 0.32 here (0.12 on the phone). " +
            "Every lead that keeps it costs fixed typos in the corrector eval ([Corrector.Config.unknownWordLead]).",
    )
    @Test
    fun `an unknown word barely behind a correction stays as typed (#384)`() {
        val r = ru.correct("виспер")
        assertEquals(r.toString(), "виппер", r.suggestions.first().text)
        assertNull(r.toString(), r.autoCorrection)
    }

    @Test
    fun `however bold the setting, an unknown word is replaced only by a candidate that beats it (#384)`() {
        // On Strong the bar was lowered under the typed word's own score: a candidate scoring
        // under the word as typed replaced it.
        val lexicon = Lexicon.build(mapOf("виппер" to 1L, "а" to 1000000L))
        val geometry = TestData.geometry("ru")
        val typed = "виспер"
        val model = CharModel.train(lexicon.words())
        val candidate = Corrector(lexicon, geometry).correct(typed).suggestions.first()
        // The out-of-dictionary prior that puts the typed word 0.12 above the correction.
        val config = Corrector.Config(oovLogPrior = candidate.score + 0.12 - model.logProb(typed))
        val strong = Corrector(lexicon, geometry, config, model).apply { strength = 1.5 }
        val r = strong.correct(typed)
        assertEquals("виппер", r.suggestions.first().text)
        assertEquals(-0.12, r.suggestions.first().score - r.typedScore, 0.001)
        assertNull(r.toString(), r.autoCorrection)
        // A correction that beats the typed word still replaces it.
        val ahead = Corrector(lexicon, geometry, config.copy(oovLogPrior = config.oovLogPrior - 0.5), model)
            .apply { strength = 1.5 }
        assertEquals("виппер", ahead.correct(typed).autoCorrection)
    }

    /**
     * A made-up dictionary of a long word and a short one, with no word pair data: "kormidanow"
     * is a word the dictionary lacks, and also "kormidan" with the short word "ow" ([tail]) after
     * it. The out-of-dictionary prior is set so that the typed word scores [typedOverSplit] above
     * the split. [rare]: "kormidan" is a rare word (one in ten million, #503), and the letter model
     * is the English one, which finds its letters rarer still, so the rare-half check (#397) lets it through.
     */
    private fun shortTail(typedOverSplit: Double, tail: String = "ow", pairs: Boolean = false, rare: Boolean = false): Pair<Corrector, String> {
        // A word of one letter is common, as most are: as rare as "ow", the word read with an
        // extra letter ("kormidan") would beat the split.
        val tailCount = if (tail.length == 1) 100_000L else 2000L
        val leftCount = if (rare) 1L else 2000L
        val lexicon = Lexicon.build(mapOf("kormidan" to leftCount, tail to tailCount, "a" to if (rare) 10_000_000L else 1_000_000L))
        val geometry = TestData.geometry("en")
        val model = if (rare) CharModel.train(TestData.lexicon("en").words()) else CharModel.train(lexicon.words())
        val bigrams = if (pairs) BigramModel.load("kormidan $tail\t5".reader().buffered(), lexicon) else null
        val typed = "kormidan$tail"
        val split = Corrector(lexicon, geometry, Corrector.Config(), model, bigrams = bigrams).correct(typed)
            .suggestions.first { it.kind == Corrector.Kind.SPLIT }
        assertEquals("kormidan $tail", split.text)
        val config = Corrector.Config(oovLogPrior = split.score + typedOverSplit - model.logProb(typed))
        return Corrector(lexicon, geometry, config, model, bigrams = bigrams) to typed
    }

    @Test
    fun `a long unknown word whose tail is a short word stays as typed (#384)`() {
        // The split scores under the word as typed: never made, however bold the setting.
        val (below, typed) = shortTail(typedOverSplit = 0.07)
        for (strength in listOf(0.0, AutocorrectStrength.STRONG.boldness, 40.0)) {
            below.strength = strength
            val r = below.correct(typed)
            assertNull("strength $strength: $r", r.autoCorrection)
            assertEquals("kormidan ow", r.suggestions.first().text)
        }
        // Barely above it: a word of two letters with no pair evidence needs a clear lead.
        val (barely, _) = shortTail(typedOverSplit = -0.3)
        for (strength in listOf(0.0, AutocorrectStrength.STRONG.boldness)) {
            barely.strength = strength
            val r = barely.correct(typed)
            assertNull("strength $strength: $r", r.autoCorrection)
            assertEquals(Corrector.Kept.SHORT_SPLIT, r.kept)
            assertEquals("kormidan ow", r.suggestions.first().text)
        }
        // A clear lead still splits.
        assertEquals("kormidan ow", shortTail(typedOverSplit = -2.0).first.correct(typed).autoCorrection)
    }

    @Test
    fun `a split by a narrow lead is made with a word of one letter, long words or a known pair (#384)`() {
        val (long, typed) = shortTail(typedOverSplit = -0.3, tail = "owel")
        assertEquals("kormidan owel", long.correct(typed).autoCorrection)
        // A word of one letter is a missed space far more often than a word's ending.
        val (one, oneTyped) = shortTail(typedOverSplit = -0.3, tail = "e")
        assertEquals("kormidan e", one.correct(oneTyped).autoCorrection)
        val (paired, short) = shortTail(typedOverSplit = -0.3, pairs = true)
        assertEquals("kormidan ow", paired.correct(short).autoCorrection)
    }

    @Test
    fun `an unknown word that ends in a common short word stays whole after a rare word (#503)`() {
        // "долбоеб" is in the dictionary 81 times, "из" 446361 times, and the word pair data never
        // has the two together. The split led keeping the word by 4.6, far above the 0.5 a word of
        // two letters asks for ([Corrector.Config.shortSplitLead]).
        for ((c, typed, split) in listOf(
            Triple(ru, "долбоебиз", "долбоеб из"),
            // A name-like word read as a rare surname and "is".
            Triple(en, "giraudis", "giraud is"),
        )) {
            for (previous in listOf(null, BigramModel.START)) {
                val r = c.correct(typed, previous)
                assertNull("$previous $typed: $r", r.autoCorrection)
                // At the start of a sentence "giraud is" already scores under the word as typed.
                val why = if (previous == null) setOf(Corrector.Kept.SHORT_TAIL) else setOf(Corrector.Kept.SHORT_TAIL, Corrector.Kept.TYPED)
                assertTrue("$previous $typed: ${r.kept}", r.kept in why)
                // Still offered first: one tap puts the space in.
                assertEquals("$previous $typed: $r", split, r.suggestions.first().text)
            }
        }
    }

    @Test
    fun `glued words with pair evidence or a word of one letter still split (#503)`() {
        // A common pair, a short word first, and a one-letter preposition.
        assertAuto(ru, "не хватало", "нехватало", BigramModel.START)
        assertAuto(ru, "не хватало", "нехватало")
        assertAuto(ru, "в доме", "вдоме", BigramModel.START)
        assertAuto(ru, "из дома", "издома", BigramModel.START)
        assertAuto(en, "of the", "ofthe")
        // A rare word and a word of two letters that the word pair data has together.
        val (paired, typed) = shortTail(typedOverSplit = -2.0, pairs = true, rare = true)
        assertEquals("kormidan ow", paired.correct(typed).autoCorrection)
        // So does a split the user has made by hand more than once.
        val (learned, _) = shortTail(typedOverSplit = -2.0, rare = true)
        learned.personal = PersonalModel("en").apply { repeat(2) { learnFix(typed, "kormidan ow") } }
        assertEquals("kormidan ow", learned.correct(typed).autoCorrection)
        // Without either, the same split is only offered.
        val (plain, _) = shortTail(typedOverSplit = -2.0, rare = true)
        val r = plain.correct(typed)
        assertNull(r.toString(), r.autoCorrection)
        assertEquals(Corrector.Kept.SHORT_TAIL, r.kept)
        assertEquals("kormidan ow", r.suggestions.first().text)
    }

    /** A last key hit in its middle, or near its right edge ([dx]), after letters hit in the middle. */
    private fun lastTouch(typed: String, dx: Float): List<Touch?> = List(typed.length - 1) { Touch(0f, 0f) } + Touch(dx, 0f)

    @Test
    fun `a particle glued onto a word it is written after becomes a word (#885)`() {
        for ((typed, right) in listOf(
            "ктож" to "кто ж", "гдеж" to "где ж", "этож" to "это ж", "кудаж" to "куда ж", "чегож" to "чего ж",
            "лучшеб" to "лучше б", "почемуб" to "почему б", "яж" to "я ж", "чтож" to "что ж", "чеж" to "че ж",
            "хотяб" to "хотя б", "былоб" to "было б",
        )) {
            for (previous in listOf(null, BigramModel.START, "и")) {
                assertAuto(ru, right, typed, previous)
                val r = ru.correct(typed, previous, lastTouch(typed, 0.1f))
                assertEquals("$previous $typed: $r", right, r.autoCorrection)
                assertEquals("$previous $typed: $r", right, r.suggestions.first().text)
            }
        }
        assertAuto(ru, "Кто ж", "Ктож", BigramModel.START)
    }

    @Test
    fun `a particle glued onto another common word is never dropped (#885)`() {
        for (typed in listOf("какж", "когдаж", "тамж", "почемуж", "ещеб", "можноб", "былаб", "онаб")) {
            for (previous in listOf(null, BigramModel.START, "и")) {
                val r = ru.correct(typed, previous)
                assertNull("$previous $typed: $r", r.autoCorrection)
                // The two words lead the strip, one tap away.
                assertTrue("$previous $typed: $r", r.suggestions.first().text.endsWith(" " + typed.last()))
            }
        }
        // Two letters: no reading is near enough, and the word stays.
        assertAuto(ru, null, "яб", BigramModel.START)
    }

    @Test
    fun `a last key hit near its edge is a slip, not a particle (#885)`() {
        for ((typed, word) in listOf("ктож" to "кто", "гдеж" to "где", "какж" to "как", "лучшеб" to "лучше")) {
            for (dx in listOf(-0.45f, 0.45f)) {
                val r = ru.correct(typed, BigramModel.START, lastTouch(typed, dx))
                assertEquals("$typed $dx: $r", word, r.autoCorrection)
            }
        }
        // "б" is next to "ь": the finger touched two keys.
        assertAuto(ru, "опять", "опятьб")
    }

    @Test
    fun `words that end in a particle's letter are no glued particle (#885)`() {
        for (word in listOf("уж", "аж", "муж", "нож", "чтоб", "яблок")) assertAuto(ru, null, word, "и")
        // The letter is kept in the longer word, and "над" is no "на б".
        assertAuto(ru, "тоже", "тож")
        assertAuto(ru, "даже", "даж")
        assertAuto(ru, "над", "наб")
    }

    @Test
    fun `a word fixed by hand to the word without the particle stays so (#885)`() {
        val c = TestData.corrector("ru")
        c.personal = PersonalModel("ru").apply { repeat(2) { learnFix("ктож", "кто") } }
        assertAuto(c, "кто", "ктож")
    }

    private fun firstTouch(typed: String, dx: Float): List<Touch?> = List(typed.length) { Touch(if (it == 0) dx else 0f, 0f) }

    @Test
    fun `a one-letter word glued onto the next word is not dropped (#1002)`() {
        for ((typed, right, previous) in listOf(
            Triple("Алучше", "А лучше", BigramModel.START), Triple("алучше", "а лучше", BigramModel.START), Triple("алучше", "а лучше", "что"),
            Triple("ивсе", "и все", BigramModel.START), Triple("аесли", "а если", "что"),
        )) {
            assertAuto(ru, right, typed, previous)
            val r = ru.correct(typed, previous, firstTouch(typed, 0.1f))
            assertEquals("$previous $typed: $r", right, r.autoCorrection)
            assertEquals("$previous $typed: $r", right, r.suggestions.first().text)
        }
    }

    /** "линуксах" is a form of "линукс" the dictionary lacks: how common its ending is after "в" tells there (#1116). */
    @Test
    fun `a one-letter word glued onto a form the dictionary lacks is not dropped (#1116)`() {
        val ru = TestData.corrector("ru")
        for (previous in listOf(null, BigramModel.START, "и", "работает")) {
            assertEquals("after $previous", "в линуксах", ru.correct("влинуксах", previous).autoCorrection)
        }
        assertEquals("В линуксах", ru.correct("Влинуксах", BigramModel.START).autoCorrection)
        assertEquals("к линуксам", ru.correct("клинуксам", "привык").autoCorrection)
        // An ending that does not follow the letter: a stray press, as before.
        assertEquals("линуксах", ru.correct("клинуксах", "в").autoCorrection)
    }
    @Test
    fun `a stray letter before a word is still taken out (#1002)`() {
        // "ы" and "п" are no words of their own; "и" is next to "м", and "а" typed twice is one key.
        for ((typed, right) in listOf("ылучше" to "лучше", "плучше" to "лучше", "имне" to "мне")) assertAuto(ru, right, typed, BigramModel.START)
        // A first key hit near its edge is a slip.
        for (dx in listOf(-0.45f, 0.45f)) {
            val r = ru.correct("алучше", BigramModel.START, firstTouch("алучше", dx))
            assertEquals("$dx: $r", "лучше", r.autoCorrection)
        }
    }

    @Test
    fun `a word fixed by hand to the word without its first letter stays so (#1002)`() {
        val c = TestData.corrector("ru")
        c.personal = PersonalModel("ru").apply { repeat(2) { learnFix("алучше", "лучше") } }
        assertAuto(c, "лучше", "алучше", BigramModel.START)
    }

    @Test
    fun `a short word is measured in letters (#384)`() {
        assertEquals(2, Corrector.letterCount("он"))
        assertEquals(2, Corrector.letterCount("о\u0301н")) // a stress mark is no letter
        assertEquals(1, Corrector.letterCount("o'")) // nor an apostrophe
        assertEquals(2, Corrector.letterCount("\uD835\uDC00a")) // a letter outside the BMP is one
    }

    /**
     * #667: the id a split or phrase looked up already is the context of the next word only when
     * lowercase() would not change the word: any character Character.toLowerCase changes, the Roman
     * numeral U+216B and the dotted capital I included, is looked up in lower case as before.
     */
    @Test
    fun `a looked-up id is the context only of a word lowercase() keeps`() {
        val text = "the\t100\n\u216B\t50\n\u217B\t40\nIstanbul\t30\nistanbul\t20\n\u0130stanbul\t10\n"
        val lexicon = Lexicon.load(text.reader().buffered())
        val bigrams = BigramModel.load("the \u217B\t3\n".reader().buffered(), lexicon)
        for (word in listOf("the", "\u216B", "\u217B", "Istanbul", "\u0130stanbul")) {
            assertEquals(word, bigrams.contextId(word), bigrams.contextId(word, lexicon.idOf(word), lexicon))
        }
        assertEquals(lexicon.rank("\u217B"), bigrams.contextId("\u216B", lexicon.idOf("\u216B"), lexicon))
    }
}
