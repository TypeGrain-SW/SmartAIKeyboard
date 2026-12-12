package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the keyboard may learn on its own (#89): the same rule for every alphabet. Made-up words. */
class LearnRuleTest {

    @Test
    fun `words of any alphabet look like words`() {
        for (w in listOf(
            "blorptix", "Blorptix", "куздра", "Куздра", "זבנגו",
            "за́мок", // a stress mark
            "גּוּזִי", // niqqud and a dagesh
            "ג׳ירבו", "תנ״ש", "פיג׳", // geresh and gershayim
            "блуп-то", "o'blorp", "o’blorp", // a hyphen or an apostrophe between letters
            "ok", "μπλορπ", "食べる", // Greek; kanji and kana in one word
            "mmhm", "сс", // a letter twice in a row is fine
        )) assertTrue(w, LearnRule.looksLikeWord(w))
    }

    @Test
    fun `key mashing, mixed alphabets and glued marks do not`() {
        for (w in listOf(
            "qzxxxw", "фывааапр", "ааааа", "zzz", // the same letter three times in a row
            "куздrа", "blоrp", // a Cyrillic word with a Latin "r", a Latin word with a Cyrillic "о"
            "блорп!", "(блорп", "blorp.", "blorp,", // punctuation glued on
            "blorp2", "2blorp", "бло рп", "blorp\t", // digits, spaces
            "-blorp", "blorp-", "blo--rp", "blorp'", "'blorp", // a joiner not between letters
            "׳זבנגו", // a geresh before any letter
            "q", "", "-", // too short
            "blorp".repeat(7), // too long: 35 letters
            "blorp😀", // an emoji
        )) assertFalse(w, LearnRule.looksLikeWord(w))
    }

    @Test
    fun `a word is confirmed only once it was kept in an earlier message`() {
        assertFalse(LearnRule.confirmed("куздра", usesBefore = 0.0))
        assertTrue(LearnRule.confirmed("куздра", usesBefore = 1.0))
        assertTrue(LearnRule.confirmed("זבנגו", usesBefore = 2.0))
        assertFalse(LearnRule.confirmed("фывааапр", usesBefore = 5.0))
    }
}
