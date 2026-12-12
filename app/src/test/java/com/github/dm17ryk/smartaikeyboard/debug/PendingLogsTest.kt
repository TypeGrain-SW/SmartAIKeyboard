package com.github.dm17ryk.smartaikeyboard.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

class PendingLogsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dir by lazy { File(tmp.root, "pending") }
    private val logs by lazy { PendingLogs(dir) }

    private fun file(name: String, bytes: Long): File {
        dir.mkdirs()
        return File(dir, name).also { RandomAccessFile(it, "rw").use { raf -> raf.setLength(bytes) } }
    }

    @Test
    fun `nothing is dropped while the logs fit`() {
        assertEquals(emptyList<String>(), PendingLogs.toDrop(listOf("a" to 4L, "b" to 6L), budget = 10))
        assertEquals(emptyList<String>(), PendingLogs.toDrop(emptyList(), budget = 10))
    }

    @Test
    fun `the oldest are dropped first, by name, until the rest fit`() {
        val files = listOf("20261211-120000-000.jsonl" to 4L, "20261210-090000-000.jsonl" to 4L, "20261211-130000-000.jsonl.part" to 4L)
        assertEquals(listOf("20261210-090000-000.jsonl"), PendingLogs.toDrop(files, budget = 8))
        assertEquals(listOf("20261210-090000-000.jsonl", "20261211-120000-000.jsonl"), PendingLogs.toDrop(files, budget = 7))
    }

    @Test
    fun `everything goes when even the newest file is over the budget`() {
        assertEquals(listOf("a", "b"), PendingLogs.toDrop(listOf("a" to 4L, "b" to 20L), budget = 10))
        assertEquals(listOf("a"), PendingLogs.toDrop(listOf("a" to 1L), budget = -5))
    }

    @Test
    fun `a new file makes room in the cap by deleting the oldest logs`() {
        val mb = 1024L * 1024
        file("20261209-100000-000.jsonl", 4 * mb)
        file("20261210-100000-000.jsonl", 4 * mb)
        file("20261211-100000-000.jsonl.part", 3 * mb)
        val next = logs.startFile("20261211-120000-000", LogLevel.ANON, fileBytes = 256 * 1024)
        assertEquals("20261211-120000-000_anon.jsonl.part", next.name)
        assertEquals(listOf("20261210-100000-000.jsonl", "20261211-100000-000.jsonl.part"), logs.logFiles().map { it.name })
        assertTrue(logs.logFiles().sumOf { it.length() } + 256 * 1024 <= PendingLogs.MAX_BYTES)
    }

    @Test
    fun `finishing turns every file being written into a finished one, oldest first`() {
        file("20261211-120000-000.jsonl.part", 3)
        file("20261210-120000-000.jsonl", 3)
        assertEquals(listOf("20261210-120000-000.jsonl", "20261211-120000-000.jsonl"), logs.finishAll().map { it.name })
        assertFalse(File(dir, "20261211-120000-000.jsonl.part").exists())
    }

    @Test
    fun `turning debug mode off deletes every waiting log, finished or not`() {
        file("20261210-120000-000.jsonl", 3)
        file("20261211-120000-000.jsonl.part", 3)
        assertEquals(2, logs.deleteAll())
        assertEquals(emptyList<File>(), logs.logFiles())
        assertEquals(0, dir.listFiles().orEmpty().size)
    }

    @Test
    fun `deleting with no folder yet does nothing`() {
        assertEquals(0, logs.deleteAll())
        assertEquals(0, logs.deleteLevels(LogLevel.entries.toSet()))
        assertEquals(emptyList<File>(), logs.finishAll())
    }

    @Test
    fun `a file's name tells the level it was written at, and one from before levels is Debug mode's`() {
        assertEquals(LogLevel.ANON, PendingLogs.levelOf(File("20261211-120000-000_anon.jsonl")))
        assertEquals(LogLevel.WORDS, PendingLogs.levelOf(File("20261211-120000-000_words.jsonl.part")))
        assertEquals(LogLevel.FULL, PendingLogs.levelOf(File("20261211-120000-000_full.jsonl")))
        assertEquals(LogLevel.FULL, PendingLogs.levelOf(File("20261211-120000-000.jsonl")))
        // The relay takes the name as it is (server/crash-relay/src/logs.js FILE).
        val relayName = Regex("^[A-Za-z0-9][A-Za-z0-9_-]{0,63}\\.jsonl\\.gz$")
        LogLevel.entries.forEach { level ->
            val name = logs.startFile("20261211-120000-000", level, fileBytes = 1).name.removeSuffix(".part")
            assertTrue(name, relayName.matches("$name.gz"))
            assertEquals(level, PendingLogs.levelOf(File(name)))
        }
    }

    @Test
    fun `a switch turned off deletes only its own level's files, finished or not`() {
        file("20261210-120000-000_full.jsonl", 3)
        file("20261210-130000-000_anon.jsonl", 3)
        file("20261210-140000-000_words.jsonl", 3)
        file("20261211-120000-000_anon.jsonl.part", 3)
        file("20261209-120000-000.jsonl", 3) // from before levels: Debug mode's
        assertEquals(3, logs.deleteLevels(setOf(LogLevel.ANON, LogLevel.WORDS)))
        assertEquals(listOf("20261209-120000-000.jsonl", "20261210-120000-000_full.jsonl"), logs.logFiles().map { it.name })
        assertEquals(2, logs.deleteLevels(setOf(LogLevel.FULL)))
        assertEquals(emptyList<File>(), logs.logFiles())
    }

    @Test
    fun `Debug mode's files held back stay on the phone as its own, but are marked never to be sent`() {
        file("20261209-120000-000.jsonl", 3) // from before levels: Debug mode's
        file("20261210-120000-000_full.jsonl", 3)
        file("20261211-120000-000_full.jsonl.part", 3)
        file("20261210-130000-000_anon.jsonl", 3)
        assertTrue(logs.holdBack())
        // Held again: nothing more to do, and still all held.
        assertTrue(logs.holdBack())
        val finished = logs.finishAll()
        assertEquals(
            listOf("20261209-120000-000_held.jsonl", "20261210-120000-000_full_held.jsonl", "20261210-130000-000_anon.jsonl", "20261211-120000-000_full_held.jsonl"),
            finished.map { it.name },
        )
        assertEquals(listOf(true, true, false, true), finished.map { PendingLogs.isHeld(it) })
        // Still Debug mode's: Share logs zips them, and turning Debug mode off deletes them.
        assertEquals(listOf(LogLevel.FULL, LogLevel.FULL, LogLevel.ANON, LogLevel.FULL), finished.map { PendingLogs.levelOf(it) })
        assertEquals(3, logs.deleteLevels(setOf(LogLevel.FULL)))
        assertEquals(listOf("20261210-130000-000_anon.jsonl"), logs.logFiles().map { it.name })
    }

    @Test
    fun `a Debug mode file that cannot be held back says so, so the consent is not saved`() {
        file("20261210-120000-000_full.jsonl", 3)
        file("20261210-130000-000_full.jsonl", 3)
        // The name it would be held back under is taken (by a folder): the rename fails.
        File(dir, "20261210-130000-000_full_held.jsonl").apply { mkdirs(); File(this, "x").writeText("x") }
        assertFalse(logs.holdBack())
        // The other one is held back all the same; the one left keeps its name, and holding back fails again.
        assertTrue(File(dir, "20261210-120000-000_full_held.jsonl").isFile)
        assertTrue(File(dir, "20261210-130000-000_full.jsonl").isFile)
        assertFalse(logs.holdBack())
    }

    @Test
    fun `a folder that cannot be listed is not taken for an empty one`() {
        val missing = PendingLogs(File(dir, "none"))
        assertTrue(missing.holdBack()) // no folder: nothing was recorded
        val notAFolder = File(dir, "file").apply { parentFile!!.mkdirs(); writeText("x") }
        assertFalse(PendingLogs(notAFolder).holdBack())
    }
}
