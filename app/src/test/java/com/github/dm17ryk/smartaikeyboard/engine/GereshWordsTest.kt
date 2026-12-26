package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hebrew words written with a geresh (#761): "צ'יפס", "ג'ינס", "ג'ירפה", "צ'כיה". */
class GereshWordsTest {
    private val he = TestData.corrector("he")
    private val lexicon = TestData.lexicon("he")

    /** Words of the issue and the most used ones of the subtitles: the first of each a place or a thing, the rest names. */
    private val words = listOf("צ'יפס", "ג'ינס", "ג'ירפה", "צ'כיה", "צ'ילה", "ג'ון", "ג'ק", "ג'ורג", "צ'רלי", "ג'ימי", "אנג'לס", "ז'קט", "ג'אז", "חבר'ה", "קולג'", "סנדוויץ'", "מאץ'", "פיץ'")

    @Test
    fun `the words are known with the apostrophe and with the geresh`() {
        for (w in words) {
            assertTrue("$w in the list", lexicon.contains(w))
            assertTrue("$w known", he.isKnown(w))
            assertTrue("$w known as typed with a geresh", he.isKnown(w.replace('\'', '׳')))
            assertTrue("$w in the dictionary", he.inDictionary(w.replace('\'', '׳')))
            assertEquals(w, lexicon.rank(w), lexicon.rank(w.replace('\'', '׳')))
        }
    }

    @Test
    fun `a typed word with a geresh is the word of the list, as typed`() {
        for (w in words) for (typed in listOf(w, w.replace('\'', '׳'))) {
            val r = he.correct(typed, "אכלתי")
            assertTrue("$typed is known", r.typedIsKnown)
            assertNull("$typed is not changed", r.autoCorrection)
        }
    }

    @Test
    fun `nearly every word of the list is left as typed, with either mark`() {
        // The 18 above are strict; of the rest a rare word may still go to a commoner one, as any rare word does.
        val changed = ArrayList<String>()
        var checked = 0
        for (w in lexicon.words().filter { '\'' in it }) for (typed in listOf(w, w.replace('\'', '׳'))) {
            checked++
            val r = he.correct(typed, "אכלתי")
            if (r.autoCorrection != null) changed += "$typed -> ${r.autoCorrection}"
        }
        assertTrue("many words checked: $checked", checked > 8000)
        assertTrue("${changed.size} of $checked changed, e.g. ${changed.take(25)}", changed.size * 100 <= checked)
    }

    @Test
    fun `the user's own mark is kept for a word typed without one`() {
        val own = TestData.corrector("he")
        own.addUserWord("צ׳ולנט")
        val r = own.correct("צולנט", "אכלתי")
        val texts = r.suggestions.map { it.text } + listOfNotNull(r.autoCorrection)
        assertTrue("the user's word is offered with their mark: $texts", "צ׳ולנט" in texts)
        assertTrue("never with the other mark: $texts", "צ'ולנט" !in texts)
    }

    @Test
    fun `the list has marks only inside a word or after a letter that takes a geresh at its end`() {
        val marked = lexicon.words().filter { '\'' in it || '׳' in it }
        assertTrue("some words with a geresh: ${marked.size}", marked.size > 4000)
        val bad = marked.filter { !Regex("[א-ת]+(?:'[א-ת]+){1,3}|[א-ת]+(?:'[א-ת]+){0,2}[גדזץתטח]'").matches(it) }
        assertEquals("words with a mark in a place it is not written: ${bad.take(20)}", emptyList<String>(), bad)
        // The ones that end in פ are the loan words of #868 (ג'יפ, צ'יפ), counted by their own rule.
        assertTrue(marked.none { it.last() in "כמנצ" })
        // The spoken word ("guys") and the ones with a geresh at the end are words; the abbreviation points and
        // a common word with a closing quote after it are not.
        for (w in listOf("חבר'ה", "החבר'ה", "קולג'", "סנדוויץ'", "מאץ'", "פיץ'", "סמית'", "בייג'ינג", "ג'ורג'", "ג'ינג'י", "צ'רצ'יל"))
            assertTrue("$w in the list", lexicon.contains(w))
        for (w in listOf("גב'", "מס'", "דר'", "רח'", "דקות'", "מאוד'", "להיות'", "מ'קמרפי", "א'כבוד"))
            assertFalse("$w is not in the list", lexicon.contains(w))
    }

    @Test
    fun `a word typed without its geresh that the keys split in two gets it`() {
        // "גירפה" was changed to "ג ירפה" before the list had the word. A typo put right ("אוצו" for "אותו") stays.
        assertFalse("גירפה is no word", he.isKnown("גירפה"))
        assertEquals("ג'ירפה", he.correct("גירפה", "אכלתי").autoCorrection)
        assertEquals("ג'ירפה", he.correct("גירפה", BigramModel.START).autoCorrection)
        assertEquals("אותו", he.correct("אוצו", "לפגוש").autoCorrection)
    }

    @Test
    fun `a word without a geresh that is a word is never changed to the one with it`() {
        // The words the issue names, close to the new ones, and every word of the list that is one: "גינס", "ציפס".
        // A rare one is changed to a commoner word as before ("צה" -> "מה"); never to a word with a geresh.
        val changed = ArrayList<String>()
        var checked = 0
        for (w in lexicon.words().filter { '\'' in it }) {
            val plain = w.replace("'", "")
            if (!lexicon.contains(plain)) continue
            checked++
            for (before in listOf("אכלתי", BigramModel.START)) {
                val r = he.correct(plain, before)
                if (r.autoCorrection?.contains('\'') == true) changed += "$before $plain -> ${r.autoCorrection}"
            }
        }
        assertTrue("some pairs checked: $checked", checked > 50)
        assertEquals("words typed right that are changed to one with a geresh: ${changed.take(30)}", emptyList<String>(), changed)
        for (plain in listOf("גינס", "ציפס", "גון", "גו")) assertNull(plain, he.correct(plain, "אכלתי").autoCorrection)
    }

    @Test
    fun `what is offered for a word typed with a geresh is written with the mark the user typed`() {
        for ((typed, other) in listOf("צ׳יפ" to "צ'יפ", "ג׳ינז" to "ג'ינז", "ג׳ירפ" to "ג'ירפ")) {
            val geresh = he.correct(typed, "אכלתי")
            val apostrophe = he.correct(other, "אכלתי")
            val offers = geresh.suggestions.map { it.text } + listOfNotNull(geresh.autoCorrection)
            assertTrue("$typed: something is offered with its mark: $offers", offers.any { '׳' in it })
            assertTrue("$typed: no word with the other mark: $offers", offers.none { '\'' in it })
            // The same word typed with the apostrophe is answered the same, written with the apostrophe.
            assertEquals(typed, apostrophe.suggestions.map { it.text.replace('\'', '׳') }, geresh.suggestions.map { it.text })
            assertEquals(typed, apostrophe.autoCorrection?.replace('\'', '׳'), geresh.autoCorrection)
            assertTrue("$other: the apostrophe stays", (apostrophe.suggestions.map { it.text } + listOfNotNull(apostrophe.autoCorrection)).none { '׳' in it })
        }
    }

    @Test
    fun `a word with both marks is answered as the word with one, its own marks put back by position`() {
        for (typed in listOf("ג'ורג׳ינכ", "ג׳ורג'ינכ", "צ'יפ׳ס", "ג׳ינז", "ג'ירפ׳")) {
            val folded = typed.replace('׳', '\'')
            val mixed = he.correct(typed, "אכלתי")
            val plain = he.correct(folded, "אכלתי")
            val offers = mixed.suggestions.map { it.text } + listOfNotNull(mixed.autoCorrection)
            assertEquals("$typed: same offers as $folded", plain.suggestions.map { it.text }, mixed.suggestions.map { it.text.replace('׳', '\'') })
            assertEquals("$typed: same correction as $folded", plain.autoCorrection, mixed.autoCorrection?.replace('׳', '\''))
            for (o in offers) for (i in o.indices) {
                if (i < typed.length && o.replace('׳', '\'')[i] == '\'' && typed[i] in "'׳") {
                    assertEquals("$typed: the mark at $i of $o is the user's", typed[i], o[i])
                }
            }
        }
    }

    @Test
    fun `the text check reads a word with either mark as one word`() {
        for (mark in listOf("'", "׳")) {
            assertEquals(listOf("אכלתי", "צ${mark}יפס", "היום"), CheckRules.tokens("אכלתי צ${mark}יפס היום").map { it.text })
        }
    }

    @Test
    fun `the abbreviations with a gershayim and their parts are not changed`() {
        // Typed with the ASCII quote the keyboard cuts them in two words, as Wikipedia writes them: what the
        // list does with each part is what it did without the words with a geresh.
        val without = TestData.correctorLeaving("he", lexicon.words().filter { '\'' in it }.toSet())
        for (abbreviation in listOf("צה\"ל", "חז\"ל", "ארה\"ב", "יו\"ר", "מנכ\"ל", "ד\"ר", "ש\"ח", "ק\"ג", "ס\"מ", "בע\"מ", "לפנה\"ס", "להט\"ב")) {
            var before: String? = "אכלתי"
            for (part in abbreviation.split('"')) {
                assertEquals("$abbreviation: $part", without.correct(part, before).autoCorrection, he.correct(part, before).autoCorrection)
                before = part
            }
        }
    }
}
