package com.github.dm17ryk.smartaikeyboard.llm.download

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelImport
import com.github.dm17ryk.smartaikeyboard.llm.ModelImporter
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogStore
import org.json.JSONArray
import org.json.JSONException
import java.io.File
import java.util.concurrent.Executors

/**
 * The app's one [DownloadQueue] (#327), made on first use: transfers over [CatalogStore]'s client
 * (the token only to huggingface.co), part files in the user models' folder, whole files checked and
 * listed by part 1's import, and [DownloadService] kept running while anything is active.
 */
object ModelDownloads {
    @Volatile private var queue: DownloadQueue? = null
    private val workers = Executors.newFixedThreadPool(DownloadQueue.MAX_RUNNING) { r -> Thread(r, "model-download").apply { isDaemon = true } }

    /** Set by tests: a queue of their own (fake network, no service). */
    @VisibleForTesting
    @Volatile var queueForTests: DownloadQueue? = null

    fun queue(context: Context): DownloadQueue {
        queueForTests?.let { return it }
        queue?.let { return it }
        var restored = false
        val made = synchronized(this) {
            queue ?: build(context.applicationContext).also {
                queue = it
                restored = true
            }
        }
        // Downloads restored after the app was stopped (START_NOT_STICKY: the service is gone) need the
        // service again: its wake lock, its notification and its watch on the network for waiting ones.
        if (restored) keepRunning(context)
        return made
    }

    /** Forgets the queue, so the next [queue] restores it from the prefs as a new process would. */
    @VisibleForTesting
    internal fun forgetForTests() = synchronized(this) { queue = null }

    /** Adds a download and keeps the service running for it. Null for a link that is not https. */
    fun add(context: Context, request: DownloadQueue.Request): DownloadItem? {
        val item = queue(context).add(request) ?: return null
        DebugLog.event("model_download", "action" to "add", "file" to request.fileName, "bytes" to request.totalBytes)
        keepRunning(context)
        return item
    }

    /**
     * Whether a file with [sha256] is on the phone already: the key part 1's import refuses a second
     * copy by (ModelProblem.Already). False when the hash is not known before the download (a link).
     */
    fun installed(context: Context, sha256: String?): Boolean =
        sha256 != null && ModelRegistry(context.applicationContext).hasFile(sha256)

    /**
     * Resume or Retry of [id]; false, and nothing queued, when its file is on the phone already (it came
     * meanwhile another way): the whole file would download only to be refused at its check.
     */
    fun resume(context: Context, id: String): Boolean {
        val queue = queue(context)
        if (installed(context, queue.item(id)?.sha256)) return false
        queue.resume(id)
        keepRunning(context)
        return true
    }

    /**
     * Starts the foreground service when something is to be downloaded and none runs. Called on the
     * user's actions, so it also ends a [DownloadQueue.hold] (the user is back in the app).
     */
    fun keepRunning(context: Context) {
        val queue = queue(context)
        queue.release()
        if (queueForTests != null || queue.activeCount() == 0) return
        val app = context.applicationContext
        try {
            ContextCompat.startForegroundService(app, android.content.Intent(app, DownloadService::class.java))
        } catch (e: IllegalStateException) {
            // Not allowed from the background (Android 12+): the next start from the screen starts it.
            DebugLog.event("model_download", "action" to "service_refused")
        }
    }

    /**
     * A page of the downloads opened (Models, Downloads): downloads Android stopped at the service's time
     * limit go on, as the app is in front again (which also gives the service a new time budget).
     */
    fun goOnIfHeld(context: Context) {
        if (queue(context).held) keepRunning(context)
    }

    private fun build(app: Context): DownloadQueue {
        val registry = ModelRegistry(app)
        val engine = DownloadRun(
            client = CatalogStore.client(app),
            clock = System::currentTimeMillis,
            network = { DownloadPrefs.decide(app) },
            freeBytes = { ModelStore.dir(app).apply { mkdirs() }.usableSpace },
        )
        return DownloadQueue(
            store = PrefsQueueStore(app.getSharedPreferences(ModelStore.PREFS, Context.MODE_PRIVATE)),
            dir = registry.userDir,
            engine = engine,
            finish = { item, part -> finish(app, registry, item, part) },
            decide = { DownloadPrefs.decide(app) },
            execute = workers::execute,
            clock = System::currentTimeMillis,
        ).also { it.schedule() }
    }

    /** Lists a whole file through part 1's checks, after its SHA-256 matched what Hugging Face gave. */
    internal fun finish(app: Context, registry: ModelRegistry, item: DownloadItem, part: File): DownloadQueue.Finished {
        val result = ModelImport.fromFile(registry, part, item.fileName, item.url, ModelImporter.phone(app).totalRamBytes, item.tags)
        return when (result) {
            is ModelImport.Result.Added -> checked(registry, item, result.entry)
            is ModelImport.Result.Failed -> DownloadQueue.Finished.Refused(Failure.REFUSED, result.problem).also {
                DebugLog.event("model_download", "action" to "refused", "file" to item.fileName)
            }
            ModelImport.Result.Cancelled -> DownloadQueue.Finished.Refused(Failure.DAMAGED)
        }
    }

    private fun checked(registry: ModelRegistry, item: DownloadItem, entry: ModelEntry): DownloadQueue.Finished {
        if (item.sha256 != null && item.sha256 != entry.sha256) {
            registry.delete(entry.id)
            DebugLog.event("model_download", "action" to "damaged", "file" to item.fileName)
            return DownloadQueue.Finished.Refused(Failure.DAMAGED)
        }
        DebugLog.event("model_download", "action" to "done", "file" to item.fileName, "bytes" to entry.sizeBytes)
        return DownloadQueue.Finished.Listed(entry.displayName)
    }
}

/** The queue in the models' prefs, as one JSON list. */
class PrefsQueueStore(private val prefs: SharedPreferences) : QueueStore {
    override fun load(): List<DownloadItem> = try {
        val a = JSONArray(prefs.getString(KEY, "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(DownloadItem::fromJson) }
    } catch (e: JSONException) {
        emptyList()
    }

    override fun save(items: List<DownloadItem>) {
        prefs.edit().putString(KEY, JSONArray(items.map { it.toJson() }).toString()).apply()
    }

    private companion object {
        const val KEY = "downloads"
    }
}
