package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptSupportTest {

    @Test
    fun `shipped layouts keep the same merge letters and tie order`() {
        val nearSpace = mapOf("en" to "zxcvbnm", "ru" to "ячсмитьбю", "he" to "סבהנמצתץ")
        for ((lang, letters) in nearSpace) {
            val corrector = Corrector(Lexicon.build(emptyMap()), TestData.geometry(lang))
            assertEquals(lang, letters.toList().sorted(), corrector.lettersNearSpace)
        }
    }

    @Test
    fun `only distinct single letter keys are tried`() {
        val geometry = KeyGeometry(listOf(listOf("É", "é", "1", "-", "ش", "Shift")), shiftKey = true)
        assertEquals(listOf('é', 'ش'), geometry.lettersNearSpace(2.0))
    }

    @Test
    fun `a space can replace a Greek letter only near the space bar`() {
        val words = Lexicon.build(mapOf("βάζο" to 100L))
        fun merge(vararg rows: String): String? {
            val geometry = KeyGeometry(rows.map { it.map(Char::toString) }, shiftKey = true)
            // Three typed letters are too few for the separate search with an extra slip.
            return Corrector(words, geometry).tryMerge("βά", "ο")
        }
        assertEquals("βάζο", merge("άιοπ", "βΖχν"))
        assertNull(merge("βΖχν", "άιοπ"))
        assertNull(merge("άιοπ", "βξχν"))
    }

    @Test
    fun `without keys a merge can remove a space but cannot guess a nearby letter`() {
        val words = Lexicon.build(mapOf("βάζο" to 100L))
        val corrector = Corrector(words)
        assertEquals("βάζο", corrector.tryMerge("βά", "ζο"))
        assertNull(corrector.tryMerge("βά", "ο"))
    }

    @Test
    fun `the letter model distinguishes Hangul letters above U+7FFF`() {
        // Only the first letter of a four-character key tells which ending follows 나다.
        val model = CharModel.train(listOf("가나다라", "마나다바"))
        assertTrue(model.logProb("가나다라") > model.logProb("가나다바"))
        assertTrue(model.logProb("마나다바") > model.logProb("마나다라"))
    }
}
