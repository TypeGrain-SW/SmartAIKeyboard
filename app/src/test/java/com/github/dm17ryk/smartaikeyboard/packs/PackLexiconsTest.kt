package com.github.dm17ryk.smartaikeyboard.packs

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import java.io.File
import java.io.IOException
import java.util.zip.CRC32
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The compiled words of an installed pack (#993): made once, made again when they cannot be used, never half. */
@RunWith(RobolectricTestRunner::class)
class PackLexiconsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val told = ArrayList<String>()
    private var heap = Long.MAX_VALUE
    private var disk = Long.MAX_VALUE
    private val lexicons = lexicons("1")

    private fun lexicons(stamp: String) = PackLexicons(stamp, { heap }, { disk }, { told += it })

    private val words = "der\t50\ndas\t40\nhund\t9\nkatze\t8\nhaus\t7\ndre\t3\n"
    private val pairs = "der hund\t5\ndas haus\t4\n<s> der\t3\n"

    private fun pack(files: Map<String, String> = mapOf("words.tsv" to words, "bigrams.tsv" to pairs)): PackSource {
        val dir = temp.newFolder()
        files.forEach { (name, text) -> File(dir, name).writeText(text) }
        val listed = files.keys.joinToString { """"$it": {"sha256": "${"0".repeat(64)}", "bytes": ${File(dir, it).length()}}""" }
        File(dir, PackSource.MANIFEST).writeText(
            """{"format": 1, "kind": "language", "id": "de", "version": 1, "name": "N", "englishName": "E", "script": "Latn", "files": {$listed}}""",
        )
        return PackSource.load(dir, "de").source!!
    }

    private fun made() = told.count { " bytes in " in it }

    private fun PackSource.leftovers() = dir.list().orEmpty().filter { it.endsWith(".tmp") }

    /** The bytes the build would write from the same text. */
    private fun built(words: String, pairs: String?, exclude: Set<String> = emptySet()): ByteArray {
        val lexicon = Lexicon.load(words.reader().buffered(), exclude)
        return LexiconFile.write(lexicon, exclude, pairs?.let { BigramModel.load(it.reader().buffered(), lexicon) })
    }

    @Test
    fun `the file is the one the build makes from the same text`() {
        val pack = pack()
        assertTrue(lexicons.prepare(pack))
        assertArrayEquals(built(words, pairs), pack.compiled.readBytes())

        val noPairs = pack(mapOf("words.tsv" to words))
        assertNotNull(lexicons.open(noPairs, setOf("dre", "nie")))
        assertArrayEquals(built(words, null, setOf("dre", "nie")), noPairs.compiled.readBytes())

        val nothing = pack(mapOf("words.tsv" to "no list\n", "bigrams.tsv" to "?\n"))
        assertEquals(0, lexicons.open(nothing, emptySet())!!.size)
    }

    @Test
    fun `a whole language compiled in steps is the file the build makes`() {
        val exclude = TestData.misspellings("he").words
        val dict = File(TestData.moduleDir, "src/main/assets/dict")
        val file = temp.newFile()
        LexiconFile.compile(
            { File(dict, "he.txt").bufferedReader() }, { File(dict, "he.bigrams.txt").bufferedReader() }, exclude, temp.newFile(), file,
        )
        val lexicon = Lexicon.load(File(dict, "he.txt").bufferedReader(), exclude)
        val whole = LexiconFile.write(lexicon, exclude, BigramModel.load(File(dict, "he.bigrams.txt").bufferedReader(), lexicon))
        assertTrue(whole.contentEquals(file.readBytes()))
    }

    /**
     * Files made on the phone are made again only for a new [LexiconFile.VERSION]. When this fails, the same
     * text gives other bytes than before: raise the version, then put the new number here.
     */
    @Test
    fun `the same text gives the same file as long as the version is the same`() {
        val text = "#comment\nder\t50\nDas\t40\nhund\t9\nhunde\t8\nc׳t\t7\ndre\t3\nder\t2\n#added\nkatze\t6\n#generated\nkatzen\t1\n"
        val bytes = built(text, "der hund\t5\ndas hunde\t4\n<s> der\t3\nder hund\t1\nhund katze\t2\n", setOf("dre"))
        assertEquals("version", VERSION, LexiconFile.VERSION)
        assertEquals("content", CONTENT, CRC32().apply { update(bytes) }.value)
    }

    @Test
    fun `it is made once and mapped from then on`() {
        val pack = pack()
        lexicons.prepare(pack)
        val lexicon = lexicons("1").open(pack, emptySet())!!
        assertTrue(lexicon.isMapped)
        assertFalse(lexicon.inHeap)
        assertTrue(lexicon.contains("hund"))
        assertNotNull(BigramModel.compiled(lexicon))
        assertEquals(1, made())
        // An update of the app reads the file through once more, and keeps it.
        assertNotNull(lexicons("2").open(pack, emptySet()))
        assertEquals(1, made())
    }

    @Test
    fun `a damaged file, a cut one and one of another version are made again`() {
        val good = built(words, pairs)
        val spoils = listOf<(ByteArray) -> ByteArray>(
            { it.also { b -> b[b.size - 9] = (b[b.size - 9] + 1).toByte() } },
            { it.copyOf(it.size / 2) },
            { it.also { b -> b[4] = (LexiconFile.VERSION - 1).toByte() } },
            { ByteArray(0) },
        )
        for ((k, spoil) in spoils.withIndex()) {
            val pack = pack()
            pack.compiled.writeBytes(spoil(good.copyOf()))
            assertTrue("$k", lexicons.open(pack, emptySet())!!.contains("hund"))
            assertArrayEquals("$k", good, pack.compiled.readBytes())
            assertEquals(k + 1, made())
        }
    }

    @Test
    fun `other misspellings left out make it again`() {
        val pack = pack()
        pack.compiled.writeBytes(built(words, pairs))
        assertFalse(lexicons.open(pack, setOf("dre"))!!.contains("dre"))
        assertEquals(1, made())
    }

    @Test
    fun `work stopped half way leaves nothing that is used, and is done later`() {
        val pack = pack()
        File(pack.dir, "words.123.tmp").writeText("left by a killed process")
        var asked = 0
        // In the list of words.
        assertThrows(PackLexicons.Stopped::class.java) { lexicons.open(pack, emptySet()) { ++asked > 2 } }
        assertFalse(pack.compiled.exists())
        assertEquals(emptyList<String>(), pack.leftovers())
        // And in the pairs, read over the words' temporary file.
        asked = 0
        assertThrows(PackLexicons.Stopped::class.java) { lexicons.open(pack, emptySet()) { ++asked > 9 } }
        assertFalse(pack.compiled.exists())
        assertTrue(lexicons.open(pack, emptySet())!!.contains("hund"))
    }

    @Test
    fun `a file cut off before its end has no header`() {
        val file = temp.newFile()
        val lexicon = Lexicon.load(words.reader().buffered())
        assertThrows(IOException::class.java) { LexiconFile.write(file, lexicon, emptySet()) { throw IOException("full") } }
        file.writeBytes(ByteArray(LexiconFile.HEADER_SIZE) + built(words, null).drop(LexiconFile.HEADER_SIZE))
        assertThrows(IOException::class.java) { file.inputStream().use { LexiconFile.check(it) } }
    }

    @Test
    fun `without room or memory nothing is made, and the pack stays`() {
        val pack = pack()
        disk = PackLexicons.SPARE_BYTES
        assertFalse(lexicons.prepare(pack))
        assertThrows(IOException::class.java) { lexicons.open(pack, emptySet()) }
        disk = Long.MAX_VALUE
        heap = PackLexicons.HEAP_ROOM
        assertFalse(lexicons.prepare(pack))
        assertThrows(OutOfMemoryError::class.java) { lexicons.open(pack, emptySet()) }
        assertFalse(pack.compiled.exists())
        assertEquals(emptyList<String>(), pack.leftovers())
        heap = Long.MAX_VALUE
        assertTrue(lexicons.prepare(pack))
        // Made already: mapping it asks for neither.
        heap = 0
        disk = 0
        assertNotNull(lexicons.open(pack, emptySet()))
    }

    @Test
    fun `a list that is not there gives none`() {
        val pack = pack()
        File(pack.dir, "words.tsv").delete()
        assertNull(lexicons.open(pack, emptySet()))
        assertFalse(lexicons.prepare(pack))
    }

    private companion object {
        const val VERSION = 2
        const val CONTENT = 2430321292L
    }
}