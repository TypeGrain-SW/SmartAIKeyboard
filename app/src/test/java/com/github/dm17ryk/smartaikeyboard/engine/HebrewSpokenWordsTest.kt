package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Everyday spoken Hebrew and the names of services people type (#1065): the words of tools/make_he_spoken.py. */
class HebrewSpokenWordsTest {
    private val he = TestData.corrector("he", withAbbreviations = true)

    private val spoken = listOf("היוש", "לילטוב", "חפיף", "חפיפניק", "תכלעס", "מאמוש", "סבבוש", "אמלה", "פאדיחות", "חבלז", "סופש")

    private val services = listOf(
        "ווטסאפ", "וואטסאפ", "ווצאפ", "וואצאפ", "טיקטוק", "טלגרם", "ספוטיפיי", "לינקדאין", "וייבר", "דיסקורד", "סטוריז",
        "פייבוקס", "פייפאל", "מוביט", "יאנגו", "אליאקספרס", "עליאקספרס", "שופרסל",
    )

    /** Known since #761; the issue names them, so they stay so, with either mark. */
    private val geresh = listOf("ג'וק", "ג׳וק", "צ'יק", "צ׳יק")

    private fun leftAsTyped(words: List<String>) {
        val changed = ArrayList<String>()
        for (w in words) {
            if (!he.isKnown(w)) changed += "$w unknown"
            for (before in listOf(null, "אז", BigramModel.START)) {
                he.correct(w, before).autoCorrection?.let { changed += "$before $w -> $it" }
            }
        }
        assertEquals(emptyList<String>(), changed)
    }

    @Test
    fun `the spoken words are known and stay as typed`() = leftAsTyped(spoken + geresh)

    @Test
    fun `the names of services are known and stay as typed`() = leftAsTyped(services)

    @Test
    fun `the joined forms are known and stay as typed`() = leftAsTyped(
        listOf(
            "הווטסאפ", "בווטסאפ", "לוואטסאפ", "מהווטסאפ", "בטיקטוק", "שבטיקטוק", "וטלגרם", "מטלגרם", "בספוטיפיי", "מפייבוקס",
            "בפייפאל", "במוביט", "לשופרסל", "מאליאקספרס", "הסטוריז", "בסופש", "לסופש", "והחפיף", "הפאדיחות",
        ),
    )

    @Test
    fun `the short forms are offered with their gershayim, never put in`() {
        for ((typed, written) in listOf("סופש" to "סופ״ש", "חבלז" to "חבל״ז", "בסופש" to "בסופ״ש")) {
            val r = he.correct(typed, "אז")
            assertNull(typed, r.autoCorrection)
            assertTrue("$typed: ${r.suggestions.map { it.text }}", r.suggestions.any { it.text == written })
        }
    }

    @Test
    fun `a long laugh is left alone at any length`() {
        for (n in 4..48) {
            val laugh = "ח".repeat(n)
            for (before in listOf(null, "אז", BigramModel.START)) assertNull("$before $n", he.correct(laugh, before).autoCorrection)
        }
    }
}
