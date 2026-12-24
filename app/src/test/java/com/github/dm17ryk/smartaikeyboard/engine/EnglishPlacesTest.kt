package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * Israel's towns in English (#748): each word of the English name of a town of Israel, from the Wikidata
 * snapshot (tools/wikidata_names/places.tsv), and the other spellings of the hand list ("Herzlia",
 * "Akko"), listed with its capital by tools/make_proper_nouns.py. A word the dictionary lacked is added;
 * one that is an ordinary word too is only offered or left alone; the tool's table
 * (make_proper_nouns_out/places_en.txt) says what became of each.
 */
class EnglishPlacesTest {

    private val en = TestData.corrector("en", withNames = true)
    private val lexicon = TestData.lexicon("en")
    private val names = TestData.properNouns("en")

    @Test
    fun `towns typed in lower case stay and get their capital (the issue)`() {
        for ((before, typed, want) in listOf(
            "in" to "ashdod" to "Ashdod", "in" to "netanya" to "Netanya", "in" to "herzliya" to "Herzliya",
            "in" to "herzlia" to "Herzlia", "from" to "rehovot" to "Rehovot", "from" to "rechovot" to "Rechovot",
            "in" to "karmiel" to "Karmiel", "in" to "carmiel" to "Carmiel", "in" to "tzfat" to "Tzfat",
            "in" to "akko" to "Akko", "in" to "raanana" to "Raanana", "in" to "safed" to "Safed", "in" to "elad" to "Elad",
        ).map { (pair, want) -> Triple(pair.first, pair.second, want) }) {
            assertTrue(typed, lexicon.contains(typed))
            assertEquals("$before $typed", want, en.correct(typed, before).autoCorrection)
        }
    }

    /**
     * A town of 20,000 people whose whole name is a slip of a frequent word ("Lod", "pod"; "Safed", "saved")
     * is listed and known, and gets its capital. A word of a longer name that is such a slip ("Hod" of
     * "Hod HaSharon", "Makr" of "Jadeidi-Makr") is not taken: nobody types it alone, and the slip is put
     * right as before ("makr" -> "make"). How a whole name fares against its slip is #764's.
     */
    @Test
    fun `a town's whole name one slip from a frequent word is known, a word of a longer name is not`() {
        val wrong = ArrayList<String>()
        fun check(before: String, typed: String, want: String?) {
            val got = en.correct(typed, before).autoCorrection
            if (got != want) wrong += "$before $typed: $got, not $want"
        }
        for (word in listOf("lod", "safed", "elad")) {
            assertTrue(word, lexicon.contains(word))
            assertEquals(word, false, names.lookup(word)?.ambiguous)
        }
        check("to", "lod", "Lod")
        check("the", "safed", "Safed")
        check(BigramModel.START, "elad", "Elad")
        for (word in listOf("hod", "nof", "amr", "makr")) {
            assertFalse(word, lexicon.contains(word))
            assertNull(word, names.lookup(word))
            for (before in listOf(BigramModel.START, "the", "to", "i", "a")) {
                val got = en.correct(word, before).autoCorrection
                if (got != null && got.equals(word, ignoreCase = true)) wrong += "$before $word: $got"
            }
        }
        check("to", "makr", "make")
        check("the", "amr", "arm")
        check("a", "hod", "god")
        check("to", "nof", "not")
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /**
     * Typed with its capital inside a sentence ("I live in Lod", "near Hod HaSharon"), such a town stays as
     * typed. Not yet "in Nof" ("Not") and "jadeidi Makr" ("Make"): a word the dictionary lacks, typed with a
     * capital by hand, that a slip of a frequent word types; left for #743.
     */
    @Test
    fun `a short town typed with its capital stays as typed`() {
        val wrong = ArrayList<String>()
        for ((before, typed) in listOf(
            "in" to "Lod", "near" to "Hod", "hod" to "HaSharon", "nof" to "HaGalil", "shefa" to "Amr",
            "bnei" to "Brak", "in" to "Brak",
        )) {
            val got = en.correct(typed, before).autoCorrection ?: typed
            if (got != typed) wrong += "$before $typed: $got"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** Each word of a name of two words gets its capital: "petah tikva", "beer sheva", "ramat gan". */
    @Test
    fun `each word of a two-word name gets its capital`() {
        for ((before, typed, want) in listOf(
            Triple("in", "petah", "Petah"), Triple("petah", "tikva", "Tikva"), Triple("in", "petach", "Petach"),
            Triple("beer", "sheva", "Sheva"), Triple("in", "ramat", "Ramat"), Triple("ramat", "gan", "Gan"),
            Triple("in", "kfar", "Kfar"), Triple("kfar", "saba", "Saba"), Triple("in", "bnei", "Bnei"),
            Triple("bnei", "brak", "Brak"), Triple("hod", "hasharon", "HaSharon"), Triple("nof", "hagalil", "HaGalil"),
        )) {
            assertEquals("$before $typed", want, en.correct(typed, before).autoCorrection)
        }
    }

    /** A town is the rarest word (count 1): a slip in it is put right when nothing likelier is near, else offered. */
    @Test
    fun `a slip in a town is fixed to the town or offered`() {
        for ((typed, want) in listOf("ashdpd" to "Ashdod", "herzliua" to "Herzliya")) {
            assertEquals(typed, want, en.correct(typed, "in").autoCorrection)
        }
        for ((typed, want) in listOf("netamya" to "Netanya")) {
            assertTrue(typed, want in en.correct(typed, "in").suggestions.take(3).map { it.text })
        }
    }

    /** "bat" of "Bat Yam", "beer" of "Beer Sheva", "acre" of "Acre": everyday words, never capitalised by themselves. */
    @Test
    fun `an everyday word of a town's name gets no capital`() {
        for (word in listOf("bat", "yam", "beer", "acre", "umm")) {
            assertNull(word, names.lookup(word)?.takeUnless { it.ambiguous })
            val auto = en.correct(word, "the").autoCorrection
            assertTrue("$word -> $auto", auto == null || auto.first().isLowerCase())
        }
    }

    /** Each word of the table is what the lists say: a name is listed, an offered one offered, one not taken unknown. */
    @Test
    fun `every word of the table is listed as its outcome says`() {
        val rows = tableRows()
        assertTrue(rows.size > 100)
        for (row in rows) {
            val (form, outcome) = row[0] to row[7]
            val word = form.lowercase()
            when {
                outcome.startsWith("name") -> {
                    assertEquals(form, form, names.lookup(word)?.form)
                    assertEquals(form, false, names.lookup(word)?.ambiguous)
                    assertTrue(form, lexicon.contains(word))
                }
                outcome.startsWith("offered") -> assertEquals(form, true, names.lookup(word)?.ambiguous)
                outcome.startsWith("not taken: fewer") || outcome.startsWith("not listed") -> Unit
                outcome.startsWith("not taken") -> assertFalse(form, lexicon.contains(word))
                outcome == "listed by another rule" -> assertTrue(form, names.lookup(word) != null)
                else -> error("$form: unknown outcome $outcome")
            }
        }
    }

    /** The share of the words of Israel's towns of 20000 people or more known (#748's check), printed for the PR. */
    @Test
    fun `the towns of israel are known`() {
        val words = tableRows().filter { it[1] == "israel" }.map { it[0].lowercase() }
        val missing = words.filterNot(en::isKnown)
        val share = 100.0 * (words.size - missing.size) / words.size
        println("PLACES en: israel ${words.size} words, ${String.format(Locale.ROOT, "%.1f", share)}% known; not known: $missing")
        assertTrue("$share% under $FLOOR%: $missing", share >= FLOOR)
    }

    private val root = TestData.moduleDir.canonicalFile.parentFile

    /** The rows of the tool's table: form, group, people, sitelinks, label, capitals, lower case, outcome. */
    private fun tableRows(): List<List<String>> =
        File(root, "tools/make_proper_nouns_out/places_en.txt").readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }

    private companion object {
        /** The known share (%) the words of Israel's towns must keep (master knew 54 of 126, 42.9%, and listed 10). */
        const val FLOOR = 95
    }
}
