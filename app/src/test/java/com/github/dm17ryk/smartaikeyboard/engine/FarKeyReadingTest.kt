package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A letter exchanged for one far from it, against the other readings of the same keys: a rare word one
 * neighbour key away (#924), and the typed letters with one more at the end (#895).
 */
class FarKeyReadingTest {

    private val ru = RegressionSet.corrector("ru")

    /** Every key hit in its middle: the touches point to no neighbour. */
    private fun centred(word: String): List<Touch?> = word.map { Touch(0f, 0f) }

    /** The first key hit towards its left neighbour, but nearer its own middle; the others in theirs. */
    private fun leaning(word: String): List<Touch?> = listOf(Touch(-0.3f, 0f)) + centred(word.drop(1))

    @Test
    fun `a rare word one neighbour key away does not go in over far more common ones (#924)`() {
        // "мома" for "дома" after "из": "сома" (86 in the dictionary, с next to м) went in. "дома" (68664)
        // and "мама" (82770) are a close call there, so the word stays and both are offered.
        val r = ru.correct("мома", "из", leaning("мома"))
        assertNull(r.toString(), r.autoCorrection)
        assertEquals(r.toString(), listOf("дома", "мама"), r.suggestions.take(2).map { it.text })
        // No close call: the common word goes in.
        assertEquals("школу", ru.correct("шкслу", "в", centred("шкслу")).autoCorrection) // not "шкалу"
        assertEquals("тоже", ru.correct("тоие", "я", centred("тоие")).autoCorrection) // not "томе"
    }

    @Test
    fun `nor over a common word written by its sound (#924)`() {
        // Alone "мома" is "мама" with о for а.
        for (context in listOf(null, BigramModel.START, "и")) for (touches in listOf(null, centred("мома"), leaning("мома"))) {
            val r = ru.correct("мома", context, touches)
            assertNotEquals("after $context: $r", "сома", r.autoCorrection)
        }
        for (context in listOf(null, BigramModel.START)) {
            val r = ru.correct("мома", context, leaning("мома"))
            assertEquals("after $context: $r", "мама", r.autoCorrection)
        }
        assertEquals("большого", ru.correct("бальшого", "фигурка", centred("бальшого")).autoCorrection) // not "бального"
    }

    @Test
    fun `a touch next to the neighbour key still reads as that key (#924)`() {
        val r = ru.correct("мамолёт", "на", listOf(Touch(-0.55f, 0f)) + centred("амолёт"))
        assertEquals(r.toString(), "самолёт", r.autoCorrection)
    }

    @Test
    fun `a lost last letter is not read as a far wrong one where the longer word leads (#895)`() {
        for (context in listOf(null, BigramModel.START, "на", "и")) for (touches in listOf(null, centred("большу"))) {
            val r = ru.correct("большу", context, touches)
            assertEquals("after $context: $r", "большую", r.autoCorrection)
        }
    }

    @Test
    fun `a lost last letter goes before a far key that leads by little (#895)`() {
        for ((context, typed, meant) in listOf(
            Triple("что", "приехат", "приехать"), // not "приехал", л for т
            Triple("что", "преподават", "преподавать"),
        )) for (touches in listOf(null, centred(typed))) {
            val r = ru.correct(typed, context, touches)
            assertEquals("$typed after $context: $r", meant, r.autoCorrection)
        }
        // The word before asks for the other word by far: it stays.
        assertEquals("сказал", ru.correct("сказат", "том").autoCorrection)
        assertEquals("больше", ru.correct("большу", "гораздо").autoCorrection)
    }

    @Test
    fun `where the word stays, the one that lost its last letter leads the strip (#895)`() {
        for (context in listOf("это", "она", "вы")) {
            val r = ru.correct("большу", context)
            assertNull("after $context: $r", r.autoCorrection)
            assertEquals("after $context: $r", "большую", r.suggestions.first().text)
        }
    }

    @Test
    fun `a common word one far key away stays the fix where a rare longer word is near (#895)`() {
        for (touches in listOf(false, true)) for ((typed, meant, contexts) in listOf(
            Triple("отлични", "отлично", listOf(null, BigramModel.START, "и", "на")), // not "отличник"
            Triple("благодатя", "благодаря", listOf(null)), // not "благодатях"
            Triple("прято", "прямо", listOf(null)), // not "пряток"
        )) for (context in contexts) {
            val r = ru.correct(typed, context, if (touches) centred(typed) else null)
            assertEquals("$typed after $context: $r", meant, r.autoCorrection)
        }
    }

    /** The letters of [word] hit in the middle, but the one [at], hit [dx] key widths beside it. */
    private fun beside(word: String, at: Int, dx: Float): List<Touch?> = word.indices.map { Touch(if (it == at) dx else 0f, 0f) }

    @Test
    fun `a word one neighbour key away goes before a common one a slip farther that leads by little (#923)`() {
        for (context in listOf(null, BigramModel.START)) for (dx in listOf(-0.4f, -0.3f)) {
            val r = ru.correct("чеоно", context, beside("чеоно", 2, dx))
            assertEquals("after $context: $r", "черно", r.autoCorrection) // о for р, not "верно", ч for в as well
        }
        assertEquals("почитать", ru.correct("почитатб", "стоит", beside("почитатб", 7, 0.4f)).autoCorrection) // not "прочитать"
    }

    @Test
    fun `with fewer corrections set the nearer word must lead the typed one as any does (#923)`() {
        val gentle = TestData.corrector("ru")
        var kept = 0
        for (step in 1..40) {
            gentle.strength = -step / 4.0
            val r = gentle.correct("чеоно", null, beside("чеоно", 2, -0.4f))
            assertNotEquals("at ${gentle.strength}: $r", "верно", r.autoCorrection)
            val near = r.candidates().first { it.text == "черно" }
            if (r.autoCorrection == null) kept++
            else assertTrue("at ${gentle.strength}: $r", near.score - r.typedScore >= -gentle.strength)
        }
        assertTrue("kept $kept times", kept in 1..39) // both sides of the bar are seen
    }

    @Test
    fun `a common word that leads by far still goes in over a neighbour key (#923)`() {
        assertEquals("очень", ru.correct("осннь", "она", beside("осннь", 3, 0.4f)).autoCorrection) // not "осень"
        assertEquals("нужно", ru.correct("нудго", "мне", beside("нудго", 3, 0.3f)).autoCorrection) // not "нудно"
    }

    @Test
    fun `touches that are not all known are no touches (#924)`() {
        // A word picked up from the text has nulls for its letters, the one typed after it has its touch.
        val cases = listOf("мома" to null, "мома" to "из", "мома" to BigramModel.START, "шкслу" to "в", "будчт" to "и", "сешя" to null, "бальшого" to "фигурка")
        for ((typed, context) in cases) {
            val unknown = ru.correct(typed, context)
            for (touches in listOf(typed.map { null }, typed.dropLast(1).map { null } + Touch(0f, 0f))) {
                assertEquals("$typed after $context, $touches", unknown.autoCorrection, ru.correct(typed, context, touches).autoCorrection)
            }
        }
        // With them known the common word goes in, so the lists above do tell the two apart.
        assertNotEquals("будет", ru.correct("будчт", "и").autoCorrection)
        assertEquals("будет", ru.correct("будчт", "и", centred("будчт")).autoCorrection)
    }
    @Test
    fun `a far wrong letter is still put right where no longer word is near (#895)`() {
        assertEquals("сегодня", ru.correct("сеьодня", null, centred("сеьодня")).autoCorrection)
        assertEquals("больше", ru.correct("больши", "и").autoCorrection) // a slip of spelling, not "большим"
    }

    @Test
    fun `a particle with a letter lost or doubled gives the hyphenated word (#895)`() {
        val cases = listOf("чтотто" to "что-то", "ктотто" to "кто-то", "гдетто" to "где-то", "кактто" to "как-то",
            "гдет" to "где-то", "какт" to "как-то", "когдат" to "когда-то", "Кудат" to "Куда-то")
        for ((typed, meant) in cases) for (context in listOf(BigramModel.START, "и")) {
            if (typed[0].isUpperCase() && context != BigramModel.START) continue // a name there
            val r = ru.correct(typed, context)
            assertEquals("$typed after $context: $r", meant, r.autoCorrection)
            assertEquals("$typed after $context: $r", meant, r.suggestions.first().text)
        }
    }

    @Test
    fun `the first letter of a particle doubled gives the hyphenated word (#1018)`() {
        for (context in listOf(null, BigramModel.START, "и", "что")) for ((typed, meant) in listOf(
            "почемутто" to "почему-то", "вообщетто" to "вообще-то", "наконецтто" to "наконец-то", "чтотто" to "что-то",
            "когданнибудь" to "когда-нибудь",
        )) {
            val r = ru.correct(typed, context)
            assertEquals("$typed after $context: $r", meant, r.autoCorrection)
        }
        // "тут" is a word: its own "-то", not "ту-то".
        assertNotEquals("ту-то", ru.correct("тутто").autoCorrection)
    }

    @Test
    fun `the last letter of a particle lost, by how often the word stands with it (#1018)`() {
        for (context in listOf(BigramModel.START, "и", "что")) {
            for ((typed, meant) in listOf("вообщет" to "вообще-то", "наконецт" to "наконец-то")) {
                assertEquals("$typed after $context", meant, ru.correct(typed, context).autoCorrection)
            }
            // "почему" alone is 143 times as common: it goes in, "почему-то" is second.
            val r = ru.correct("почемут", context)
            assertEquals("$r", "почему", r.autoCorrection)
            assertEquals("$r", listOf("почему", "почему-то"), r.suggestions.take(2).map { it.text })
            // A verb form the dictionary lacks, and "муж" with one key wrong: no particle is read into them.
            assertNotEquals("толку-то", ru.correct("толкут", context).autoCorrection)
            assertEquals("муж", ru.correct("мыж", context).autoCorrection)
        }
    }

    @Test
    fun `where the letter left over may be a brushed key the hyphenated word is only offered (#895)`() {
        for ((typed, meant) in listOf("чтот" to "что-то", "ктот" to "кто-то")) for (context in listOf(BigramModel.START, "и")) {
            val r = ru.correct(typed, context)
            assertNotEquals("$typed after $context: $r", meant, r.autoCorrection)
            assertTrue("$typed after $context: $r", r.suggestions.take(3).any { it.text == meant })
        }
        val hyphens = Hyphens(TestData.lexicon("ru"), HyphenParticles(listOf("то", "либо", "нибудь"), listOf("кое")))
        assertEquals("как-то", hyphens.ofJoinedCut("какт"))
        assertNull(hyphens.ofJoinedCut("кот")) // a word
        assertNull(hyphens.ofJoinedCut("домт")) // no particle goes on "дом"
    }

    @Test
    fun `the word that goes in is always among the logged candidates, with its score (#924)`() {
        for (typed in listOf("чеоно", "мома", "большу", "чтотто", "привкт", "улицц", "машиан", "спосибо", "сдесь")) {
            for (size in listOf(1, 2, 8)) {
                val r = TestData.corrector("ru", Corrector.Config(maxResults = size)).correct(typed, "из", centred(typed))
                val word = r.autoCorrection ?: continue
                val logged = r.candidates()
                assertTrue("$typed: $r", logged.any { it.text.equals(word, ignoreCase = true) })
                assertEquals("the strip's own list comes first", r.suggestions, logged.take(r.suggestions.size))
            }
        }
        val put = Corrector.Suggestion("сома", -20.0, 0.9, Corrector.Kind.CORRECTION)
        val first = Corrector.Suggestion("дома", -10.0, 2.5, Corrector.Kind.CORRECTION)
        val result = Corrector.Result("мома", listOf(first), "сома", false, -15.0, unlisted = put)
        assertEquals(listOf(first, put), result.candidates())
        assertEquals(listOf(first), result.copy(autoCorrection = null).candidates())
    }

    @Test
    fun `a long word with one far key goes in where the next words need a slip more (#1114)`() {
        val cases = listOf(
            "ru" to listOf(Triple("дкзайну", null, "дизайну"), Triple("экзахен", "сдал", "экзамен"), Triple("срмдство", "одно", "средство")),
            "en" to listOf(Triple("tezcher", "our", "teacher"), Triple("valujble", "leave", "valuable")),
            "he" to listOf(Triple("משסמשים", "אתם", "משתמשים")),
        )
        for ((language, words) in cases) for ((typed, context, meant) in words) for (touches in listOf(null, centred(typed))) {
            val r = RegressionSet.corrector(language).correct(typed, context, touches)
            assertEquals("$typed after $context: $r", meant, r.autoCorrection)
        }
    }

    @Test
    fun `a far key is only offered where another word is one slip away too, or the word is short (#1114)`() {
        for ((typed, context, first) in listOf(
            Triple("отэуда", BigramModel.START, "откуда"), // or "оттуда"
            Triple("хорошде", "занял", "хорошие"), // or "хорошее"
            Triple("школж", "все", "школы"), // five letters
        )) {
            val r = ru.correct(typed, context, centred(typed))
            assertNull("$typed after $context: $r", r.autoCorrection)
            assertEquals("$typed after $context: $r", first, r.suggestions.first().text)
        }
    }

    @Test
    fun `a likelier word one far key away goes in before one that needs two changes or another length (#1134)`() {
        val he = RegressionSet.corrector("he")
        val r = he.correct("תודח", BigramModel.START, centred("תודח"))
        assertEquals(r.toString(), "תודה", r.autoCorrection) // not "תודיע", a letter replaced and one added
        for ((language, typed, context) in listOf(Triple("ru", "личцо", "я"), Triple("en", "worvd", "the"))) {
            val word = RegressionSet.corrector(language).correct(typed, context, centred(typed))
            assertEquals("$typed after $context: $word", mapOf("личцо" to "лично", "worvd" to "world")[typed], word.autoCorrection)
        }
    }

    @Test
    fun `the touches of real taps, a little off the middle, change nothing in that (#1134)`() {
        // From the log of a tablet: "תודה" leads "תודיעי", a longer form of the "תודיע" it goes in before, by just under the lead asked for.
        val taps = listOf(Touch(0.09f, -0.03f), Touch(-0.01f, -0.03f), Touch(-0.01f, -0.03f), Touch(-0.02f, -0.03f))
        val r = RegressionSet.corrector("he").correct("תודח", BigramModel.START, taps)
        assertEquals(r.toString(), "תודה", r.autoCorrection)
    }

    @Test
    fun `a word of another length that leads or nearly leads a far key still goes in (#1134)`() {
        assertEquals("всецело", ru.correct("вецело", "зрения", centred("вецело")).autoCorrection) // not "весело"
        val en = RegressionSet.corrector("en")
        assertEquals("sugar", en.correct("suar", "all", centred("suar")).autoCorrection) // not "star"
    }
}
