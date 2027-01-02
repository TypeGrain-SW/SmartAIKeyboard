package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogEntry
import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogResult
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.llm.download.NetworkRule
import com.github.dm17ryk.smartaikeyboard.packs.CatalogAnswer
import com.github.dm17ryk.smartaikeyboard.packs.InstallAnswer
import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
import com.github.dm17ryk.smartaikeyboard.packs.PackFailure
import com.github.dm17ryk.smartaikeyboard.packs.PackStore
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * What the user asked of the [PackStore] in Settings > Languages (#476): the list, a download, an
 * update, a removal. One at a time, on a thread of its own, and it goes on when the page is left.
 * Nothing is asked of the network before a tap. Used on the main thread only.
 */
internal class LanguagePackWork(
    private val app: Context,
    private val store: PackStore,
    /** Whether there is a catalogue to ask; without one the settings show nothing of the packs. */
    val on: Boolean,
    private val background: Executor = Executors.newSingleThreadExecutor { Thread(it, "language-packs") },
) {
    /** A download waiting or going on. */
    class Job(val entry: CatalogEntry, /** The language is on this phone already. */ val update: Boolean) {
        var done = 0L

        /** Given to the background thread. */
        var started = false

        @Volatile
        var cancelled = false
        val percent: Int get() = if (entry.size > 0) (done * PERCENT / entry.size).toInt().coerceIn(0, PERCENT) else 0
    }

    private val main = Handler(Looper.getMainLooper())

    /** The packs of the catalogue; null until the user asked for them. */
    var catalog: List<CatalogEntry>? = null
        private set
    var checking = false
        private set

    /** Why the list did not come. */
    @StringRes
    var catalogProblem: Int? = null
        private set

    private val running = LinkedHashMap<String, Job>()
    private val failed = HashMap<String, Int>()

    /** The room that lacked for a download that [failed], in bytes. */
    private val lacking = HashMap<String, Long>()
    private val going = HashSet<String>()

    /** Told when there is something else to show, or with a job that only went on. */
    var listener: ((Job?) -> Unit)? = null

    fun job(id: String): Job? = running[id]

    /** Whether the pack of the language [id] is being removed. */
    fun removing(id: String): Boolean = id in going

    /** Why the last download or removal of the language [id] did not work. */
    @StringRes
    fun problem(id: String): Int? = failed[id]

    /** How many bytes of room lacked for the last download of the language [id]; 0 when that is not why it failed, or not known. */
    fun missing(id: String): Long = if (id in failed) lacking[id] ?: 0 else 0

    /** The version of the installed pack of the language [id] and the bytes it takes, its compiled words included; null without one. */
    fun installed(id: String): Pair<Int, Long>? = store.installed().firstOrNull { it.id == id }
        ?.let { pack -> pack.manifest.version to pack.manifest.files.values.sumOf { it.bytes } + pack.compiled.length() }

    /** Fetches the list. */
    fun check() {
        if (checking) return
        checking = true
        catalogProblem = null
        tell()
        work({ store.fetchCatalog() }) { answer ->
            checking = false
            when (answer) {
                is CatalogAnswer.Ok -> catalog = answer.catalog.languages
                is CatalogAnswer.Failed -> catalogProblem =
                    if (answer.failure == PackFailure.SERVER) R.string.language_packs_unavailable else text(answer.failure)
                is CatalogAnswer.Refused ->
                    catalogProblem = if (answer.why is CatalogResult.TooNew) R.string.language_packs_new_app else R.string.language_packs_list_refused
                CatalogAnswer.Off -> Unit
            }
        }
    }

    /** Downloads [entry]. A new language also goes on the keyboard; an update leaves on and off as they are. */
    fun download(entry: CatalogEntry) {
        if (entry.id in running || entry.id in going) return
        val job = Job(entry, update = languages().available().any { it.id == entry.id })
        running[entry.id] = job
        failed -= entry.id
        lacking -= entry.id
        tell()
        startNext()
    }

    /**
     * One download at a time is given to the background thread, the next one only once the answer of the one before is
     * dealt with: a late Cancel is taken back before the next download begins (#1032).
     */
    private fun startNext() {
        if (running.values.any { it.started }) return
        val job = running.values.firstOrNull() ?: return
        val entry = job.entry
        job.started = true
        work({
            if (job.cancelled) return@work InstallAnswer.Failed(PackFailure.CANCELLED)
            var shown = 0
            store.install(entry, progress = { done ->
                val percent = if (entry.size > 0) (done * PERCENT / entry.size).toInt() else 0
                if (percent != shown) {
                    shown = percent
                    main.post { job.done = done; listener?.invoke(job) }
                }
            }, cancelled = { job.cancelled })
        }) { answer ->
            // Cancel may have come once the store had asked for the last time (#1022).
            if (job.cancelled && answer is InstallAnswer.Installed) return@work undo(job, answer.pack)
            running -= entry.id
            startNext()
            when (answer) {
                is InstallAnswer.Installed, is InstallAnswer.AlreadyThere -> if (!job.update && !job.cancelled) languages().setOn(entry.id, true)
                InstallAnswer.TooNew -> failed[entry.id] = R.string.language_packs_new_app
                is InstallAnswer.Waiting -> failed[entry.id] =
                    if (answer.decision == NetworkRule.Decision.WAIT_FOR_WIFI) R.string.language_packs_wifi else R.string.language_packs_offline
                is InstallAnswer.Failed -> if (answer.failure != PackFailure.CANCELLED) {
                    failed[entry.id] = text(answer.failure)
                    lacking[entry.id] = answer.missing
                }
                InstallAnswer.Off -> Unit
            }
        }
    }

    /** Takes [pack] off the phone again. Its [job] stays until that is done, so that nothing else begins with the language. */
    private fun undo(job: Job, pack: PackSource) = work({ store.undo(pack) }) { undone ->
        running -= job.entry.id
        if (!undone) failed[job.entry.id] = R.string.language_packs_not_removed
        startNext()
    }

    /** Stops the download of the language [id], or the compiling of its words after it; nothing of it is kept. */
    fun cancel(id: String) {
        running[id]?.cancelled = true
        tell()
    }

    /**
     * Removes the pack of the language [id]. A language that came with the app goes back to that
     * version; any other one leaves the keyboard, so false when it is the only one there.
     */
    fun remove(id: String): Boolean {
        if (id in running || id in going) return false
        if (id !in KeyboardLanguage.BUNDLED_IDS && !languages().setOn(id, false)) return false
        going += id
        failed -= id
        tell()
        work({ store.remove(id) }) { removed ->
            going -= id
            if (!removed) failed[id] = R.string.language_packs_not_removed
        }
        return true
    }

    /** The installed packs. */
    fun packs(): List<PackSource> = store.installed()

    private fun languages() = KeyboardLanguages(app, ::packs)

    private fun <T> work(task: () -> T, done: (T) -> Unit) = background.execute {
        val result = task()
        main.post {
            done(result)
            tell()
        }
    }

    private fun tell() {
        listener?.invoke(null)
    }

    @StringRes
    private fun text(failure: PackFailure): Int = when (failure) {
        PackFailure.NETWORK -> R.string.language_packs_network
        PackFailure.SERVER -> R.string.language_packs_server
        PackFailure.WRONG_FILE, PackFailure.BROKEN -> R.string.language_packs_broken
        PackFailure.STORAGE -> R.string.language_packs_space
        PackFailure.CANCELLED -> R.string.language_packs_cancelled
    }

    companion object {
        private const val PERCENT = 100

        /** The work of this process: a download goes on while the user is on another page. */
        @Volatile
        private var ofApp: LanguagePackWork? = null

        fun of(context: Context): LanguagePackWork = ofApp ?: LanguagePackWork(
            context.applicationContext, LanguagePacks.store(context), LanguagePacks.CATALOG_ADDRESS.isNotEmpty(),
        ).also { ofApp = it }
    }
}
