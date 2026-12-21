package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.exp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A frequent word that drops or adds a letter does not beat a word of the typed length that needs
 * only slips to neighbouring keys, unless it leads it clearly (#444).
 */
class NeighbourSlipTest {

    private val ru = TestData.corrector("ru", Corrector.Config(maxResults = 8))
    private val en = TestData.corrector("en", Corrector.Config(maxResults = 8))
    private val he = TestData.corrector("he", Corrector.Config(maxResults = 8))

    /** A touch on the left half of a key, towards its left neighbour. */
    private val towardsLeft = Touch(-0.6f, 0f)

    private fun score(r: Corrector.Result, word: String) = r.suggestions.first { it.text == word }.score

    @Test
    fun `a word with two neighbour slips beats a more frequent word with a letter dropped`() {
        // "Сесьоам" at the start of a sentence: ь hit towards т and о towards р, as on the phone.
        // "Сестра" (м dropped) scored above "Сестрам" by more than autoMargin and replaced it.
        for (typed in listOf("Сесьоам", "сесьоам")) {
            val touches = listOf(null, null, null, towardsLeft, towardsLeft, null, null)
            val r = ru.correct(typed, BigramModel.START, touches)
            val wanted = Corrector.matchCase(typed, "сестрам")
            val dropped = Corrector.matchCase(typed, "сестра")
            assertTrue(r.toString(), score(r, dropped) - score(r, wanted) > Corrector.Config().autoMargin)
            assertEquals(r.toString(), wanted, r.autoCorrection)
            // Without the touches the slips cost more, but the dropped letter still costs more than both.
            assertEquals(wanted, ru.correct(typed, BigramModel.START).autoCorrection)
        }
    }

    @Test
    fun `a word with one neighbour slip beats a word the user types often with an extra letter`() {
        // "Жемть" (#444): the user often starts a message with "Есть", which lifted it above
        // "Жесть" (м for с, neighbours) by about as much as on the phone (2.73).
        val corrector = TestData.corrector("ru", Corrector.Config(maxResults = 8))
        corrector.personal = PersonalModel("ru").apply { repeat(6) { learnWord(BigramModel.START, "есть") } }
        for (typed in listOf("Жемть", "жемть")) {
            val r = corrector.correct(typed, BigramModel.START, listOf(null, null, towardsLeft, null, null))
            val wanted = Corrector.matchCase(typed, "жесть")
            val extra = Corrector.matchCase(typed, "есть")
            assertTrue(r.toString(), score(r, extra) - score(r, wanted) > 2.0)
            assertEquals(r.toString(), wanted, r.autoCorrection)
        }
    }

    @Test
    fun `the same in context and in other languages`() {
        // From the context eval (#444): before, the word with a letter dropped won.
        assertEquals("пройду", ru.correct("рройду", "я").autoCorrection) // not "пойду"
        assertEquals("менее", ru.correct("мннее", "погибло").autoCorrection) // not "мне"
        assertEquals("savages", en.correct("savagds", "as").autoCorrection) // not "savage"
        assertEquals("מכירה", he.correct("מכירב", "כבר").autoCorrection) // not "מכיר"
    }

    @Test
    fun `a Hebrew letter in its other form is no neighbour slip`() {
        // "תוך" is "תוכ" with its final form, but the word was not finished: "תוכל" stays the fix.
        assertEquals("תוכל", he.correct("תוכ", BigramModel.START).autoCorrection)
        assertEquals("שותה", he.correct("שוןתה").autoCorrection) // an extra letter, not "שונתה"
    }

    @Test
    fun `a letter dropped or added is still put right where no word of the typed length is close`() {
        // Guards: the length-changing reading is the one meant (#110 is the other way).
        assertEquals("пожалуйста", ru.correct("пожлуйста").autoCorrection)
        assertEquals("спасибо", ru.correct("спассибо").autoCorrection)
        assertEquals("норм", ru.correct("нлрм", "все").autoCorrection)
        assertEquals("the", en.correct("teh").autoCorrection)
        assertEquals("because", en.correct("becuse").autoCorrection)
        assertEquals("tomorrow", en.correct("tommorow").autoCorrection)
        assertEquals("שלום", he.correct("שלוום").autoCorrection)
    }

    @Test
    fun `a word the user types very often still wins when it leads by more than the margin`() {
        // "Есть" learned so often that it leads "Жесть" by more than neighbourSlipLead per slip.
        val corrector = TestData.corrector("ru", Corrector.Config(maxResults = 8))
        corrector.personal = PersonalModel("ru").apply { repeat(50) { learnWord(BigramModel.START, "есть") } }
        val r = corrector.correct("Жемть", BigramModel.START, listOf(null, null, towardsLeft, null, null))
        val slips = r.suggestions.first { it.text == "Есть" }.cost - r.suggestions.first { it.text == "Жесть" }.cost
        assertTrue(r.toString(), score(r, "Есть") - score(r, "Жесть") > Corrector.Config().neighbourSlipLead * slips)
        assertEquals(r.toString(), "Есть", r.autoCorrection)
    }

    // ------------------------------------------------------------ the conditions of closeMargin

    private val autoMargin = Corrector.Config().autoMargin
    private val lead = Corrector.Config().neighbourSlipLead
    private val typed = "жемть"
    /** "Есть" for "жемть": a letter dropped, 2.2 slips more than "жесть". */
    private val dropped = Corrector.Suggestion("есть", -11.0, 2.56, Corrector.Kind.CORRECTION)
    private val near = Corrector.Suggestion("жесть", -14.0, 0.36, Corrector.Kind.CORRECTION)

    private fun margin(top: Corrector.Suggestion, other: Corrector.Suggestion) = ru.closeMargin(typed, top, other)

    @Test
    fun `a same-length word with neighbour slips widens the margin by the slips it saves`() {
        assertEquals(lead * 2.2, margin(dropped, near), 1e-9)
        // A key diagonally above or below is a neighbour too.
        val g = TestData.geometry("ru")
        val diagonal = TestData.letterRows("ru").flatten().mapNotNull { it.singleOrNull() }
            .first { (g.distance(it, 'м') ?: 99.0) in 1.01..1.5 }
        assertEquals(lead * 2.2, margin(dropped, near.copy(text = "же${diagonal}ть")), 1e-9)
    }

    @Test
    fun `a vertical slip still widens the margin without the number row`() {
        en.useGeometry(KeyGeometry.standard(TestData.letterRows("en"), shiftKey = true, rowStretch = 1.25))
        val top = dropped.copy(text = "ct")
        assertEquals(lead * 2.2, en.closeMargin("cqt", top, near.copy(text = "cat")), 1e-9)
        assertEquals(autoMargin, en.closeMargin("cqt", top, near.copy(text = "cot")), 1e-9)
    }

    @Test
    fun `a key just past the neighbour distance is no neighbour`() {
        // The nearest key to м that is farther than NEIGHBOUR_KEY_DISTANCE: the boundary itself.
        val g = TestData.geometry("ru")
        val (past, distance) = TestData.letterRows("ru").flatten().mapNotNull { it.singleOrNull() }
            .mapNotNull { c -> g.distance(c, 'м')?.let { c to it } }
            .filter { it.second > Corrector.NEIGHBOUR_KEY_DISTANCE }
            .minBy { it.second }
        assertTrue("$past $distance", distance < 2.0)
        assertEquals("$past $distance", autoMargin, margin(dropped, near.copy(text = "же${past}ть")), 1e-9)
    }

    @Test
    fun `less than a whole slip saved does not widen the margin`() {
        // Costs that subtract exactly in binary: 1.5 - 0.5 = 1.0.
        val nearHalf = near.copy(cost = 0.5)
        assertEquals(autoMargin, margin(dropped.copy(cost = 1.25), nearHalf), 1e-9)
        assertEquals(lead * 1.0, margin(dropped.copy(cost = 1.5), nearHalf), 1e-9)
    }

    @Test
    fun `only a top word that drops or adds letters and is no split is held to the wider margin`() {
        assertEquals(autoMargin, margin(dropped.copy(text = "шесть"), near), 1e-9) // the typed length
        assertEquals(autoMargin, margin(dropped.copy(text = "же мть", kind = Corrector.Kind.SPLIT), near), 1e-9)
    }

    @Test
    fun `a top word of the typed length has its own wider margin, under the same conditions (#466)`() {
        val sameLength = Corrector.Config().sameLengthSlipLead
        fun wide(top: Corrector.Suggestion, other: Corrector.Suggestion) = ru.sameLengthMargin(typed, top, other)
        val twoSlips = dropped.copy(text = "шесть") // the typed length, 2.2 slips more than "жесть"
        assertEquals(sameLength * 2.2, wide(twoSlips, near), 1e-9)
        // A top word that drops or adds letters keeps neighbourSlipLead (closeMargin); a split has none.
        assertEquals(autoMargin, wide(dropped, near), 1e-9)
        assertEquals(autoMargin, wide(dropped.copy(text = "же мть", kind = Corrector.Kind.SPLIT), near), 1e-9)
        // The other word must be a correction of the typed length with neighbour slips only, at
        // least a whole slip cheaper.
        assertEquals(autoMargin, wide(twoSlips, near.copy(kind = Corrector.Kind.COMPLETION)), 1e-9)
        assertEquals(autoMargin, wide(twoSlips, near.copy(text = "жесьть")), 1e-9)
        assertEquals(autoMargin, wide(twoSlips.copy(cost = 1.25), near.copy(cost = 0.5)), 1e-9)
        assertEquals(sameLength * 1.0, wide(twoSlips.copy(cost = 1.5), near.copy(cost = 0.5)), 1e-9)
    }

    @Test
    fun `only a correction of the typed length widens the margin`() {
        // A completion (its last letter never typed) saving 1.8 slips with it counted.
        val completion = near.copy(kind = Corrector.Kind.COMPLETION)
        assertEquals(autoMargin, margin(dropped.copy(cost = 3.56), completion), 1e-9)
        assertEquals(autoMargin, margin(dropped, near.copy(text = "жесьть")), 1e-9) // not the typed length
    }

    // ------------------------------------------------------------ the boundary of sameLengthMargin (#466)

    /**
     * A made-up language on the English keys: "bost" is "boat" with s for a (one slip) and "voat"
     * with b for v as well (two). [past] is how far the lead of "voat" over "boat" goes past
     * [Corrector.Config.sameLengthSlipLead] per slip; its frequency is set to make it so.
     */
    private fun boundary(past: Double): Corrector.Result {
        fun corrector(voat: Long) = Corrector(
            Lexicon.build(mapOf("the" to 500_000_000L, "and" to 300_000_000L, "you" to 200_000_000L,
                "boat" to 1_000_000L, "voat" to voat)),
            TestData.geometry("en"),
            Corrector.Config(maxResults = 8),
        )
        // With the two words equally common, the lead is what the costs make it; the frequency
        // ratio adds its log to it (no context: score = log P - alpha * cost).
        val even = corrector(1_000_000L).correct("bost")
        val slips = even.suggestions.first { it.text == "voat" }.cost - even.suggestions.first { it.text == "boat" }.cost
        val evenLead = score(even, "voat") - score(even, "boat")
        val wanted = Corrector.Config().sameLengthSlipLead * slips + past
        return corrector(Math.round(1_000_000.0 * exp(wanted - evenLead))).correct("bost")
    }

    private fun leadPerSlip(r: Corrector.Result): Double =
        (score(r, "voat") - score(r, "boat")) /
            (r.suggestions.first { it.text == "voat" }.cost - r.suggestions.first { it.text == "boat" }.cost)

    @Test
    fun `a same-length top word leading by just under sameLengthSlipLead per slip gives way (#466)`() {
        assertEquals(5.0, Corrector.Config().sameLengthSlipLead, 0.0) // the phone's "модныц" needs over 4.55
        val r = boundary(past = -0.05)
        assertEquals(r.toString(), "voat", r.suggestions.first().text)
        assertTrue(r.toString(), leadPerSlip(r) < Corrector.Config().sameLengthSlipLead)
        assertTrue(r.toString(), leadPerSlip(r) > Corrector.Config().sameLengthSlipLead - 0.1)
        assertEquals(r.toString(), "boat", r.autoCorrection)
    }

    @Test
    fun `a same-length top word leading by just over sameLengthSlipLead per slip stays (#466)`() {
        val r = boundary(past = 0.05)
        assertTrue(r.toString(), leadPerSlip(r) > Corrector.Config().sameLengthSlipLead)
        assertTrue(r.toString(), leadPerSlip(r) < Corrector.Config().sameLengthSlipLead + 0.1)
        assertEquals(r.toString(), "voat", r.autoCorrection)
    }

    // ------------------------------------------------------------ two forms of one letter

    @Test
    fun `two forms of one letter are recognised in any script`() {
        val sameLetter = listOf('ё' to 'е', 'é' to 'e', 'ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ', 'ς' to 'σ',
            'ﻙ' to 'ك') // Arabic kaf, isolated form, and the letter
        for ((a, b) in sameLetter) {
            assertTrue("$a $b", Corrector.isOtherFormOfLetter(a, b))
            assertTrue("$b $a", Corrector.isOtherFormOfLetter(b, a))
        }
        for ((a, b) in listOf('с' to 'м', 'ш' to 'щ', 'כ' to 'ב', 'a' to 'b', 'σ' to 'τ', 'e' to 'e')) {
            assertTrue("$a $b", !Corrector.isOtherFormOfLetter(a, b))
        }
    }

    @Test
    fun `the final-form table holds every final letter Unicode names in the BMP`() {
        // The app keeps a table so as never to load Android's character-name table; here, on the
        // JVM, the names give every letter whose name differs from another letter's only by FINAL.
        val derived = (0..0xFFFF).mapNotNull { code ->
            val name = Character.getName(code)?.takeIf { Character.isLetter(code) && " FINAL " in it }
                ?: return@mapNotNull null
            val base = runCatching { Character.codePointOf(name.replace(" FINAL ", " ")) }.getOrNull()
                ?.takeIf { it <= 0xFFFF && Character.isLetter(it) } ?: return@mapNotNull null
            code.toChar() to base.toChar()
        }.toMap()
        assertEquals(derived.entries.joinToString { "${it.key}(U+%04X)->${it.value}".format(it.key.code) },
            derived, Corrector.FINAL_FORMS)
    }

    @Test
    fun `a final form next to its letter on the layout is no neighbour slip`() {
        // A layout with ך right beside כ (ע moved to ך's place): "תוך" is then one key away from
        // "תוכ", yet the word not finished ("תוכל") stays the fix.
        val rows = TestData.letterRows("he").map { row ->
            row.map { key -> when (key) { "ע" -> "ך"; "ך" -> "ע"; else -> key } }
        }
        assertTrue(rows.toString(), KeyGeometry(rows, TestData.shiftKey("he")).distance('כ', 'ך')!! <= 1.0)
        val corrector = Languages.buildCorrector(
            LanguageRules.builtIn("he"), TestData.lexicon("he"), rows, TestData.shiftKey("he"),
            bigrams = TestData.bigrams("he"), misspellings = TestData.misspellings("he"),
        )
        assertEquals("תוכל", corrector.correct("תוכ", BigramModel.START).autoCorrection)
    }
}
