package com.github.dm17ryk.smartaikeyboard.llm.download

import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem
import com.github.dm17ryk.smartaikeyboard.llm.catalog.Https
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem.State
import java.io.File

/** Where the queue keeps its items between runs of the app. */
interface QueueStore {
    fun load(): List<DownloadItem>
    fun save(items: List<DownloadItem>)
}

/**
 * The model downloads (#327): several queued, [maxRunning] at a time, each paused, resumed, cancelled
 * or retried by the user. A file that arrives whole is checked by [finish] (hash, GGUF header,
 * template, limits: part 1's import) before it is listed, so no download stays at 100 %: it ends
 * [State.DONE] or [State.FAILED] with a plain reason. After the app was stopped, a running or
 * checking download is queued again and goes on from its part file.
 *
 * Thread-safe: the page, the service and the transfers all call in.
 */
class DownloadQueue(
    private val store: QueueStore,
    /** Where the part files are. */
    private val dir: File,
    private val engine: DownloadRun,
    private val finish: (DownloadItem, File) -> Finished,
    private val decide: () -> NetworkRule.Decision,
    private val execute: (Runnable) -> Unit,
    private val clock: () -> Long,
    private val maxRunning: Int = MAX_RUNNING,
) {
    /** How a whole file's check ended: listed as [modelName], or refused for [failure] ([problem] says why). */
    sealed interface Finished {
        data class Listed(val modelName: String) : Finished
        data class Refused(val failure: Failure, val problem: ModelProblem? = null) : Finished
    }

    /** What the page asks to download; [totalBytes] -1 when not known. */
    data class Request(
        val name: String, val fileName: String, val url: String, val totalBytes: Long,
        val sha256: String? = null, val quant: String = "", val tags: List<String> = emptyList(),
    )

    private class Flags : DownloadRun.Control {
        @Volatile override var paused = false
        @Volatile override var cancelled = false
    }

    private val lock = Any()
    private val items = ArrayList<DownloadItem>()
    private val flags = HashMap<String, Flags>()
    private var counter = 0

    /** Grows with every change, for pages that poll. */
    @Volatile var version = 0
        private set

    /**
     * How many downloads finished (listed) since the app started: pages redraw their models when it
     * grows. Not a count of the list, which keeps only the newest [MAX_FINISHED].
     */
    @Volatile var finished = 0
        private set

    init {
        // A download running or being checked when the app stopped goes on from its part file; one
        // waiting for the network asks again, as no one watched the network while the app was stopped.
        items += store.load().map { if (it.state in RESTARTED) it.copy(state = State.QUEUED, bytesPerSecond = 0) else it }
    }

    fun items(): List<DownloadItem> = synchronized(lock) { items.toList() }

    fun item(id: String): DownloadItem? = synchronized(lock) { items.firstOrNull { it.id == id } }

    /** How many are queued, running, waiting or being checked: the Downloads badge. */
    fun activeCount(): Int = synchronized(lock) { items.count { it.active } }

    fun partFile(id: String) = File(dir, "$id$PART")

    /** Adds [request] and starts it when it may; the one already there for the same link, if any. Null for a link that is not https. */
    fun add(request: Request): DownloadItem? {
        if (!Https.isHttps(request.url)) return null
        val item = synchronized(lock) {
            items.firstOrNull { it.url == request.url && it.state != State.DONE }?.let { return it }
            val id = "dl-${clock()}-${counter++}"
            DownloadItem(
                id = id, name = request.name, fileName = request.fileName, url = request.url, totalBytes = request.totalBytes,
                sha256 = request.sha256, quant = request.quant, tags = request.tags,
            ).also { items += it; changed() }
        }
        schedule()
        return item(item.id) ?: item
    }

    /** Stops [id] and keeps what it has: Resume goes on from there. */
    fun pause(id: String): Unit = synchronized(lock) {
        val item = items.firstOrNull { it.id == id } ?: return
        when (item.state) {
            State.RUNNING -> flags[id]?.paused = true
            State.QUEUED, State.WAITING_WIFI, State.WAITING_NETWORK -> set(id) { it.copy(state = State.PAUSED, bytesPerSecond = 0) }
            else -> Unit
        }
    }

    /**
     * Queues a paused or failed download again (Resume, Retry); it goes on from its part file. A failed
     * one whose part file is gone (the file changed on the server, or its check refused it) starts from
     * nothing and forgets the old file's validator. A link (no SHA-256) also forgets the old size, so a
     * file replaced by one of another size downloads; a Hugging Face file keeps its size and still
     * refuses a changed file.
     */
    fun resume(id: String) {
        synchronized(lock) {
            val item = items.firstOrNull { it.id == id } ?: return
            if (item.state != State.PAUSED && item.state != State.FAILED) return
            val fromNothing = item.state == State.FAILED && !partFile(id).exists()
            set(id) {
                val queued = it.copy(state = State.QUEUED, failure = null, message = "", problem = null)
                if (!fromNothing) queued
                else queued.copy(doneBytes = 0, validator = null, totalBytes = if (it.sha256 == null) UNKNOWN_SIZE else it.totalBytes)
            }
        }
        schedule()
    }

    /** Stops [id] for good and deletes what it downloaded. A finished one only leaves the list. */
    fun cancel(id: String) {
        synchronized(lock) {
            val item = items.firstOrNull { it.id == id } ?: return
            if (item.state == State.RUNNING || item.state == State.CHECKING) {
                flags[id]?.cancelled = true
                return
            }
            items.remove(item)
            partFile(id).delete()
            changed()
        }
        schedule()
    }

    /** Shows [shown] as they are (a running one with its speed), without starting or saving them: screenshots. */
    @androidx.annotation.VisibleForTesting
    fun showForTests(shown: List<DownloadItem>) = synchronized(lock) {
        items.clear()
        items += shown
        version++
    }

    /** Clears the finished ones from the list (their models stay on the phone). */
    fun clearFinished() = synchronized(lock) {
        if (items.removeAll { it.state == State.DONE }) changed()
    }

    /** Running downloads stopped by [hold], to be queued again (not paused) when they stop. */
    private val heldIds = HashSet<String>()

    /** Set by [hold]: no download starts until [release]. */
    @Volatile var held = false
        private set

    /**
     * Android stopped the download service (its time limit for background transfers): running downloads
     * stop between blocks and go back to the queue with their part files, and none starts until
     * [release] (the user is back in the app). A download the user paused stays paused.
     */
    fun hold() = synchronized(lock) {
        held = true
        items.filter { it.state == State.RUNNING && flags[it.id]?.paused != true }.forEach { r ->
            heldIds += r.id
            flags[r.id]?.paused = true
        }
    }

    /** Ends a [hold]: queued downloads start again. */
    fun release() {
        synchronized(lock) {
            if (!held) return
            held = false
        }
        schedule()
    }

    /** The network may have changed: waiting downloads try again. */
    fun kick() {
        synchronized(lock) {
            items.filter { it.state == State.WAITING_WIFI || it.state == State.WAITING_NETWORK }
                .forEach { w -> set(w.id) { it.copy(state = State.QUEUED) } }
        }
        schedule()
    }

    /** Starts queued downloads while fewer than [maxRunning] run and the network rule says go. */
    fun schedule() {
        val start = synchronized(lock) {
            if (held) return
            val queued = items.filter { it.state == State.QUEUED }
            if (queued.isEmpty()) return
            val free = maxRunning - items.count { it.state == State.RUNNING || it.state == State.CHECKING }
            if (free <= 0) return
            when (val decision = decide()) {
                NetworkRule.Decision.GO -> queued.take(free).onEach { q ->
                    flags[q.id] = Flags()
                    set(q.id) { it.copy(state = State.RUNNING) }
                }
                else -> {
                    val waiting = if (decision == NetworkRule.Decision.WAIT_FOR_WIFI) State.WAITING_WIFI else State.WAITING_NETWORK
                    queued.forEach { q -> set(q.id) { it.copy(state = waiting, bytesPerSecond = 0) } }
                    emptyList()
                }
            }
        }
        start.forEach { item -> execute(Runnable { transfer(item.id) }) }
    }

    /** Runs one download to its end and records how it ended. */
    private fun transfer(id: String) {
        val item = item(id) ?: return
        val control = synchronized(lock) { flags[id] } ?: Flags()
        val part = partFile(id).also { dir.mkdirs() }
        val outcome = engine.run(item, part, control) { done, total, speed, validator ->
            // A changed validator is saved at once (the run reports it before it writes the body): a process
            // killed mid-file must resume with the If-Range that names the bytes in the part file. From the
            // start (nothing written yet) only the answer's validator counts, even none.
            val now = item(id)?.validator
            val next = if (done == 0L) validator else validator ?: now
            update(id, save = next != now) { it.copy(doneBytes = done, totalBytes = total, bytesPerSecond = speed, validator = next) }
        }
        when {
            outcome is DownloadRun.Outcome.Cancelled || control.cancelled -> drop(id)
            outcome is DownloadRun.Outcome.Complete -> check(id, part, outcome, control)
            else -> end(id, outcome)
        }
        schedule()
    }

    /** A whole file: checked, then listed or refused. Never left at 100 %. */
    private fun check(id: String, part: File, outcome: DownloadRun.Outcome.Complete, control: Flags) {
        update(id, save = true) {
            it.copy(state = State.CHECKING, doneBytes = outcome.totalBytes, totalBytes = outcome.totalBytes, bytesPerSecond = 0, validator = outcome.validator)
        }
        val item = item(id) ?: return
        val result = try {
            finish(item, part)
        } catch (e: RuntimeException) {
            Finished.Refused(Failure.DAMAGED)
        }
        part.delete()
        if (control.cancelled) return drop(id)
        update(id, save = true) {
            when (result) {
                is Finished.Listed -> it.copy(state = State.DONE, message = result.modelName, finishedAt = clock())
                is Finished.Refused -> it.copy(state = State.FAILED, failure = result.failure, message = "", problem = result.problem, doneBytes = 0)
            }
        }
        if (result is Finished.Listed) synchronized(lock) { finished++ }
        trimFinished()
    }

    private fun end(id: String, outcome: DownloadRun.Outcome) = update(id, save = true) {
        val wasHeld = heldIds.remove(id)
        when (outcome) {
            DownloadRun.Outcome.Paused -> it.copy(state = if (wasHeld) State.QUEUED else State.PAUSED, bytesPerSecond = 0)
            is DownloadRun.Outcome.Waiting -> it.copy(
                state = if (outcome.decision == NetworkRule.Decision.WAIT_FOR_WIFI) State.WAITING_WIFI else State.WAITING_NETWORK,
                bytesPerSecond = 0,
            )
            is DownloadRun.Outcome.Failed -> it.copy(
                state = State.FAILED, failure = outcome.failure, message = "", problem = null, bytesPerSecond = 0,
                doneBytes = if (outcome.kept) it.doneBytes else 0, validator = if (outcome.kept) it.validator else null,
            )
            else -> it
        }
    }

    private fun drop(id: String) = synchronized(lock) {
        heldIds.remove(id)
        items.removeAll { it.id == id }
        flags.remove(id)
        partFile(id).delete()
        changed()
    }

    /** Keeps the newest [MAX_FINISHED] finished downloads on the list. */
    private fun trimFinished() = synchronized(lock) {
        val done = items.filter { it.state == State.DONE }.sortedByDescending { it.finishedAt }
        if (done.size > MAX_FINISHED) {
            items.removeAll(done.drop(MAX_FINISHED).toSet())
            changed()
        }
    }

    /** Changes [id] in place; [save] writes the list (state changes; progress alone is not saved). */
    private fun update(id: String, save: Boolean = false, change: (DownloadItem) -> DownloadItem): Unit = synchronized(lock) {
        val i = items.indexOfFirst { it.id == id }
        if (i < 0) return
        items[i] = change(items[i])
        if (items[i].state != State.RUNNING && items[i].state != State.CHECKING) flags.remove(id)
        if (save) changed() else version++
    }

    private fun set(id: String, change: (DownloadItem) -> DownloadItem) = update(id, save = true, change)

    private fun changed() {
        version++
        store.save(items.toList())
    }

    companion object {
        const val MAX_RUNNING = 2
        const val MAX_FINISHED = 5
        const val PART = ".part"
        /** [DownloadItem.totalBytes] when the size is not known yet: the server's answer gives it. */
        private const val UNKNOWN_SIZE = -1L
        /** The states a download is queued again from when the app starts. */
        private val RESTARTED = setOf(State.RUNNING, State.CHECKING, State.WAITING_WIFI, State.WAITING_NETWORK)
    }
}
