package com.github.dm17ryk.smartaikeyboard.llm.download

import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpRequest
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpResponse
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem.State
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadQueue.Finished
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

/**
 * The downloads queue's states (#327) over a fake server, with the transfers run by hand: queued,
 * running two at a time, waiting for Wi-Fi, paused, resumed, cancelled, failed and retried, and every
 * whole file checked to DONE or FAILED (never left at 100 %).
 */
class DownloadQueueTest {
    @get:Rule val folder = TemporaryFolder()

    private val content = ByteArray(SIZE) { it.toByte() }
    private val pending = ArrayList<Runnable>()
    private var decision = NetworkRule.Decision.GO
    private var server: (HttpRequest) -> HttpResponse = { HttpResponse(200, emptyMap(), ByteArrayInputStream(content)) }
    private var finish: (DownloadItem, File) -> Finished = { item, _ -> Finished.Listed("Model ${item.fileName}") }
    private val checked = ArrayList<Long>()
    private var now = 1_000L
    private val store = Memory()

    private class Memory(var saved: List<DownloadItem> = emptyList()) : QueueStore {
        override fun load() = saved
        override fun save(items: List<DownloadItem>) {
            saved = items
        }
    }

    private fun queue(maxRunning: Int = 2) = DownloadQueue(
        store = store,
        dir = folder.root,
        engine = DownloadRun({ server(it) }, { now }, { decision }, { 100L shl 30 }),
        finish = { item, part -> checked += part.length(); finish(item, part) },
        decide = { decision },
        execute = { pending += it },
        clock = { now++ },
        maxRunning = maxRunning,
    )

    private fun request(n: Int = 1) = DownloadQueue.Request("Model $n", "m$n.gguf", "https://example.com/m$n.gguf", SIZE.toLong())

    /** Runs the transfers started so far (and only those). */
    private fun runPending() {
        val now = pending.toList()
        pending.clear()
        now.forEach { it.run() }
    }

    @Test
    fun `a download runs, is checked, and ends listed with its model's name`() {
        val q = queue()
        val item = q.add(request())!!
        assertEquals(State.RUNNING, q.item(item.id)!!.state)
        assertEquals(1, q.activeCount())
        runPending()
        val done = q.item(item.id)!!
        assertEquals(State.DONE, done.state)
        assertEquals("Model m1.gguf", done.message)
        assertEquals(100, done.percent)
        assertTrue(done.finishedAt > 0)
        assertEquals(listOf(SIZE.toLong()), checked)
        assertFalse(q.partFile(item.id).exists())
        assertEquals(0, q.activeCount())
        assertEquals(State.DONE, store.saved.single().state)
    }

    @Test
    fun `a whole file the checks refuse ends failed with their reason, never at 100 %`() {
        finish = { _, _ -> Finished.Refused(Failure.REFUSED, ModelProblem.NoTemplate) }
        val q = queue()
        val id = q.add(request())!!.id
        runPending()
        val failed = q.item(id)!!
        assertEquals(State.FAILED, failed.state)
        // The reason is kept as a value (#775), so the page words it in the language of the day.
        assertEquals(ModelProblem.NoTemplate, failed.problem)
        assertEquals("", failed.message)
        assertEquals(0L, failed.doneBytes)
        assertFalse(q.partFile(id).exists())
    }

    @Test
    fun `a check that crashes ends failed as damaged`() {
        finish = { _, _ -> throw IllegalStateException("bad header") }
        val q = queue()
        val id = q.add(request())!!.id
        runPending()
        assertEquals(Failure.DAMAGED, q.item(id)!!.failure)
        assertEquals(State.FAILED, q.item(id)!!.state)
    }

    @Test
    fun `two run at a time and the next starts when one ends`() {
        val q = queue()
        val ids = (1..3).map { q.add(request(it))!!.id }
        assertEquals(listOf(State.RUNNING, State.RUNNING, State.QUEUED), ids.map { q.item(it)!!.state })
        assertEquals(2, pending.size)
        assertEquals(3, q.activeCount())
        runPending()
        assertEquals(State.RUNNING, q.item(ids[2])!!.state)
        runPending()
        assertTrue(ids.all { q.item(it)!!.state == State.DONE })
    }

    @Test
    fun `on mobile data the user did not allow it waits for Wi-Fi, then goes`() {
        decision = NetworkRule.Decision.WAIT_FOR_WIFI
        val q = queue()
        val id = q.add(request())!!.id
        assertEquals(State.WAITING_WIFI, q.item(id)!!.state)
        assertTrue(pending.isEmpty())
        assertEquals(1, q.activeCount())
        decision = NetworkRule.Decision.OFFLINE
        q.kick()
        assertEquals(State.WAITING_NETWORK, q.item(id)!!.state)
        decision = NetworkRule.Decision.GO
        q.kick()
        assertEquals(State.RUNNING, q.item(id)!!.state)
        runPending()
        assertEquals(State.DONE, q.item(id)!!.state)
    }

    @Test
    fun `Wi-Fi lost while running puts it back to waiting with its part kept`() {
        val q = queue()
        val id = q.add(request())!!.id
        decision = NetworkRule.Decision.WAIT_FOR_WIFI
        runPending()
        assertEquals(State.WAITING_WIFI, q.item(id)!!.state)
    }

    @Test
    fun `pause and resume, queued or running`() {
        val q = queue(maxRunning = 1)
        val running = q.add(request(1))!!.id
        val queued = q.add(request(2))!!.id
        q.pause(queued)
        assertEquals(State.PAUSED, q.item(queued)!!.state)
        q.pause(running)
        runPending()
        assertEquals(State.PAUSED, q.item(running)!!.state)
        assertEquals(0, q.activeCount())
        q.resume(running)
        assertEquals(State.RUNNING, q.item(running)!!.state)
        runPending()
        assertEquals(State.DONE, q.item(running)!!.state)
        assertEquals(State.PAUSED, q.item(queued)!!.state)
    }

    @Test
    fun `cancel removes a download and its part, also a running one once it stops`() {
        val q = queue(maxRunning = 1)
        val running = q.add(request(1))!!.id
        val queued = q.add(request(2))!!.id
        q.partFile(queued).writeBytes(ByteArray(3))
        q.cancel(queued)
        assertNull(q.item(queued))
        assertFalse(q.partFile(queued).exists())
        q.cancel(running)
        assertNotNull(q.item(running))
        runPending()
        assertNull(q.item(running))
        assertFalse(q.partFile(running).exists())
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun `a failure keeps what arrived, and Retry goes on from it to the end`() {
        server = { HttpResponse(503, emptyMap(), ByteArrayInputStream(ByteArray(0))) }
        val q = queue()
        val id = q.add(request())!!.id
        runPending()
        val failed = q.item(id)!!
        assertEquals(State.FAILED, failed.state)
        assertEquals(Failure.SERVER, failed.failure)
        assertEquals("", failed.message)
        assertEquals(0, q.activeCount())
        server = { HttpResponse(200, emptyMap(), ByteArrayInputStream(content)) }
        q.resume(id)
        assertNull(q.item(id)!!.failure)
        runPending()
        assertEquals(State.DONE, q.item(id)!!.state)
    }

    @Test
    fun `a file that changed starts again from nothing`() {
        server = { HttpResponse(200, emptyMap(), ByteArrayInputStream(content + ByteArray(1))) }
        val q = queue()
        val id = q.add(request())!!.id
        runPending()
        assertEquals(Failure.FILE_CHANGED, q.item(id)!!.failure)
        assertEquals(0L, q.item(id)!!.doneBytes)
    }

    @Test
    fun `Retry of a link whose file was replaced by one of another size downloads the new file`() {
        val replaced = content + ByteArray(7) // the link now serves a bigger file
        server = { HttpResponse(200, mapOf("etag" to "\"v2\"", "content-length" to replaced.size.toString()), ByteArrayInputStream(replaced)) }
        val q = queue()
        val id = q.add(request())!!.id // a link: no SHA-256 to hold it to, only the size it had
        runPending()
        assertEquals(Failure.FILE_CHANGED, q.item(id)!!.failure)
        q.resume(id) // Retry
        val retried = q.item(id)!!
        assertEquals(-1L, retried.totalBytes) // the old size is forgotten, the answer gives the new one
        assertNull(retried.validator)
        assertEquals(0L, retried.doneBytes)
        runPending()
        assertEquals(State.DONE, q.item(id)!!.state)
        assertEquals(listOf(replaced.size.toLong()), checked)
    }

    @Test
    fun `Retry of a Hugging Face file still refuses a changed file`() {
        val replaced = content + ByteArray(7)
        server = { HttpResponse(200, mapOf("content-length" to replaced.size.toString()), ByteArrayInputStream(replaced)) }
        val q = queue()
        val id = q.add(request().copy(sha256 = "a".repeat(64)))!!.id // pinned: its size and hash are Hugging Face's
        runPending()
        q.resume(id)
        assertEquals(SIZE.toLong(), q.item(id)!!.totalBytes)
        runPending()
        assertEquals(Failure.FILE_CHANGED, q.item(id)!!.failure)
        assertTrue(checked.isEmpty())
    }

    @Test
    fun `a download that starts over from nothing forgets the old file's validator at once`() {
        // A part of the old file and its ETag; the server no longer resumes and gives no validator.
        val base = DownloadItem("a", "A", "a.gguf", "https://example.com/a.gguf", SIZE.toLong(), validator = "\"old\"", doneBytes = 9, state = State.PAUSED)
        store.saved = listOf(base)
        var savedWhenWriting: String? = "not read"
        val body = object : java.io.InputStream() {
            private val bytes = ByteArrayInputStream(content)
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (savedWhenWriting == "not read") savedWhenWriting = store.saved.single().validator
                return bytes.read(b, off, len)
            }
        }
        server = { HttpResponse(200, mapOf("content-length" to SIZE.toString()), body) }
        val q = queue()
        q.partFile("a").writeBytes(ByteArray(9))
        q.resume("a")
        runPending()
        assertNull(savedWhenWriting) // a restore would not send the old ETag for the new bytes
        assertEquals(State.DONE, q.item("a")!!.state)
    }

    @Test
    fun `after the app stopped, running and checking downloads are queued again`() {
        val base = DownloadItem("a", "A", "a.gguf", "https://example.com/a.gguf", SIZE.toLong())
        store.saved = listOf(
            base.copy(state = State.RUNNING, doneBytes = 7, bytesPerSecond = 9),
            base.copy(id = "b", url = "https://example.com/b.gguf", state = State.CHECKING),
            base.copy(id = "c", url = "https://example.com/c.gguf", state = State.PAUSED),
        )
        val q = queue()
        assertEquals(listOf(State.QUEUED, State.QUEUED, State.PAUSED), q.items().map { it.state })
        assertEquals(7L, q.item("a")!!.doneBytes)
        assertEquals(0L, q.item("a")!!.bytesPerSecond)
        q.schedule()
        assertEquals(2, pending.size)
    }

    @Test
    fun `after the app stopped, waiting downloads ask about the network again`() {
        val base = DownloadItem("a", "A", "a.gguf", "https://example.com/a.gguf", SIZE.toLong(), state = State.WAITING_WIFI)
        store.saved = listOf(base, base.copy(id = "b", url = "https://example.com/b.gguf", state = State.WAITING_NETWORK))
        val q = queue()
        assertEquals(listOf(State.QUEUED, State.QUEUED), q.items().map { it.state })
        q.schedule()
        assertEquals(listOf(State.RUNNING, State.RUNNING), q.items().map { it.state })
        runPending()
        assertTrue(q.items().all { it.state == State.DONE })
    }

    @Test
    fun `the server's validator is saved before the file's bytes are written`() {
        var savedWhenWriting: String? = "not read"
        val body = object : java.io.InputStream() {
            private val bytes = ByteArrayInputStream(content)
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (savedWhenWriting == "not read") savedWhenWriting = store.saved.single().validator
                return bytes.read(b, off, len)
            }
        }
        server = { HttpResponse(200, mapOf("etag" to "\"v1\""), body) }
        val q = queue()
        q.add(request())
        runPending()
        // A process killed mid-file restores the part with the validator that names it (If-Range).
        assertEquals("\"v1\"", savedWhenWriting)
    }

    @Test
    fun `every finished download counts, also when an old one leaves the list for it`() {
        val q = queue(maxRunning = 10)
        assertEquals(0, q.finished)
        repeat(DownloadQueue.MAX_FINISHED + 2) { q.add(request(it)) }
        runPending()
        assertEquals(DownloadQueue.MAX_FINISHED, q.items().size)
        assertEquals(DownloadQueue.MAX_FINISHED + 2, q.finished)
    }

    @Test
    fun `held by the service's time limit, running downloads go back to the queue and nothing starts until released`() {
        val q = queue(maxRunning = 1)
        val running = q.add(request(1))!!.id
        val queued = q.add(request(2))!!.id
        q.hold()
        assertTrue(q.held)
        runPending() // the running transfer sees the hold between blocks
        assertEquals(listOf(State.QUEUED, State.QUEUED), listOf(running, queued).map { q.item(it)!!.state })
        assertTrue(q.partFile(running).exists()) // kept for the resume
        assertTrue(pending.isEmpty())
        q.add(request(3))
        q.kick()
        assertTrue(pending.isEmpty()) // neither a new download nor the network starts one while held
        assertEquals(3, q.activeCount()) // still to do
        q.release()
        assertFalse(q.held)
        assertEquals(State.RUNNING, q.item(running)!!.state)
        runPending()
        runPending()
        runPending()
        assertTrue(q.items().all { it.state == State.DONE })
    }

    @Test
    fun `a pause the user asked for stays a pause through a hold`() {
        val q = queue()
        val id = q.add(request())!!.id
        q.pause(id)
        q.hold()
        runPending()
        assertEquals(State.PAUSED, q.item(id)!!.state)
    }

    @Test
    fun `only https links are queued, and the same link only once`() {
        val q = queue()
        assertNull(q.add(request().copy(url = "http://example.com/m.gguf")))
        val first = q.add(request())!!
        assertSame(first.id, q.add(request())!!.id)
        assertEquals(1, q.items().size)
    }

    @Test
    fun `only the newest finished downloads stay listed, and Clear removes them`() {
        val q = queue(maxRunning = 10)
        repeat(DownloadQueue.MAX_FINISHED + 2) { q.add(request(it)) }
        runPending()
        assertEquals(DownloadQueue.MAX_FINISHED, q.items().size)
        assertTrue(q.items().all { it.state == State.DONE })
        q.clearFinished()
        assertTrue(q.items().isEmpty())
    }

    @Test
    fun `the version grows with every change, for the pages that poll`() {
        val q = queue()
        val before = q.version
        q.add(request())
        assertTrue(q.version > before)
    }

    private companion object {
        const val SIZE = 300_000
    }
}
