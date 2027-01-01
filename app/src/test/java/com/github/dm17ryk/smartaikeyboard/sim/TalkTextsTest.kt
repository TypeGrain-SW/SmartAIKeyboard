package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Reading conversation texts for the simulator (#1132), on made-up ones. */
class TalkTextsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun folder(vararg texts: String): File {
        val dir = tmp.newFolder("en")
        File(dir, "made.tsv").writeText(texts.joinToString("") { "site\ttopic\t0123456789ab\t$it\n" }, Charsets.UTF_8)
        return tmp.root
    }

    @Test
    fun `only the text of a message is typed, a sentence at a time`() {
        val dir = folder("I think so.  What about   you?", "yes", "1 2 3")
        assertEquals(setOf("I think so.", "What about you?"), TalkTexts.load(dir, "en", 10, 1).toSet())
    }

    @Test
    fun `a sample is as large as asked and the same for the same seed`() {
        val dir = folder(*Array(200) { "message number $it" })
        val some = TalkTexts.load(dir, "en", 20, 1)
        assertEquals(20, some.toSet().size)
        assertEquals(some, TalkTexts.load(dir, "en", 20, 1))
        assertFalse(some == TalkTexts.load(dir, "en", 20, 2))
    }

    @Test
    fun `texts inside the repository are refused`() {
        assertThrows(IllegalArgumentException::class.java) { TalkTexts.load(File(TestData.moduleDir, "build"), "en", 1, 1) }
    }

    @Test
    fun `a report about conversation has no sentence or example in it`() {
        fun tally(show: Boolean) = SimTally("en", "fitted").apply { showTexts = show; add("secret", "secrte", "secrte", lostPress = false) }
        assertTrue("secrte" in SimReport.markdown("t", listOf(tally(true))))
        assertFalse("secrte" in SimReport.markdown("t", listOf(tally(false))))
    }
}
