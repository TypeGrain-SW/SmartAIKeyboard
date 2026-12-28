package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.feedback.RelayAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** Sending the finished log files one by one (#336): what is deleted, and where it stops. */
class RelayLogQueueTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun files(vararg names: String) = names.map { File(tmp.root, it).apply { writeText("{\"t\":1}\n") } }

    /** A sender answering from [answers] in turn, recording the names sent. */
    private class Scripted(vararg answers: LogUploadResult) : LogSender {
        val queue = ArrayDeque(answers.toList())
        val sent = mutableListOf<String>()
        override fun send(file: File): LogUploadResult {
            sent += file.name
            return queue.removeFirst()
        }
    }

    @Test
    fun `every file the relay took is deleted from the phone`() {
        val logs = files("a.jsonl", "b.jsonl")
        val sender = Scripted(LogUploadResult.Sent, LogUploadResult.Sent)
        val run = RelayLogQueue(sender).send(logs) { true }
        assertEquals(listOf("a.jsonl", "b.jsonl"), sender.sent)
        assertEquals(2, run.sent)
        assertEquals(0, run.dropped)
        assertNull(run.stoppedBy)
        assertTrue(logs.none { it.exists() })
    }

    @Test
    fun `a file the relay will never take is dropped, and the rest still go`() {
        val logs = files("a.jsonl", "b.jsonl")
        val run = RelayLogQueue(Scripted(LogUploadResult.Rejected(413, "too large"), LogUploadResult.Sent)).send(logs) { true }
        assertEquals(1, run.sent)
        assertEquals(1, run.dropped)
        assertTrue(logs.none { it.exists() })
    }

    @Test
    fun `a limit or no network stops the run and keeps the rest for the next one`() {
        for (stop in listOf(LogUploadResult.RateLimited("install_limit", 60), LogUploadResult.Failed("no route"))) {
            val logs = files("a.jsonl", "b.jsonl", "c.jsonl")
            val sender = Scripted(LogUploadResult.Sent, stop)
            val run = RelayLogQueue(sender).send(logs) { true }
            assertEquals(listOf("a.jsonl", "b.jsonl"), sender.sent)
            assertEquals(1, run.sent)
            assertEquals(stop, run.stoppedBy)
            assertFalse(logs[0].exists())
            assertTrue("the file not taken stays", logs[1].exists())
            assertTrue(logs[2].exists())
        }
    }

    @Test
    fun `turned off during a run, nothing more is sent`() {
        val logs = files("a.jsonl", "b.jsonl")
        var on = true
        val sender = object : LogSender {
            override fun send(file: File): LogUploadResult {
                on = false // the user turns it off while the first file goes
                return LogUploadResult.Sent
            }
        }
        val run = RelayLogQueue(sender).send(logs) { on }
        assertEquals(1, run.sent)
        assertTrue(run.turnedOff)
        assertTrue(logs[1].exists())
    }

    @Test
    fun `a level turned off right before a file is posted keeps the file, and the other levels still go`() {
        val logs = files("1_words.jsonl", "2_anon.jsonl")
        // The words' consent is taken back after the queue asked, while the body was made.
        val queue = RelayLogQueue { level -> if (level == LogLevel.WORDS) LogSender { LogUploadResult.TurnedOff } else LogSender { LogUploadResult.Sent } }
        val run = queue.send(logs) { true }
        assertEquals(1, run.sent)
        assertTrue(run.turnedOff)
        assertNull(run.stoppedBy)
        assertTrue("left for its switch to delete", logs[0].exists())
        assertFalse(logs[1].exists())
    }

    @Test
    fun `Wi-Fi lost during an automatic run stops it before the next request, keeping the rest`() {
        val logs = files("a_anon.jsonl", "b_anon.jsonl", "c_anon.jsonl")
        var metered = false
        val posted = mutableListOf<String>()
        val queue = RelayLogQueue { level ->
            RelayLogSender("https://relay.test/v1/logs", level, "install-1", "1.0", ready = {
                if (metered) LogUploadResult.Failed("the network is metered now") else null
            }) { url, _, _ ->
                posted += url
                metered = true // Wi-Fi drops once the first file went
                RelayAnswer(202, "{}")
            }
        }
        val run = queue.send(logs) { true }
        assertEquals(1, posted.size)
        assertEquals(1, run.sent)
        assertEquals(LogUploadResult.Failed("the network is metered now"), run.stoppedBy)
        assertFalse(logs[0].exists())
        assertTrue(logs[1].exists() && logs[2].exists())
    }

    @Test
    fun `each file goes at the level it was written at, and a level turned off is not sent`() {
        val logs = files("1_anon.jsonl", "2_full.jsonl", "3_words.jsonl", "4.jsonl")
        val sent = mutableListOf<Pair<LogLevel, String>>()
        val queue = RelayLogQueue { level -> LogSender { sent += level to it.name; LogUploadResult.Sent } }
        val run = queue.send(logs) { it != LogLevel.WORDS }
        assertEquals(listOf(LogLevel.ANON to "1_anon.jsonl", LogLevel.FULL to "2_full.jsonl", LogLevel.FULL to "4.jsonl"), sent)
        assertEquals(3, run.sent)
        assertTrue(run.turnedOff)
        assertTrue("a level turned off is left for its switch to delete", logs[2].exists())
    }

    @Test
    fun `a file held back is never sent, even while its level goes`() {
        val logs = files("1_full_held.jsonl", "2_full.jsonl", "3_held.jsonl")
        val sent = mutableListOf<String>()
        val run = RelayLogQueue { _: LogLevel -> LogSender { sent += it.name; LogUploadResult.Sent } }.send(logs) { true }
        assertEquals(listOf("2_full.jsonl"), sent)
        assertEquals(1, run.sent)
        assertFalse(run.turnedOff)
        assertTrue("held back files stay on the phone", logs[0].exists() && logs[2].exists())
    }

    @Test
    fun `an install upgraded with Debug mode on sends its full log only after the new consent, and never what came before it`() {
        val pending = PendingLogs(tmp.newFolder("pending"))
        fun write(name: String) = File(pending.dir, name).writeText("{\"t\":1}\n")
        // Written before the upgrade (no level in the name) and after it, before the consent was shown.
        write("20261201-100000-000.jsonl")
        write("20261212-090000-000_full.jsonl")
        val sent = mutableListOf<String>()
        val queue = RelayLogQueue { _: LogLevel -> LogSender { sent += it.name; LogUploadResult.Sent } }
        // An upgraded install starts without the versioned consent: Debug mode's full log stays on the phone.
        var consent = 0
        fun run() = queue.send(pending.finishAll()) {
            it in LogChoice.sent(debugMode = true, stats = false, words = false, relay = true, fullConsent = consent, wordsConsent = 0, statsConsent = LogChoice.STATS_CONSENT_VERSION)
        }
        run()
        assertEquals(emptyList<String>(), sent)
        assertEquals(2, pending.logFiles().size)
        // Accepted on the Debug page: what was recorded before is held back, then the consent is saved.
        assertTrue(pending.holdBack())
        consent = LogChoice.FULL_CONSENT_VERSION
        write("20261212-100000-000_full.jsonl")
        run()
        assertEquals(listOf("20261212-100000-000_full.jsonl"), sent)
        // The logs from before the consent stay for Share logs, and go when Debug mode is turned off.
        assertEquals(listOf("20261201-100000-000_held.jsonl", "20261212-090000-000_full_held.jsonl"), pending.logFiles().map { it.name })
    }

    /** The stats on and "Also send corrected words" on, from before #437 (no consent version stored). */
    private class UpgradedWords {
        var words = true
        var consent = 0
        val store = object : LogUploadStore {
            override var autoSend = true
            override var statsConsent = LogChoice.STATS_CONSENT_VERSION
            override var words: Boolean
                get() = this@UpgradedWords.words
                set(v) { this@UpgradedWords.words = v }
            override var wordsConsent: Int
                get() = consent
                set(v) { consent = v }
            override var nextUploadAt = 0L
        }

        fun sent() = LogChoice.sent(debugMode = false, stats = true, words = words, relay = true, fullConsent = 0, wordsConsent = consent, statsConsent = LogChoice.STATS_CONSENT_VERSION)
        fun kept() = LogChoice.kept(debugMode = false, stats = true, words = words, relay = true)
    }

    @Test
    fun `words logs from before the words consent wait on the phone and go once the user agrees again`() {
        val pending = PendingLogs(tmp.newFolder("pending"))
        fun write(name: String) = File(pending.dir, name).writeText("{\"t\":1}\n")
        write("20261201-100000-000_words.jsonl")
        write("20261214-090000-000_anon.jsonl")
        val upgraded = UpgradedWords()
        val sent = mutableListOf<String>()
        val queue = RelayLogQueue { _: LogLevel -> LogSender { sent += it.name; LogUploadResult.Sent } }
        // Not asked yet: only the word-free stats go, the words log waits.
        queue.send(pending.finishAll()) { it in upgraded.sent() }
        assertEquals(listOf("20261214-090000-000_anon.jsonl"), sent)
        assertEquals(listOf("20261201-100000-000_words.jsonl"), pending.logFiles().map { it.name })
        // Keep it on: the version is stored, and the words log goes.
        RelayLogSwitch(upgraded.store, InstallId(object : IdSlot {
            override fun get() = "install-1"
            override fun set(value: String) {}
        })) { pending.deleteLevels(LogLevel.entries.toSet() - upgraded.kept()) }.turnWordsOn()
        assertEquals(LogChoice.WORDS_CONSENT_VERSION, upgraded.consent)
        queue.send(pending.finishAll()) { it in upgraded.sent() }
        assertEquals(listOf("20261214-090000-000_anon.jsonl", "20261201-100000-000_words.jsonl"), sent)
        assertEquals(emptyList<File>(), pending.logFiles())
    }

    @Test
    fun `declining the words consent deletes the words logs not sent yet, the stats' stay`() {
        val pending = PendingLogs(tmp.newFolder("pending"))
        fun write(name: String) = File(pending.dir, name).writeText("{\"t\":1}\n")
        write("20261201-100000-000_words.jsonl")
        write("20261214-090000-000_anon.jsonl")
        val upgraded = UpgradedWords()
        // What DebugLog.refresh does: the levels no longer kept are deleted.
        RelayLogSwitch(upgraded.store, InstallId(object : IdSlot {
            override fun get() = "install-1"
            override fun set(value: String) {}
        })) { pending.deleteLevels(LogLevel.entries.toSet() - upgraded.kept()) }.turnWordsOff()
        assertFalse(upgraded.words)
        assertEquals(0, upgraded.consent)
        assertEquals(listOf("20261214-090000-000_anon.jsonl"), pending.logFiles().map { it.name })
        val sent = mutableListOf<String>()
        RelayLogQueue { _: LogLevel -> LogSender { sent += it.name; LogUploadResult.Sent } }.send(pending.finishAll()) { it in upgraded.sent() }
        assertEquals(listOf("20261214-090000-000_anon.jsonl"), sent)
    }

    /** A relay answering [answers] in turn (an IOException is thrown), recording each address asked. */
    private class Relay(vararg answers: Any) : BodyPost {
        val queue = ArrayDeque(answers.toList())
        val urls = mutableListOf<String>()
        override fun post(url: String, body: ByteArray, contentType: String): RelayAnswer {
            urls += url
            return when (val next = queue.removeFirst()) {
                is IOException -> throw next
                else -> next as RelayAnswer
            }
        }
    }

    private val notDeployed = RelayAnswer(404, "{\"error\":\"not found\"}")
    private val taken = RelayAnswer(202, "{\"key\":\"k\"}")

    private fun queueTo(relay: Relay) =
        RelayLogQueue { level -> RelayLogSender("https://relay.test/v1/logs", level, "install-1", "1.0", transport = relay) }

    @Test
    fun `a relay that does not take logs yet (404) or no network keeps every file, and they go once it answers`() {
        for (failure in listOf<Any>(notDeployed, IOException("no route"), RelayAnswer(503, "{\"error\":\"try later\"}"))) {
            tmp.root.listFiles().orEmpty().forEach { it.delete() }
            val logs = files("1_anon.jsonl", "2_words.jsonl", "3_full.jsonl")
            val first = queueTo(Relay(failure)).send(logs) { true }
            assertEquals("$failure", 0, first.sent)
            assertEquals(0, first.dropped)
            assertTrue("$failure", first.stoppedBy is LogUploadResult.Failed)
            assertTrue("$failure keeps them all", logs.all { it.exists() })
            assertEquals(3_600_000L, LogSchedule.nextAfter(first, 0L))
            // Later, the relay takes logs: everything waiting goes.
            val relay = Relay(taken, taken, taken)
            val later = queueTo(relay).send(logs) { true }
            assertEquals(3, later.sent)
            assertTrue(logs.none { it.exists() })
            assertEquals(listOf("anon", "words", "full"), relay.urls.map { Regex("level=([a-z]+)").find(it)!!.groupValues[1] })
        }
    }

    @Test
    fun `every level's upload carries the install id`() {
        val relay = Relay(taken, taken, taken)
        queueTo(relay).send(files("1_anon.jsonl", "2_words.jsonl", "3_full.jsonl")) { true }
        assertEquals(3, relay.urls.size)
        relay.urls.forEach { assertTrue(it, it.contains("installId=install-1")) }
    }

    @Test
    fun `while the relay keeps failing, the waiting logs stay under the cap, oldest dropped first`() {
        val pending = PendingLogs(File(tmp.root, "pending"))
        val mb = 1024L * 1024
        val stamps = (10..17).map { "20261212-1${it}000-000" }
        for (stamp in stamps) {
            // A day of typing: a new 3 MB file, then a try that fails.
            pending.startFile(stamp, LogLevel.FULL, fileBytes = 3 * mb).let { RandomAccessFile(it, "rw").use { raf -> raf.setLength(3 * mb) } }
            val run = queueTo(Relay(notDeployed)).send(pending.finishAll()) { true }
            assertEquals(0, run.sent)
            assertTrue(pending.logFiles().sumOf { it.length() } <= PendingLogs.MAX_BYTES)
        }
        // The newest stay, the oldest went to make room.
        val kept = pending.logFiles().map { it.name.substringBefore('_') }
        assertEquals(stamps.takeLast(kept.size), kept)
        assertEquals(3, kept.size)
        val relay = Relay(taken, taken, taken)
        assertEquals(3, queueTo(relay).send(pending.finishAll()) { true }.sent)
        assertEquals(emptyList<File>(), pending.logFiles())
    }

    @Test
    fun `a file gone meanwhile is skipped`() {
        val logs = files("a.jsonl", "b.jsonl")
        logs[0].delete()
        val sender = Scripted(LogUploadResult.Sent)
        val run = RelayLogQueue(sender).send(logs) { true }
        assertEquals(listOf("b.jsonl"), sender.sent)
        assertEquals(1, run.sent)
    }

    @Test
    fun `the next run is a day later, or an hour after a failure, or when the limit says`() {
        val now = 1_000_000_000_000L
        val hour = 3_600_000L
        val ok = LogRun(sent = 3, dropped = 0, stoppedBy = null)
        assertEquals(now + 24 * hour, LogSchedule.nextAfter(ok, now))
        assertEquals(now + 24 * hour, LogSchedule.nextAfter(LogRun(0, 0, null), now))
        assertEquals(now + hour, LogSchedule.nextAfter(LogRun(1, 0, LogUploadResult.Failed("x")), now))
        assertEquals(now + 5 * hour, LogSchedule.nextAfter(LogRun(0, 0, LogUploadResult.RateLimited("install_limit", 5 * 3600)), now))
        // A short wait or none said: at least an hour, so the relay is not asked again and again.
        assertEquals(now + hour, LogSchedule.nextAfter(LogRun(0, 0, LogUploadResult.RateLimited("rate_limited", 60)), now))
        assertEquals(now + hour, LogSchedule.nextAfter(LogRun(0, 0, LogUploadResult.RateLimited(null, null)), now))
        // Never more than a day.
        assertEquals(now + 24 * hour, LogSchedule.nextAfter(LogRun(0, 0, LogUploadResult.RateLimited(null, 9 * 24 * 3600)), now))
        assertTrue(LogSchedule.due(nextAt = now, now = now))
        assertFalse(LogSchedule.due(nextAt = now + 1, now = now))
    }
}
