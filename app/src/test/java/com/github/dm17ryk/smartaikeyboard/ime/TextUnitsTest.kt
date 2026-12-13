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
}
