package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The copy of a compiled word list that the app maps (#644, [BuiltInLanguages.mapCopy]): made once,
 * kept while the APK's file is the same, made again when an update brings another, whole or not at all.
 */
class LexiconCopyTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun compiled(text: String): ByteArray = LexiconFile.write(Lexicon.load(text.reader().buffered()), emptySet())

    private val first = compiled("the\t100\ncat\t10\n")
    private val second = compiled("the\t100\ncat\t10\ndog\t5\n")

    @Test
    fun `the copy is made once and kept while the bundled file is the same`() {
        val dir = File(temp.root, "lexicons")
        var opened = 0
        val open = { opened++; ByteArrayInputStream(first) }
        val lexicon = LexiconFile.open(BuiltInLanguages.mapCopy("dict/en.lex", dir, open), emptySet())
        assertEquals(listOf("the", "cat"), lexicon.words())
        assertEquals(2, opened) // its header, then the whole file
        BuiltInLanguages.mapCopy("dict/en.lex", dir, open)
        assertEquals(3, opened) // only the header: the copy is current
        assertArrayEquals(first, File(dir, "en.lex").readBytes())
        assertFalse(File(dir, "en.lex.tmp").exists())
    }

    @Test
    fun `an update that brings another file replaces the copy`() {
        val dir = temp.newFolder("lexicons")
        File(dir, "en.lex").writeBytes(first)
        val lexicon = LexiconFile.open(BuiltInLanguages.mapCopy("dict/en.lex", dir) { ByteArrayInputStream(second) }, emptySet())
        assertEquals(listOf("the", "cat", "dog"), lexicon.words())
        assertArrayEquals(second, File(dir, "en.lex").readBytes())
    }

    @Test
    fun `a copy cut off or forgotten is made again`() {
        val dir = temp.newFolder("lexicons")
        File(dir, "en.lex").writeBytes(first.copyOf(40))
        BuiltInLanguages.mapCopy("dict/en.lex", dir) { ByteArrayInputStream(first) }
        assertArrayEquals(first, File(dir, "en.lex").readBytes())

        val damaged = File(dir, "he.lex")
        damaged.writeBytes(first.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() })
        BuiltInLanguages.forgetCopy("he", dir)
        assertFalse(damaged.exists())
        BuiltInLanguages.mapCopy("dict/he.lex", dir) { ByteArrayInputStream(first) }
        assertTrue(damaged.isFile)
        assertArrayEquals(first, damaged.readBytes())
    }
}
