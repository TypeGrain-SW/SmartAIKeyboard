package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The word list compiled at build time and mapped ([LexiconFile], #644 stage 1) is the word list the
 * text builds on the heap ([Lexicon.load]): the same words, ids, frequencies, generated forms, trie,
 * words left out and floor, and the corrector gives the same results with either. A file this
 * version cannot use fails with a clear [LexiconFormatException], and the app then reads the text.
 */
class MappedLexiconTest {

    @Test
    fun `the compiled file holds the very word list the text builds`() {
        for (lang in LANGUAGES) {
            val text = TestData.textLexicon(lang)
            val mapped = TestData.lexicon(lang)
            assertTrue("$lang is mapped", mapped.isMapped)
            assertFalse(text.isMapped)
            assertEquals(lang, text.size, mapped.size)
            assertEquals(lang, text.floorLogProb.toRawBits(), mapped.floorLogProb.toRawBits())
            assertEquals(lang, text.logProb(text.size - 1), mapped.floorLogProb, 0.0)
            assertEquals(lang, text.leftOut, mapped.leftOut)
            for (id in 0 until text.size) {
                val w = text.word(id)
                assertEquals("$lang $id", w, mapped.word(id))
                assertEquals("$lang $w", text.logProb(id).toRawBits(), mapped.logProb(id).toRawBits())
                assertEquals("$lang $w", text.isGenerated(id), mapped.isGenerated(id))
                assertEquals("$lang $w", id, mapped.idOf(w))
            }
            assertEquals(lang, text.countedWords(), mapped.countedWords())
            // The letter model reads them one at a time (#644 review): the same words, in the same order.
            assertEquals(lang, text.countedWords(), mapped.countedWordSequence().toList())
            assertEquals(lang, text.countedWords(), text.countedWordSequence().toList())
            assertEquals(lang, text.words(), mapped.words())
            assertEquals(lang, text.nodeCount, mapped.nodeCount)
            for (node in 0 until text.nodeCount) {
                assertEquals("$lang node $node", text.nodeChar(node), mapped.nodeChar(node))
                assertEquals("$lang node $node", text.firstChild(node), mapped.firstChild(node))
                assertEquals("$lang node $node", text.nextSibling(node), mapped.nextSibling(node))
                assertEquals("$lang node $node", text.wordAt(node), mapped.wordAt(node))
                for (k in 0 until Lexicon.TOP_PER_NODE) assertEquals("$lang node $node", text.top(node, k), mapped.top(node, k))
            }
            for (p in nonWords(lang, text)) assertEquals("$lang: $p", text.idOf(p), mapped.idOf(p))
            for (w in text.leftOut) assertFalse("$lang: left out $w", mapped.contains(w))
        }
    }

    /**
     * The whole [Corrector.Result] (every suggestion with its score, cost and kind, the
     * auto-correction, why the word was kept) is the same with the list built from the text and with
     * the mapped one, for eval typos with the word before them and for rare words with and without a
     * sentence start. Every run checks [TYPOS] typos and [RARE] rare words per language; with
     * FOOTPRINT=1 ([CorrectorFootprintTest]) [FULL_TYPOS] and [FULL_RARE].
     */
    @Test
    fun `the corrector gives the same results with the text and the mapped list`() {
        val full = System.getenv("FOOTPRINT") == "1"
        val typos = if (full) FULL_TYPOS else TYPOS
        for (lang in LANGUAGES) {
            val before = corrector(lang, TestData.textLexicon(lang))
            val after = corrector(lang, TestData.lexicon(lang))
            val cases = CorrectorFootprintTest.evalCases(lang, typos, SEED)
            assertTrue("$lang: ${cases.size} typos", cases.size >= typos / 2)
            var corrected = 0
            for (c in cases) {
                val a = before.correct(c.typed, c.previous)
                assertEquals("$lang: ${c.typed} after ${c.previous}", a, after.correct(c.typed, c.previous))
                if (a.autoCorrection != null) corrected++
            }
            assertTrue("$lang: no typo was corrected", corrected > 0)
            val rare = File(TestData.resourceDir, "eval/heldout_$lang.txt").readLines(Charsets.UTF_8)
                .filter { it.isNotBlank() && !TestData.lexicon(lang).contains(it) }.take(if (full) FULL_RARE else RARE)
            for (w in rare) {
                assertEquals("$lang: $w", before.correct(w, BigramModel.START), after.correct(w, BigramModel.START))
                assertEquals("$lang: $w", before.correct(w), after.correct(w))
            }
        }
    }

    @Test
    fun `several threads read one mapped list at once`() {
        val lexicon = TestData.lexicon("ru")
        val pool = Executors.newFixedThreadPool(THREADS)
        try {
            val jobs = (0 until THREADS).map { t ->
                Callable {
                    var wrong = 0
                    for (id in t until lexicon.size step 3) {
                        val w = lexicon.word(id)
                        if (lexicon.idOf(w) != id || lexicon.nodeFor(w)?.let(lexicon::wordAt) != id) wrong++
                    }
                    wrong
                }
            }
            for (f in pool.invokeAll(jobs)) assertEquals(0, f.get())
        } finally {
            pool.shutdown()
        }
    }

    @Test
    fun `a small list comes back whole, generated forms and words left out included`() {
        val text = "мама\t50\npapa\t30\nמלך\t20\n😀x\t10\n#generated\nмамы\t5\nalot\t40\n"
        val exclude = setOf("alot", "nowhere")
        val built = Lexicon.load(text.reader().buffered(), exclude)
        val read = LexiconFile.open(ByteBuffer.wrap(LexiconFile.write(built, exclude)), exclude)
        assertEquals(built.words(), read.words())
        assertEquals(listOf("мама", "papa", "מלך", "😀x"), read.countedWords())
        assertEquals(setOf("alot"), read.leftOut)
        assertEquals(built.floorLogProb, read.floorLogProb, 0.0)
        for (id in 0 until built.size) assertEquals(built.logProb(id), read.logProb(id), 0.0)
        assertEquals(3, read.rank("😀x"))
        assertNull(read.rank("alot"))
        assertEquals(built.nodeFor("ма")?.let(built::topWords), read.nodeFor("ма")?.let(read::topWords))
    }

    @Test
    fun `an empty list comes back empty`() {
        val read = LexiconFile.open(ByteBuffer.wrap(LexiconFile.write(Lexicon.build(emptyMap()), emptySet())), emptySet())
        assertEquals(0, read.size)
        assertTrue(read.floorLogProb.isNaN())
        assertFalse(read.contains(""))
        assertFalse(read.contains("a"))
        assertEquals(listOf<Int>(), read.topWords(Lexicon.ROOT))
    }

    @Test
    fun `the file starts with its magic and version and keeps its sections aligned`() {
        val bytes = smallFile()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertArrayEquals("TGLX".toByteArray(), bytes.copyOf(4))
        assertEquals(LexiconFile.VERSION, b.getInt(4))
        assertEquals(LexiconFile.HEADER_SIZE, b.getInt(8))
        assertEquals(bytes.size, b.getInt(12))
        for (k in LexiconFile.Section.entries.indices) {
            assertEquals("section $k", 0, b.getInt(LexiconFile.TABLE_AT + 8 * k) % LexiconFile.ALIGN)
        }
    }

    @Test
    fun `a file this version cannot use fails clearly`() {
        val good = smallFile()
        fun broken(what: String, change: (ByteBuffer) -> Unit): String {
            val bytes = good.copyOf()
            change(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN))
            return failure(what) { LexiconFile.open(ByteBuffer.wrap(bytes), EXCLUDE) }
        }
        assertTrue(broken("magic") { it.putInt(0, 0x4B415A50) }.contains("not a compiled word list"))
        assertTrue(broken("version") { it.putInt(4, LexiconFile.VERSION + 1) }.contains("format version ${LexiconFile.VERSION + 1}"))
        assertTrue(broken("old version") { it.putInt(4, 0) }.contains("format version 0"))
        assertTrue(broken("a flipped bit") { it.put(good.size - 3, (good[good.size - 3].toInt() xor 4).toByte()) }.contains("damaged"))
        assertTrue(broken("word count") { it.putInt(20, 1_000_000) }.contains("slot bits"))
        assertTrue(broken("section offset") { it.putInt(LexiconFile.TABLE_AT + 8, good.size) }.contains("section WORD_CHARS"))
        assertTrue(broken("negative count") { it.putInt(28, -1) }.contains("count"))
        val cut = failure("cut off") { LexiconFile.open(ByteBuffer.wrap(good.copyOf(good.size - 8)), EXCLUDE) }
        assertTrue(cut, cut.contains("cut off"))
        assertTrue(failure("short") { LexiconFile.open(ByteBuffer.wrap(good.copyOf(10)), EXCLUDE) }.contains("too short"))
        assertTrue(failure("empty") { LexiconFile.open(ByteBuffer.allocate(0), EXCLUDE) }.contains("too short"))
        val other = failure("other misspellings") { LexiconFile.open(ByteBuffer.wrap(good), EXCLUDE + "teh") }
        assertTrue(other, other.contains("misspellings"))
    }

    /** #644 review: a copy is checked through a stream, where a bad block throws instead of stopping the app. */
    @Test
    fun `a stream check finds what the CRC pass of open finds, and open may then skip it`() {
        val good = smallFile()
        LexiconFile.check(good.inputStream())
        val flipped = good.copyOf().also { it[it.size - 3] = (it[it.size - 3].toInt() xor 4).toByte() }
        assertTrue(failure("flipped") { LexiconFile.check(flipped.inputStream()) }.contains("damaged"))
        assertTrue(failure("cut off") { LexiconFile.check(good.copyOf(good.size - 8).inputStream()) }.contains("cut off"))
        assertTrue(failure("grown") { LexiconFile.check((good + ByteArray(8)).inputStream()) }.contains("cut off or grown"))
        assertTrue(failure("short") { LexiconFile.check(good.copyOf(10).inputStream()) }.contains("too short"))
        val version = good.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(4, LexiconFile.VERSION + 1) }
        assertTrue(failure("version") { LexiconFile.check(version.inputStream()) }.contains("format version"))
        assertEquals(good.size.toLong(), LexiconFile.fileSize(good.copyOf(LexiconFile.HEADER_SIZE)))
        assertEquals(-1L, LexiconFile.fileSize(good.copyOf(8)))
        // Checked already: open reads the counts and bounds only, not every byte of the body.
        assertEquals(3, LexiconFile.open(ByteBuffer.wrap(flipped), EXCLUDE, checkBody = false).size)
    }

    /** #644 review: a damaged link back to a node seen already ends the walk; it never loops. */
    @Test(timeout = 10_000)
    fun `a trie link that does not move forward ends the walk`() {
        val bytes = smallFile()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun section(s: LexiconFile.Section) = b.getInt(LexiconFile.TABLE_AT + 8 * s.ordinal)
        val read = LexiconFile.open(ByteBuffer.wrap(bytes.copyOf()), EXCLUDE)
        val c = read.firstChild(Lexicon.ROOT) // "cat", "cats" and "the": 'c' first
        assertEquals('c', read.nodeChar(c))
        assertNotNull(read.nodeFor("the"))
        b.putInt(section(LexiconFile.Section.NEXT_SIBLING) + 4 * c, c) // 'c' its own next sibling
        b.putInt(section(LexiconFile.Section.FIRST_CHILD) + 4 * c, Lexicon.ROOT) // and the root its child
        val damaged = LexiconFile.open(ByteBuffer.wrap(bytes), EXCLUDE, checkBody = false)
        assertNull(damaged.nodeFor("the"))
        assertNull(damaged.nodeFor("cat"))
        assertEquals(-1, damaged.nextSibling(c))
        assertEquals(-1, damaged.firstChild(c))
    }

    @Test
    fun `a word id out of the list reads as no word`() {
        val bytes = smallFile()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun section(s: LexiconFile.Section) = b.getInt(LexiconFile.TABLE_AT + 8 * s.ordinal)
        val read = LexiconFile.open(ByteBuffer.wrap(bytes.copyOf()), EXCLUDE)
        val cat = read.nodeFor("cat")!!
        assertEquals("cat", read.word(read.wordAt(cat)))
        assertEquals(listOf("the", "cat", "cats"), read.topWords(Lexicon.ROOT).map(read::word))
        b.putInt(section(LexiconFile.Section.WORD_AT) + 4 * cat, 1_000_000) // past the last word
        b.putInt(section(LexiconFile.Section.TOP) + 4 * 1, -7) // the root's second word
        val damaged = LexiconFile.open(ByteBuffer.wrap(bytes), EXCLUDE, checkBody = false)
        assertEquals(-1, damaged.wordAt(cat))
        assertEquals(listOf("the"), damaged.topWords(Lexicon.ROOT).map(damaged::word)) // no throw: the list ends there
    }

    /** #667 review: a damaged word offset reads as no word while the user types; it never throws. */
    @Test
    fun `damaged word offsets read as no word`() {
        val bytes = smallFile()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val starts = b.getInt(LexiconFile.TABLE_AT + 8 * LexiconFile.Section.WORD_STARTS.ordinal)
        b.putInt(starts + 4 * 1, 1_000_000) // where "cat" starts and "the" ends: past the letters
        val damaged = LexiconFile.open(ByteBuffer.wrap(bytes), EXCLUDE, checkBody = false)
        assertEquals("", damaged.word(0))
        assertEquals("", damaged.word(1))
        assertEquals("cats", damaged.word(2))
        assertFalse(damaged.contains("the"))
        assertFalse(damaged.contains("cat"))
        assertEquals(2, damaged.idOf("cats"))
        b.putInt(starts + 4 * 1, -5) // before the letters
        val before = LexiconFile.open(ByteBuffer.wrap(bytes), EXCLUDE, checkBody = false)
        assertEquals("", before.word(0))
        assertFalse(before.contains("cat"))
        assertEquals(2, before.idOf("cats"))
    }

    /**
     * #667 review: the words left out are read when the file is opened, so a damaged offset of one
     * of them is a format error of the open (the app then checks the copy again), not an exception.
     */
    @Test
    fun `a damaged offset of a word left out fails the open as a format error`() {
        val exclude = setOf("alot", "teh", "wrod")
        val text = "the\t100\nalot\t50\nteh\t40\nwrod\t30\ncat\t10\n"
        val bytes = LexiconFile.write(Lexicon.load(text.reader().buffered(), exclude), exclude)
        assertEquals(exclude, LexiconFile.open(ByteBuffer.wrap(bytes.copyOf()), exclude).leftOut)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val starts = b.getInt(LexiconFile.TABLE_AT + 8 * LexiconFile.Section.LEFT_OUT_STARTS.ordinal)
        // "alot", "teh", "wrod": offsets 0, 4, 7, 11. The middle ones are not checked by the counts.
        b.putInt(starts + 4 * 1, 1_000_000)
        val past = failure("past the letters") { LexiconFile.open(ByteBuffer.wrap(bytes), exclude, checkBody = false) }
        assertTrue(past, past.contains("left-out word 0"))
        b.putInt(starts + 4 * 1, 4)
        b.putInt(starts + 4 * 2, 1)
        val backwards = failure("backwards") { LexiconFile.open(ByteBuffer.wrap(bytes), exclude, checkBody = false) }
        assertTrue(backwards, backwards.contains("left-out word 1"))
    }

    @Test
    fun `the app reads the text when the compiled file cannot be used`() {
        val misspellings = Misspellings(mapOf("alot" to "a lot"))
        val text = "the\t100\nalot\t50\ncat\t10\n"
        val reasons = ArrayList<String>()
        fun source(map: (() -> ByteBuffer)?) = object : LanguageSource {
            override val id = "xx"
            override val rules = LanguageRules.builtIn("en")
            override fun open(entry: LanguageEntry): BufferedReader? =
                if (entry == LanguageEntry.WORDS) text.reader().buffered() else null
            override fun mapLexicon(): LexiconFile.Mapped? = map?.invoke()?.let { LexiconFile.Mapped(it, bodyChecked = false) }
        }
        val compiled = LexiconFile.write(Lexicon.load(text.reader().buffered(), misspellings.leftOut), misspellings.leftOut)
        val mapped = Languages.lexicon(source { ByteBuffer.wrap(compiled) }, misspellings) { r, _ -> reasons += r }!!
        assertTrue(mapped.isMapped)
        assertEquals(listOf<String>(), reasons)
        val damaged = compiled.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        val cases = listOf<Pair<(() -> ByteBuffer)?, String>>(
            null to "has no compiled word list",
            { ByteBuffer.wrap(damaged) } to "damaged",
            { throw IOException("compressed asset") } to "compressed asset",
            { throw IndexOutOfBoundsException("a reader past its bounds") } to "a reader past its bounds",
            { ByteBuffer.wrap(compiled) } to "",
        )
        for ((map, why) in cases) {
            reasons.clear()
            val read = Languages.lexicon(source(map), if (why.isEmpty()) Misspellings.EMPTY else misspellings) { r, _ -> reasons += r }!!
            // With no misspellings the file left out other words than the app: the text, without them.
            val reason = if (why.isEmpty()) "misspellings" else why
            assertFalse(reason, read.isMapped)
            assertTrue("$reason: $reasons", reasons.single().contains(reason))
            val expected = if (why.isEmpty()) listOf("the", "alot", "cat") else listOf("the", "cat")
            assertEquals(reason, expected, read.words())
        }
    }

    /**
     * The APK carries no text of its word lists (#698): a file that cannot be mapped is read into the
     * heap from the APK's stream, the same words; an APK file that is damaged too leaves the language
     * without words (its corrector is not built and the keyboard says so).
     */
    @Test
    fun `without a copy to map the APK's file is read into the heap, and a damaged one gives no words`() {
        val misspellings = Misspellings(mapOf("alot" to "a lot"))
        val text = "the\t100\nalot\t50\ncat\t10\n"
        val compiled = LexiconFile.write(Lexicon.load(text.reader().buffered(), misspellings.leftOut), misspellings.leftOut)
        val dir = Files.createTempDirectory("apk").toFile()
        try {
            File(dir, "dict").mkdirs()
            val lex = File(dir, "dict/xx.lex")
            // As in the APK: the compiled file only, no dict/xx.txt; its copy cannot be made (a full disk).
            val source = AssetSource(
                "xx", list = { folder -> File(dir, folder).list() }, openAsset = { path -> File(dir, path).inputStream() },
                rules = LanguageRules.builtIn("en"), mapAsset = { throw IOException("no room for a copy") },
            )
            val unmapped = ArrayList<String>()
            val unread = ArrayList<String>()
            fun load() = Languages.lexicon(source, misspellings, fallBack = { r, _ -> unmapped += r }, readFailed = { r, _ -> unread += r })

            lex.writeBytes(compiled)
            val read = load()!!
            assertTrue(read.isMapped)
            assertTrue("read into the heap", read.inHeap)
            assertEquals(listOf("the", "cat"), read.words())
            assertTrue(unmapped.single(), unmapped.single().contains("no room for a copy"))
            assertEquals(listOf<String>(), unread)
            // A mapped file, a direct buffer, is not in the heap (a direct buffer stands in for it here:
            // Windows does not let a test write a file again while it is mapped).
            val direct = ByteBuffer.allocateDirect(compiled.size).order(ByteOrder.LITTLE_ENDIAN).put(compiled).also { it.flip() }
            assertFalse(LexiconFile.open(direct, misspellings.leftOut).inHeap)

            for ((what, bytes) in listOf(
                "damaged" to compiled.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() },
                "cut off" to compiled.copyOf(compiled.size - 8),
                "grown" to compiled + byteArrayOf(0),
                "no header" to compiled.copyOf(10),
            )) {
                lex.writeBytes(bytes)
                unread.clear()
                assertNull(what, load())
                assertTrue("$what: $unread", unread.single().contains("into memory"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a file read into the heap takes an array of its own size and opens as the mapped one`() {
        val bytes = smallFile()
        val buffer = LexiconFile.read(bytes.inputStream().buffered(7)) // a stream that gives a few bytes at a time
        assertFalse(buffer.isDirect)
        assertEquals(bytes.size, buffer.capacity())
        assertEquals(LexiconFile.open(ByteBuffer.wrap(bytes), EXCLUDE).words(), LexiconFile.open(buffer, EXCLUDE).words())
        val huge = bytes.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(12, -1) } // 4 GB
        assertTrue(failure("4 GB") { LexiconFile.read(huge.inputStream()) }.contains("a file of"))
        // The asset's own length, where it is known, caps the size the header gives: a length that
        // is off by more refuses no good file (the end of the stream and the CRC check the rest).
        assertEquals(bytes.size, LexiconFile.read(bytes.inputStream(), bytes.size.toLong()).capacity())
        assertEquals(bytes.size, LexiconFile.read(bytes.inputStream(), bytes.size + 1000L).capacity())
        val less = failure("a shorter asset") { LexiconFile.read(bytes.inputStream(), bytes.size - 1L) }
        assertTrue(less, less.contains("gives a file of ${bytes.size} bytes in a file of ${bytes.size - 1} bytes"))
    }

    /**
     * A damaged header asks for no array (#698 review): it is checked before anything is allocated,
     * and the length it gives must be the asset's. A header of 900 MB would otherwise take 900 MB of
     * heap before the read found the file too short.
     */
    @Test
    fun `a damaged header is refused before an array of its size is made`() {
        val bytes = smallFile()
        fun spoiled(at: Int, value: Int) = bytes.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(at, value) }
        val big = 900 shl 20
        for ((what, file) in listOf(
            "magic" to spoiled(0, 0x12345678),
            "version" to spoiled(4, 99),
            "header size" to spoiled(8, 7),
        )) {
            // The same header with the size of a big file: refused for what it is, not for the size.
            val bad = file.also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(12, big) }
            val message = failure(what) { LexiconFile.read(bad.inputStream()) }
            assertFalse("$what: $message", message.contains("a file of"))
        }
        // A whole header that gives 900 MB, under the cap: the asset's own length refuses it at once.
        val tooBig = spoiled(12, big)
        val message = failure("900 MB") { LexiconFile.read(tooBig.inputStream(), bytes.size.toLong()) }
        assertTrue(message, message.contains("gives a file of $big bytes in a file of ${bytes.size} bytes"))
        assertTrue(failure("no header") { LexiconFile.read(bytes.copyOf(10).inputStream()) }.contains("too short for its header"))
    }

    /**
     * A damaged file in the APK is read once for the life of the process (#698 review): the app keeps
     * the set, and the next load of the language does not open it again. Only a format error is
     * damage: running out of memory, another IOException or a RuntimeException goes to the caller
     * and leaves nothing remembered, so a later load reads the file again.
     */
    @Test
    fun `a damaged APK file is not read again, and other errors are not taken for damage`() {
        val misspellings = Misspellings(mapOf("alot" to "a lot"))
        val compiled = LexiconFile.write(Lexicon.load("the\t100\nalot\t50\ncat\t10\n".reader().buffered(), misspellings.leftOut), misspellings.leftOut)
        val damaged = compiled.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        var bytes = damaged
        val opened = ArrayList<String>()
        val source = AssetSource(
            "xx", list = { folder -> if (folder == "dict") arrayOf("xx.lex") else null },
            openAsset = { path -> opened += path; bytes.inputStream() },
            rules = LanguageRules.builtIn("en"), assetLength = { it.available().toLong() },
        )
        val remembered = HashSet<String>()
        val unread = ArrayList<Pair<String, Exception?>>()
        fun load() = Languages.lexicon(source, misspellings, readFailed = { r, e -> unread += r to e }, damaged = remembered) { _, _ -> }

        assertNull(load())
        assertEquals(setOf("xx"), remembered)
        assertTrue(unread.toString(), unread.single().first.contains("into memory") && unread.single().second != null)
        unread.clear()
        opened.clear()
        bytes = compiled // the APK does not change while the app runs: the set is not cleared here
        assertNull(load())
        assertEquals("not opened again", listOf<String>(), opened)
        assertTrue(unread.toString(), unread.single().first.contains("found damaged before") && unread.single().second == null)

        // Errors that are no damage of the file: thrown on to the caller (which tries again later),
        // never remembered. With a text to read instead, that text gives the words.
        for (thrown in listOf(OutOfMemoryError("test"), IOException("a stream error"), IllegalStateException("a reader that broke"))) {
            for (withText in listOf(false, true)) {
                val failing = object : LanguageSource {
                    override val id = "yy"
                    override val rules = LanguageRules.builtIn("en")
                    override fun open(entry: LanguageEntry): BufferedReader? =
                        if (withText && entry == LanguageEntry.WORDS) "the\t100\ncat\t10\n".reader().buffered() else null
                    override fun readLexicon(): ByteBuffer = throw thrown
                }
                val what = "$thrown, text $withText"
                try {
                    val read = Languages.lexicon(failing, misspellings, damaged = remembered) { _, _ -> }
                    assertTrue(what, withText && thrown !is Error)
                    assertEquals(what, listOf("the", "cat"), read!!.words())
                } catch (e: Throwable) {
                    if (e is AssertionError) throw e
                    assertTrue("$what: $e", !withText || thrown is Error)
                    assertSame(what, thrown, e)
                }
                assertEquals(what, setOf("xx"), remembered)
            }
        }
    }

    private fun smallFile(): ByteArray =
        LexiconFile.write(Lexicon.load("the\t100\nalot\t50\ncat\t10\ncats\t5\n".reader().buffered(), EXCLUDE), EXCLUDE)

    private fun failure(what: String, open: () -> Unit): String {
        try {
            open()
        } catch (e: LexiconFormatException) {
            return e.message.orEmpty()
        }
        fail("$what: opened")
        error("unreachable")
    }

    /** Typos of the eval sentences, the words with a letter more or less. */
    private fun nonWords(lang: String, lexicon: Lexicon): List<String> =
        CorrectorFootprintTest.evalCases(lang, NON_WORDS, SEED).flatMap { listOf(it.typed, it.intended + "ъ", it.intended.drop(1)) } +
            listOf("", " ", "\u0000", "zzzzzzzzzzzzzzzzzzzz", lexicon.word(0).uppercase())

    private fun corrector(lang: String, lexicon: Lexicon): Corrector {
        val misspellings = TestData.misspellings(lang)
        return Languages.buildCorrector(
            TestData.source(lang).rules, lexicon, TestData.letterRows(lang), TestData.shiftKey(lang),
            charModel = Languages.charModel(lexicon, misspellings),
            // The mapped list's own pairs (#644 stage 2), the text's for the text-built list.
            bigrams = Languages.bigrams(TestData.source(lang), lexicon),
            abbreviations = TestData.abbreviations(lang),
            misspellings = misspellings,
            properNouns = TestData.properNouns(lang),
            spellingSlips = TestData.spellingSlips(lang),
        )
    }

    private companion object {
        val LANGUAGES = listOf("ru", "en", "he")
        val EXCLUDE = setOf("alot")
        const val SEED = 6441
        const val TYPOS = 500
        const val RARE = 100
        const val FULL_TYPOS = 2000
        const val FULL_RARE = 300
        const val NON_WORDS = 2000
        const val THREADS = 3
    }
}
