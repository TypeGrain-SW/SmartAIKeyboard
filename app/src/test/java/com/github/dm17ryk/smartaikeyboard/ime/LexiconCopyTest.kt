package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFormatException
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The copies of the compiled word lists that the app maps (#644, [LexiconCopies]): made once, checked
 * through a stream when made and after each update, made again when the APK brings another file or the
 * copy is cut off or damaged, and not made again at every load when a fresh copy does not work: until
 * the app changes when the file itself fails, until the keyboard starts again when the storage did.
 */
class LexiconCopyTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun compiled(text: String): ByteArray = LexiconFile.write(Lexicon.load(text.reader().buffered()), emptySet())

    private val first = compiled("the\t100\ncat\t10\n")
    private val second = compiled("the\t100\ncat\t10\ndog\t5\n")

    private val dir by lazy { File(temp.root, "lexicons") }

    /** Copies made, by file name. */
    private val made = ArrayList<String>()

    private fun copies(stamp: String = "1") = LexiconCopies(dir, stamp) { name, bytes, _ -> made += name; assertTrue(bytes > 0) }

    private fun open(mapped: LexiconFile.Mapped) = LexiconFile.open(mapped.buffer, emptySet(), checkBody = !mapped.bodyChecked)

    /**
     * A copy as an earlier load under [stamp] left it, written here rather than mapped: Windows, where
     * the tests also run, will not replace or delete a file that is still mapped.
     */
    private fun place(name: String, bytes: ByteArray, stamp: String = "1") {
        dir.mkdirs()
        File(dir, name).writeBytes(bytes)
        File(dir, "$name.checked").writeText(stamp)
    }

    @Test
    fun `the copy is made once and kept while the bundled file is the same`() {
        var opened = 0
        val asset = { opened++; ByteArrayInputStream(first) }
        val mapped = copies().map("dict/en.lex", asset)
        assertTrue(mapped.bodyChecked)
        assertEquals(listOf("the", "cat"), open(mapped).words())
        assertEquals(2, opened) // its header, then the whole file
        copies().map("dict/en.lex", asset)
        assertEquals(3, opened) // only the header: the copy is current
        assertEquals(listOf("en.lex"), made)
        assertArrayEquals(first, File(dir, "en.lex").readBytes())
        assertEquals(setOf("en.lex", "en.lex.checked"), dir.list()!!.toSet()) // no temporary file left
    }

    @Test
    fun `the copy of one language does not wait for another's being made (#976)`() {
        val started = CountDownLatch(1)
        val go = CountDownLatch(1)
        val slow = LexiconCopies(dir, "1", writeTo = { file -> started.countDown(); go.await(20, TimeUnit.SECONDS); file.outputStream() })
        val background = thread { slow.map("dict/ru.lex") { ByteArrayInputStream(second) } }
        try {
            assertTrue(started.await(20, TimeUnit.SECONDS))
            val done = CountDownLatch(1)
            thread { copies().map("dict/en.lex") { ByteArrayInputStream(first) }; done.countDown() }
            assertTrue("English is copied while Russian still is", done.await(10, TimeUnit.SECONDS))
        } finally {
            go.countDown()
            background.join()
        }
        assertEquals(setOf("en.lex", "en.lex.checked", "ru.lex", "ru.lex.checked"), dir.list()!!.toSet())
    }

    @Test
    fun `two copies made at once do not both take the last room of the disk (#976)`() {
        val asked = CountDownLatch(2)
        val ended = CountDownLatch(1)
        val room = LexiconCopies(dir, "1", totalSpace = { 0L }).reserve(dir) + first.size + second.size - 1 // for either one, not for both
        val nearlyFull = LexiconCopies(
            dir, "1",
            // Both ask before either goes on, when that is possible at all.
            usableSpace = { asked.countDown(); asked.await(1, TimeUnit.SECONDS); room }, totalSpace = { 0L },
            // Still being written when the other one is refused.
            writeTo = { file -> ended.await(3, TimeUnit.SECONDS); file.outputStream() },
        )
        listOf("en" to first, "ru" to second).map { (lang, file) ->
            thread { runCatching { nearlyFull.map("dict/$lang.lex") { ByteArrayInputStream(file) } }; ended.countDown() }
        }.forEach { it.join() }
        assertEquals(1, dir.list()!!.count { it.endsWith(".lex") })
    }

    @Test
    fun `an update that brings another file replaces the copy`() {
        place("en.lex", first)
        val lexicon = open(copies("2").map("dict/en.lex") { ByteArrayInputStream(second) })
        assertEquals(listOf("the", "cat", "dog"), lexicon.words())
        assertArrayEquals(second, File(dir, "en.lex").readBytes())
    }

    @Test
    fun `a copy cut off is made again at once, told by its length`() {
        // The header whole, the rest cut off: the header alone looks right.
        place("en.lex", first.copyOf(first.size - 8))
        copies().map("dict/en.lex") { ByteArrayInputStream(first) }
        assertArrayEquals(first, File(dir, "en.lex").readBytes())
        assertEquals(listOf("en.lex"), made)
    }

    @Test
    fun `a damaged copy is found by the stream check after an update and made again`() {
        val damaged = first.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        // The same install trusts its checked copy (no pass over every byte at each load)...
        place("en.lex", damaged)
        assertTrue(copies().map("dict/en.lex") { ByteArrayInputStream(first) }.bodyChecked)
        assertEquals(0, made.size)
        // ...the next one reads it whole first, finds the damage and copies the file again.
        place("he.lex", damaged)
        copies("2").map("dict/he.lex") { ByteArrayInputStream(first) }
        assertEquals(listOf("he.lex"), made)
        assertArrayEquals(first, File(dir, "he.lex").readBytes())
        assertEquals("2", File(dir, "he.lex.checked").readText())
    }

    @Test
    fun `a copy whole after an update is checked once and kept`() {
        place("en.lex", first)
        copies("2").map("dict/en.lex") { ByteArrayInputStream(first) }
        assertEquals(0, made.size)
        assertEquals("2", File(dir, "en.lex.checked").readText())
        assertArrayEquals(first, File(dir, "en.lex").readBytes())
    }

    @Test
    fun `a fresh copy that fails is not made again until the app changes`() {
        val bad = first.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        var opened = 0
        val asset = { opened++; ByteArrayInputStream(bad) }
        assertTrue(failure { copies().map("dict/he.lex", asset) }.contains("damaged"))
        assertFalse(File(dir, "he.lex").exists())
        assertEquals(listOf("he.lex.failed"), dir.list()!!.toList()) // and no temporary file
        val before = opened
        assertTrue(failure { copies().map("dict/he.lex", asset) }.contains("before"))
        assertEquals(before, opened) // not even its header read again
        // An update brings the file again: tried once more.
        copies("2").map("dict/he.lex") { ByteArrayInputStream(first) }
        assertArrayEquals(first, File(dir, "he.lex").readBytes())
    }

    @Test
    fun `a checked copy that does not open is not copied again until the app changes`() {
        place("ru.lex", first)
        copies().openFailed("ru", formatError = true)
        assertFalse(File(dir, "ru.lex").exists())
        assertTrue(failure { copies().map("dict/ru.lex") { ByteArrayInputStream(first) } }.contains("before"))
        copies("2").map("dict/ru.lex") { ByteArrayInputStream(first) }
        assertTrue(File(dir, "ru.lex").isFile)
    }

    @Test
    fun `a copy the storage could not make is tried again at the next keyboard start, not at every load`() {
        var diskFull = true
        var opened = 0
        val asset = {
            opened++
            if (diskFull && opened > 1) throw IOException("No space left on device") // the header reads, the copy not
            ByteArrayInputStream(first)
        }
        val keyboard = copies()
        assertTrue(failure { keyboard.map("dict/en.lex", asset) }.contains("No space"))
        assertEquals(emptySet<String>(), keyboard.notMapped()) // no mark: nothing sticks
        assertFalse(File(dir, "en.lex.failed").exists())
        assertEquals(emptyList<String>(), dir.list()!!.toList()) // and no temporary file
        val before = opened
        // The next load of the same keyboard does not try again...
        assertTrue(failure { keyboard.map("dict/en.lex", asset) }.contains("since the keyboard started"))
        assertEquals(before, opened)
        // ...the next keyboard does, and the copy is made.
        diskFull = false
        open(copies().map("dict/en.lex", asset))
        assertArrayEquals(first, File(dir, "en.lex").readBytes())
    }

    @Test
    fun `no copy is started when the disk cannot take it with room to spare`() {
        var opened = 0
        val full = LexiconCopies(dir, "1", usableSpace = { first.size.toLong() * 2 })
        assertTrue(failure { full.map("dict/en.lex") { opened++; ByteArrayInputStream(first) } }.contains("no room"))
        assertEquals(1, opened) // the header only
        assertFalse(File(dir, "en.lex.failed").exists())
        // A disk with room: the next keyboard copies it.
        open(LexiconCopies(dir, "1", usableSpace = { Long.MAX_VALUE }).map("dict/en.lex") { ByteArrayInputStream(first) })
    }

    @Test
    fun `a copy leaves 2 percent of the disk free, at least 16 MB and at most 500 MB`() {
        val gb = 1024L * 1024 * 1024
        val mb = 1024L * 1024
        fun reserve(total: Long) = LexiconCopies(dir, "1", totalSpace = { total }).reserve(dir)
        assertEquals(16 * mb, reserve(500 * mb))
        assertEquals(16 * mb, reserve(800 * mb)) // 2 % is exactly 16 MB
        assertEquals(10 * gb / 50, reserve(10 * gb)) // about 200 MB
        assertEquals(500 * mb, reserve(100 * gb))
        assertEquals(500 * mb, reserve(1024 * gb))
        // 1 GB free of a 100 GB disk: room for the file and 500 MB, so the copy is made.
        open(LexiconCopies(dir, "1", usableSpace = { gb }, totalSpace = { 100 * gb }).map("dict/en.lex") { ByteArrayInputStream(first) })
        // 510 MB free there, for a file of 49 MB (its header says so): no room for it and 500 MB.
        val big = first.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(12, (49 * mb).toInt()) }
        val nearlyFull = LexiconCopies(dir, "1", usableSpace = { 510 * mb }, totalSpace = { 100 * gb })
        assertTrue(failure { nearlyFull.map("dict/ru.lex") { ByteArrayInputStream(big) } }.contains("no room"))
        assertFalse(File(dir, "ru.lex").exists())
    }

    @Test
    fun `the languages marked failed in this install read their text`() {
        place("ru.lex", first)
        copies().openFailed("ru", formatError = true)
        copies().openFailed("he", formatError = true)
        assertEquals(setOf("ru", "he"), copies().notMapped())
        // An update gives them another try.
        assertEquals(emptySet<String>(), copies("2").notMapped())
    }

    @Test
    fun `a checked copy the storage spoiled since is copied again, not marked failed`() {
        place("ru.lex", first.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() })
        copies().openFailed("ru", formatError = true) // a format error of the open; the stream check finds the damage
        assertEquals(emptyList<String>(), dir.list()!!.toList()) // copy and mark gone, no .failed
        assertEquals(emptySet<String>(), copies().notMapped())
        open(copies().map("dict/ru.lex") { ByteArrayInputStream(first) })
        assertEquals(listOf("ru.lex"), made)
    }

    /**
     * #667 review: a damaged middle offset of a word left out, in a copy trusted as checked, fails the
     * open with a format error; the stream check then finds the damage, and the copy is made again
     * instead of the language reading its text until the app changes.
     */
    @Test
    fun `a checked copy with a damaged offset is copied again`() {
        val exclude = setOf("alot", "teh", "wrod")
        val text = "the\t100\nalot\t50\nteh\t40\nwrod\t30\ncat\t10\n"
        val good = LexiconFile.write(Lexicon.load(text.reader().buffered(), exclude), exclude)
        val damaged = good.copyOf()
        val b = ByteBuffer.wrap(damaged).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(b.getInt(LexiconFile.TABLE_AT + 8 * LexiconFile.Section.LEFT_OUT_STARTS.ordinal) + 4, 1_000_000)
        // What the open of the mapped copy throws (opened here from the bytes: Windows, where the
        // tests also run, would not delete a file still mapped).
        val error = try {
            LexiconFile.open(ByteBuffer.wrap(damaged), exclude, checkBody = false)
            null
        } catch (e: LexiconFormatException) {
            e
        }
        assertTrue(CorrectorRepository.checksCopy(error))
        place("ru.lex", damaged)
        copies().openFailed("ru", formatError = CorrectorRepository.marksFailed(error))
        assertEquals(emptyList<String>(), dir.list()!!.toList()) // copy and mark gone, no .failed
        val copied = copies().map("dict/ru.lex") { ByteArrayInputStream(good) }
        assertEquals(exclude, LexiconFile.open(copied.buffer, exclude, checkBody = false).leftOut)
        assertEquals(listOf("ru.lex"), made)
    }

    @Test
    fun `an open that broke the reader copies again a spoiled copy and keeps a whole one`() {
        val broke = IndexOutOfBoundsException("word 9 of 3")
        assertTrue(CorrectorRepository.checksCopy(broke))
        assertFalse(CorrectorRepository.marksFailed(broke))
        // Spoiled since it was checked: copied again.
        place("ru.lex", first.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() })
        copies().openFailed("ru", formatError = false)
        assertEquals(emptyList<String>(), dir.list()!!.toList())
        // Whole: kept as it is, and no mark that would read the text until the app changes.
        place("en.lex", first)
        copies().openFailed("en", formatError = false)
        assertEquals(setOf("en.lex", "en.lex.checked"), dir.list()!!.toSet())
        assertEquals(emptySet<String>(), copies().notMapped())
    }

    @Test
    fun `a copy written wrong by the storage is a storage failure, not a bad file`() {
        var written = 0
        val spoiling = { file: File ->
            object : FilterOutputStream(file.outputStream()) {
                override fun write(b: Int) = super.write(if (written++ == first.size - 1) b xor 1 else b)
            }
        }
        val keyboard = LexiconCopies(dir, "1", writeTo = spoiling)
        assertTrue(failure { keyboard.map("dict/en.lex") { ByteArrayInputStream(first) } }.contains("does not read back"))
        assertFalse(File(dir, "en.lex.failed").exists())
        assertEquals(emptyList<String>(), dir.list()!!.toList()) // and no temporary file
        // The next keyboard, its storage fine, copies it.
        open(copies().map("dict/en.lex") { ByteArrayInputStream(first) })
        assertArrayEquals(first, File(dir, "en.lex").readBytes())
    }

    @Test
    fun `only a format error of the open marks a language failed`() {
        assertTrue(CorrectorRepository.marksFailed(LexiconFormatException("other misspellings")))
        assertTrue(CorrectorRepository.checksCopy(LexiconFormatException("other misspellings")))
        assertTrue(CorrectorRepository.checksCopy(IOException("cannot list the assets")))
        assertFalse(CorrectorRepository.checksCopy(LexiconCopies.Unavailable("no room")))
        assertFalse(CorrectorRepository.checksCopy(null))
        assertFalse(CorrectorRepository.marksFailed(null))
        assertFalse(CorrectorRepository.marksFailed(IOException("cannot list the assets")))
        assertFalse(CorrectorRepository.marksFailed(LexiconCopies.Unavailable("no room")))
        assertFalse(CorrectorRepository.marksFailed(IndexOutOfBoundsException("word 9 of 3")))
    }

    @Test
    fun `cleaning leaves the copies of bundled languages and deletes the rest`() {
        place("en.lex", first)
        place("xx.lex", first)
        File(dir, "en.lex.123.tmp").writeBytes(first.copyOf(100))
        copies().clean(listOf("en.lex", "ru.lex"))
        assertEquals(setOf("en.lex", "en.lex.checked"), dir.list()!!.toSet())
    }

    private fun failure(block: () -> Unit): String {
        try {
            block()
        } catch (e: IOException) {
            return e.message.orEmpty()
        }
        fail("no failure")
        error("unreachable")
    }
}
