package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sentence and word finders of Delete (#406, #407). Words are made up where they can be. */
class TextUnitsTest {
    private fun leftAfterSentences(before: String, n: Int = 1) = before.dropLast(TextUnits.sentencesBack(before, n))
    private fun leftAfterSentenceForward(after: String) = after.drop(TextUnits.sentenceForward(after))

    @Test
    fun `one sentence back is the one the cursor is in, the spaces before it stay`() {
        assertEquals("Zorbly quintap. ", leftAfterSentences("Zorbly quintap. Flumox wends"))
        assertEquals("Zorbly quintap! ", leftAfterSentences("Zorbly quintap! Flumox wends? "))
        assertEquals("", leftAfterSentences("Flumox wends"))
    }

    @Test
    fun `right after an end mark the sentence that ends there goes`() {
        assertEquals("Zorbly quintap. ", leftAfterSentences("Zorbly quintap. Flumox wends."))
        assertEquals("Zorbly quintap. ", leftAfterSentences("Zorbly quintap. Flumox wends?! "))
        assertEquals("Zorbly. Wait... ", leftAfterSentences("Zorbly. Wait... what… "))
    }

    @Test
    fun `more steps take more sentences, and never more than the text`() {
        val text = "One plim. Two plom! Three plum? Four"
        assertEquals("One plim. Two plom! Three plum? ", leftAfterSentences(text, 1))
        assertEquals("One plim. Two plom! ", leftAfterSentences(text, 2))
        assertEquals("One plim. ", leftAfterSentences(text, 3))
        assertEquals("", leftAfterSentences(text, 4))
        assertEquals("", leftAfterSentences(text, 9))
        assertEquals(0, TextUnits.sentencesBack(text, 0))
        assertEquals(0, TextUnits.sentencesBack("", 3))
    }

    @Test
    fun `a line break ends a sentence`() {
        assertEquals("Dear Zorb,\n", leftAfterSentences("Dear Zorb,\nthe plim is here"))
        assertEquals("Dear Zorb,\n\n", leftAfterSentences("Dear Zorb,\n\nThe plim is here.\n"))
        assertEquals("", leftAfterSentences("Dear Zorb,\n"))
    }

    @Test
    fun `closing quotes and brackets stay with their sentence`() {
        assertEquals("He said \"Hi.\" ", leftAfterSentences("He said \"Hi.\" Then he left"))
        assertEquals("(Plim plom.) ", leftAfterSentences("(Plim plom.) Next one"))
    }

    @Test
    fun `russian sentences, and an abbreviation with a dot inside does not end one`() {
        assertEquals("Это первое. ", leftAfterSentences("Это первое. Второе, т.е. последнее"))
        assertEquals("", leftAfterSentences("Т.е. всё"))
        assertEquals("Мы пришли! ", leftAfterSentences("Мы пришли! Кто там? "))
    }

    @Test
    fun `an english abbreviation such as e_g_ is not a sentence end`() {
        assertEquals("Take some. ", leftAfterSentences("Take some. Fruit, e.g. plims and ploms"))
        assertEquals("", leftAfterSentences("e.g."))
        // Dots alone are never trouble.
        assertEquals("", leftAfterSentences("..."))
        assertEquals(". . ", leftAfterSentences(". . ."))
    }

    @Test
    fun `hebrew is the same logical text, right to left on the screen`() {
        assertEquals("שלום רב. ", leftAfterSentences("שלום רב. מה שלומך היום"))
        assertEquals("שלום רב. ", leftAfterSentences("שלום רב. מה שלומך? "))
        assertEquals("", leftAfterSentences("צה״ל הגיע"))
    }

    @Test
    fun `arabic, urdu and chinese end marks`() {
        assertEquals("كيف حالك؟ ", leftAfterSentences("كيف حالك؟ أنا بخير"))
        assertEquals("یہ ہے۔ ", leftAfterSentences("یہ ہے۔ وہ ہے"))
        // No space after a Chinese full stop.
        assertEquals("你好。", leftAfterSentences("你好。我很好"))
        assertEquals("你好。", leftAfterSentences("你好。我很好！"))
    }

    @Test
    fun `forward a sentence goes up to its end marks with the spaces after them`() {
        assertEquals("Flumox wends.", leftAfterSentenceForward("Zorbly quintap. Flumox wends."))
        assertEquals("", leftAfterSentenceForward("Zorbly quintap."))
        assertEquals("Second, т.е. last.", leftAfterSentenceForward(" Первое! Second, т.е. last."))
        assertEquals("Then.", leftAfterSentenceForward("Use e.g. plims. Then."))
        assertEquals("我很好", leftAfterSentenceForward("你好。我很好"))
    }

    @Test
    fun `forward a line break stays for the next step`() {
        assertEquals("\nnext line", leftAfterSentenceForward("this line\nnext line"))
        assertEquals("", leftAfterSentenceForward("\nnext line"))
    }

    @Test
    fun `a word forward is the spaces before it, then the word`() {
        assertEquals(" two three", "one two three".drop(TextUnits.wordForward("one two three")))
        assertEquals(" three", " two three".drop(TextUnits.wordForward(" two three")))
        assertEquals(", world", "hello, world".drop(TextUnits.wordForward("hello, world")))
        assertEquals(" עולם", "שלום עולם".drop(TextUnits.wordForward("שלום עולם")))
        assertEquals(0, TextUnits.wordForward(""))
    }

    @Test
    fun `text without spaces is split into words, never taken whole`() {
        for (text in listOf("我们今天去学校", "ありがとうございます", "สวัสดีครับเพื่อน")) {
            val back = TextUnits.wordBack(text)
            assertTrue("$text back $back", back in 1 until text.length)
            val forward = TextUnits.wordForward(text)
            assertTrue("$text forward $forward", forward in 1 until text.length)
        }
        // Latin before the Chinese is a word of its own.
        assertTrue(TextUnits.wordBack("plim 学校") in 1..2)
        assertEquals(1, TextUnits.wordBack("plim学"))
        assertEquals(4, TextUnits.wordForward("plim学"))
    }

    @Test
    fun `a word keeps the combining marks on its letters, both ways`() {
        // Latin a with a combining acute.
        assertEquals(" next", "a\u0301bc next".drop(TextUnits.wordForward("a\u0301bc next")))
        assertEquals(4, TextUnits.wordBack("next a\u0301bc"))
        assertEquals(5, TextUnits.wordBack("cafe\u0301"))
        // Devanagari virama and vowel sign: नमस्ते.
        val namaste = "\u0928\u092E\u0938\u094D\u0924\u0947"
        assertEquals(6, TextUnits.wordForward("$namaste \u0926\u0941\u0928\u093F\u092F\u093E"))
        assertEquals(6, TextUnits.wordBack("\u0926\u0941\u0928\u093F\u092F\u093E $namaste"))
        // Hebrew with niqqud: שָׁלוֹם.
        val shalom = "\u05E9\u05B8\u05C1\u05DC\u05D5\u05B9\u05DD"
        assertEquals(7, TextUnits.wordForward("$shalom \u05E2\u05D5\u05DC\u05DD"))
        assertEquals(7, TextUnits.wordBack("\u05E2\u05D5\u05DC\u05DD $shalom"))
    }

    @Test
    fun `an emoji joined with zero-width joiners or a skin tone is never split`() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals(family.length, TextUnits.wordForward(family + "plim"))
        assertEquals(family.length, TextUnits.wordBack("plim$family"))
        val thumb = "\uD83D\uDC4D\uD83C\uDFFD"
        assertEquals(thumb.length, TextUnits.wordForward(thumb + "ok"))
        assertEquals(thumb.length, TextUnits.wordBack("ok$thumb"))
    }

    @Test
    fun `a sentence keeps its marks too`() {
        assertEquals("Cafe\u0301. ", leftAfterSentences("Cafe\u0301. Ni\u0303o plim"))
        assertEquals("Ni\u0303o plim", leftAfterSentenceForward("Cafe\u0301. Ni\u0303o plim"))
    }

    @Test
    fun `closing quotes after a chinese end mark go with their sentence, space or not`() {
        assertEquals("\u300C\u4E00\u3002\u300D", leftAfterSentences("\u300C\u4E00\u3002\u300D\u4E8C\u3002"))
        assertEquals("", leftAfterSentences("\u300C\u4E00\u3002\u300D\u4E8C\u3002", 2))
        assertEquals("\u300C\u306F\u3044\uFF01\u300D", leftAfterSentences("\u300C\u306F\u3044\uFF01\u300D\u6B21\u3067\u3059"))
        assertEquals("\u4E8C\u3002", leftAfterSentenceForward("\u300C\u4E00\u3002\u300D\u4E8C\u3002"))
    }

    @Test
    fun `latin closing quotes after an end mark go with their sentence`() {
        assertEquals("He said \"Hi.\" ", leftAfterSentences("He said \"Hi.\" Then"))
        assertEquals("Then", leftAfterSentenceForward("He said \"Hi.\" Then"))
        assertEquals("She said \u201CNo!\u201D ", leftAfterSentences("She said \u201CNo!\u201D Then she left"))
    }

    @Test
    fun `an end mark in emoji form still ends its sentence, both ways`() {
        for (end in listOf("\u203C\uFE0F", "\u2049\uFE0F", "!\uFE0F")) {
            val text = "First$end Second"
            assertEquals(text, "First$end ", leftAfterSentences(text))
            assertEquals(text, "Second", leftAfterSentenceForward(text))
            // The cursor right after it: the sentence it ends goes.
            assertEquals(text, "One. ", leftAfterSentences("One. Two$end"))
        }
        assertEquals("Hi!\uFE0F ", leftAfterSentences("Hi!\uFE0F there"))
        assertEquals("there", leftAfterSentenceForward("Hi!\uFE0F there"))
    }

    @Test
    fun `a count that reaches the edge of a short read keeps the character it may cut`() {
        // A read that is the whole text: nothing is held back.
        assertEquals(3, TextUnits.safeForward("abc", 3, whole = true))
        assertEquals(3, TextUnits.safeBack("abc", 3, whole = true))
        // Short of the edge: nothing to hold back either.
        assertEquals(2, TextUnits.safeForward("abc", 2, whole = false))
        // The read ends on "a" whose accent may follow, or on half an emoji.
        assertEquals(2, TextUnits.safeForward("aaa", 3, whole = false))
        assertEquals(1, TextUnits.safeForward("!\uD83D", 2, whole = false))
        // The read starts on an accent or half an emoji: that piece stays with what came before it.
        assertEquals(2, TextUnits.safeBack("\u0301ab", 3, whole = false))
        assertEquals(2, TextUnits.safeBack("\uDE00ab", 3, whole = false))
        assertEquals(2, TextUnits.safeBack("\u200D\uD83D\uDC67ab", 5, whole = false))
    }

    @Test
    fun `a short read that ends or starts in flags deletes whole flags only`() {
        val us = "\uD83C\uDDFA\uD83C\uDDF8" // two regional indicators: one flag, 4 units
        val u = "\uD83C\uDDFA" // half of it
        // After the cursor: 20 whole flags read; the last one stays, the 19 before it go.
        val flags = us.repeat(20)
        assertEquals(76, TextUnits.safeForward(flags, 80, whole = false))
        // The read ends after half a flag: only the half stays.
        assertEquals(80, TextUnits.safeForward(flags + u, 82, whole = false))
        // The read ends in the middle of the half's surrogate pair.
        assertEquals(80, TextUnits.safeForward(flags + "\uD83C", 81, whole = false))
        // Before the cursor: the read starts on the second half of a flag, which stays alone.
        val half = "\uD83C\uDDF8"
        assertEquals(80, TextUnits.safeBack(half + flags, 82, whole = false))
        // The read starts on a whole flag: that flag stays, as the character at a cut does.
        assertEquals(76, TextUnits.safeBack(flags, 80, whole = false))
        // The read starts in a cut surrogate pair: only that piece stays.
        assertEquals(80, TextUnits.safeBack("\uDDF8" + flags, 81, whole = false))
        assertEquals(80, TextUnits.safeBack("\uDDFA" + half + flags, 83, whole = false))
    }

    @Test
    fun `a flag is one character for word and sentence steps`() {
        val us = "\uD83C\uDDFA\uD83C\uDDF8"
        assertEquals(4, TextUnits.wordBack("a $us$us".substring(0, 6)))
        assertEquals(8, TextUnits.wordForward("$us$us a"))
    }
}