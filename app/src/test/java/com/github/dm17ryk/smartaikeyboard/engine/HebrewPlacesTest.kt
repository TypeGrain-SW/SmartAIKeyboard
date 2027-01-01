package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * Hebrew places and names (#748): the towns of Israel, the countries, the places of the world and a
 * hand list of names that he.txt lacked, from the Wikidata snapshot (tools/wikidata_names), added after
 * its "#generated places and names" line by tools/make_proper_nouns.py. A word one plausible slip of a
 * more frequent word away is left out, unless it is a country, a town of Israel of 20000 people or more or
 * on the hand lists; the tool's table (make_proper_nouns_out/places_he.txt) says what became of each word.
 */
class HebrewPlacesTest {

    private val he = TestData.corrector("he")
    private val lexicon = TestData.lexicon("he")

    @Test
    fun `towns of israel are known, also after an attached prefix`() {
        for (word in listOf("חולון", "בחולון", "ובחולון", "מחולון", "הרצליה", "בהרצליה", "נתניה", "לנתניה", "כרמיאל",
                "בכרמיאל", "דימונה", "גבעתיים", "בגבעתיים", "רמלה", "ברמלה", "צפת", "בצפת", "רהט")) {
            assertTrue(word, he.isKnown(word))
            assertNull(word, he.correct(word, "גר").autoCorrection)
        }
    }

    /** A slip in a town is put right when nothing likelier is near, else offered. */
    @Test
    fun `a slip in a town is fixed to the town or offered`() {
        for ((typed, want) in listOf("כרמיאך" to "כרמיאל", "בכרמיאך" to "בכרמיאל", "גבעתייפ" to "גבעתיים", "בגבעתייפ" to "בגבעתיים")) {
            assertEquals(typed, want, he.correct(typed, "גר").autoCorrection)
        }
        for ((typed, want) in listOf("בחולוו" to "בחולון", "הרצליע" to "הרצליה", "בהרצליע" to "בהרצליה", "דימונע" to "דימונה")) {
            assertTrue(typed, want in he.correct(typed, "גר").suggestions.take(3).map { it.text })
        }
    }

    /** The towns have counts by the corpus or by their people (#764, tools/make_he_towns.py): at count 1 these were left. */
    @Test
    fun `a slip in a town with a count is put right`() {
        for ((typed, want) in listOf("נתניב" to "נתניה", "בנתהיה" to "בנתניה", "הרלציה" to "הרצליה", "בהאצליה" to "בהרצליה",
                "גבעתיין" to "גבעתיים", "מומקין" to "מוצקין", "אלעדד" to "אלעד", "ציומה" to "ציונה")) {
            assertEquals(typed, want, he.correct(typed, "גר").autoCorrection)
        }
    }

    /** The fixes of ordinary words near a town that the counts must not take (#764); "חולון" keeps count 1 for the last. */
    @Test
    fun `a slip of an ordinary word near a town is put right as before`() {
        for ((typed, want) in listOf("עפולת" to "פעולת", "נערד" to "נעדר", "ערכור" to "ערעור", "סונוסון" to "סוונסון",
                "מגייבה" to "מגיבה", "ערמלה" to "כרמלה", "חולו" to "חוליו")) {
            assertEquals(typed, want, he.correct(typed, "גר").autoCorrection)
        }
        // The letter model is not made from the towns, or this borderline one is left.
        assertEquals("עתידה", he.correct("עתיידה", "את").autoCorrection)
    }

    /** Places the snapshot has only as a part of a longer label, or one letter more than a frequent word (#764). */
    @Test
    fun `the places checked by hand are known and take no slip of their neighbour`() {
        for (word in listOf("אבחזיה", "זגרוס", "טנגניקה", "טסמן", "יקוטיה", "קנריה", "קרבאך", "אסמרה", "תמזה")) {
            assertTrue(word, lexicon.contains(word))
            for (previous in listOf("גר", BigramModel.START)) assertNull(word, he.correct(word, previous).autoCorrection)
        }
    }

    @Test
    fun `names the list lacked are known`() {
        for (word in listOf("אורית", "רונית", "דהן", "אגבריה", "סעדה", "דסטה", "טדסה", "ברהנו", "מלקמו", "וורקו")) {
            assertTrue(word, lexicon.contains(word))
        }
    }

    /** "יהודה ושומרון": the second name is taken without its "ו" (and), and so is known after a prefix (#748 review). */
    @Test
    fun `a name after and is taken without the and`() {
        for (word in listOf("שומרון", "בשומרון", "לשומרון")) assertTrue(word, he.isKnown(word))
        assertFalse(addedWords().contains("ושומרון"))
    }

    /** A word of the block that starts with "ו" starts its label too: none is a later word glued to its "and". */
    @Test
    fun `no word of the block keeps the and of its label`() {
        val added = addedWords()
        val rows = tableRows().filter { it[0] in added && it[0].startsWith("ו") }
        assertTrue(rows.isNotEmpty())
        for (row in rows) assertTrue(row.joinToString(" | "), row[4].startsWith(row[0]))
    }

    /** A place outside Israel is taken only by a name of one word: no part of "סנקט פטרבורג" alone (#748 review). */
    @Test
    fun `no part of a foreign name of several words is added`() {
        val added = addedWords()
        for (word in listOf("סנקט", "סיודאד", "גורנו", "ימלו", "ננץ", "פרבט", "גהט", "אויו", "אונגה")) {
            assertFalse(word, word in added)
        }
    }

    /**
     * A country is always taken, like a town of Israel ("גאנה", one letter more than "אנה"; "גיאנה", one key
     * from "דיאנה"); another place loses to one letter more only against one of the 1000 most frequent
     * words ("בנגי" of "בני"), not a rarer one ("סקופיה", "טירנה") (#748 review).
     */
    @Test
    fun `countries are always taken, one letter more counts only against the most frequent words`() {
        val added = addedWords()
        for (word in listOf("גאנה", "גיאנה", "סקופיה", "טירנה")) assertTrue(word, word in added && he.isKnown(word))
        assertFalse("בנגי" in added)
    }

    /** "הוד השרון", "רמת השרון": "השרון" is known by its prefix, and the pair is there for the next word. */
    @Test
    fun `a pair whose part is known by its prefix is added`() {
        val pairs = File(TestData.moduleDir, "src/main/assets/dict/he.bigrams.txt").readLines(Charsets.UTF_8)
            .dropWhile { !it.startsWith("#generated pairs") }.drop(1).map { it.substringBefore('\t') }.toSet()
        for (pair in listOf("הוד השרון", "רמת השרון", "פתח תקווה")) assertTrue(pair, pair in pairs)
    }

    /** A word with a geresh is left for #761, and a slip of a frequent word stays out ("ראניה", "ראייה"). */
    @Test
    fun `a name a slip of a frequent word types is left out`() {
        val rows = tableRows()
        for (word in listOf("ראניה", "אדיסו")) {
            assertTrue(word, rows.any { it[0] == word && it[5].startsWith("not taken") })
            assertFalse(word, lexicon.contains(word))
        }
    }

    /** Each word of the table is what the dictionary says: one added is known, one left out is not added. */
    @Test
    fun `every word of the table is known as its outcome says`() {
        val rows = tableRows()
        assertTrue(rows.size > 1000)
        val added = addedWords()
        for (row in rows) {
            val (word, outcome) = row[0] to row[5]
            when {
                outcome == "taken" || outcome.startsWith("sure") -> assertTrue(word, word in added && lexicon.contains(word))
                outcome.startsWith("not taken: known already") -> assertTrue(word, he.isKnown(word) && word !in added)
                else -> assertFalse(word, word in added)
            }
        }
    }

    /**
     * The share of the towns of Israel of 20000 people or more, and of the countries, known (#748's
     * check), printed for the PR, with a floor each. A word with a geresh waits for #761.
     */
    @Test
    fun `common places and names are known`() {
        val rows = tableRows().filterNot { it[5].contains("geresh") || it[5].contains("fewer than") }
        val groups = linkedMapOf(
            "israel" to rows.filter { it[1] == "israel" }.map { it[0] },
            "country" to rows.filter { it[1] == "country" }.map { it[0] },
            "names" to NAMES.split(' '),
        )
        val failures = ArrayList<String>()
        val report = buildString {
            appendLine("| group | words | known % | not known |")
            appendLine("|---|---:|---:|---|")
            for ((group, words) in groups) {
                val missing = words.filterNot(he::isKnown)
                val share = 100.0 * (words.size - missing.size) / words.size
                appendLine("| $group | ${words.size} | ${String.format(Locale.ROOT, "%.1f", share)} | ${missing.joinToString(" ")} |")
                if (share < FLOOR.getValue(group)) failures += "$group: %.1f%% under %d%%".format(Locale.ROOT, share, FLOOR.getValue(group))
            }
        }
        println("PLACES he:\n$report")
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private val root = TestData.moduleDir.canonicalFile.parentFile

    /** The words of he.txt's block after its "#generated places" line. */
    private fun addedWords(): Set<String> =
        File(TestData.moduleDir, "src/main/assets/dict/he.txt").readLines(Charsets.UTF_8)
            .dropWhile { !it.startsWith("#generated places") }.drop(1).map { it.substringBefore('\t') }.toSet()

    /** The rows of the tool's table: word, group, people, sitelinks, label, outcome. */
    private fun tableRows(): List<List<String>> =
        File(root, "tools/make_proper_nouns_out/places_he.txt").readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }

    private companion object {
        /** #748's check list of first names and surnames, written by hand (102 of 115 known before). */
        const val NAMES =
            "אורית רונית אפרת מיכל נועה שירה תמר יעל מאיה רחל שרה רבקה לאה אסתר דנה ליאת הדס ענבל קרן סיגל " +
                "אביגיל טליה הילה עדי מורן רותם שני נטע אילנה גלית " +
                "משה דוד יוסף אברהם יצחק יעקב אבי איתי עומר נועם אורי יונתן דניאל איתן אליה עידו רועי גיא אריאל עמית " +
                "יוסי שלמה חיים מאיר שמעון אהרון בנימין ניר אלון תומר " +
                "כהן לוי מזרחי פרץ ביטון דהן פרידמן אגבריה סעדה חדד אזולאי מלכה שפירא גבאי " +
                "מוחמד אחמד עלי פאטמה מרים חסן חוסיין מחמוד איברהים סמיר ראמי עאישה נור ליילא סאמי ואליד אמל ראניה " +
                "איגור סרגיי דמיטרי אולגה נטשה אנה ולדימיר אלכסנדר יבגני טטיאנה סבטלנה מקסים אנדריי יוליה אירינה " +
                "אבבה דסטה טדסה אלמו ברהנו מלקמו אדיסו וורקו"

        /** The known share (%) each group must keep (master had 68.6, 88.5 and 88.7). */
        val FLOOR = mapOf("israel" to 95, "country" to 95, "names" to 95)
    }
}
