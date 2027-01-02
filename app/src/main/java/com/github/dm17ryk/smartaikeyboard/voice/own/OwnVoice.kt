package com.github.dm17ryk.smartaikeyboard.voice.own

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogResult
import com.github.dm17ryk.smartaikeyboard.engine.pack.SpeechEntry
import com.github.dm17ryk.smartaikeyboard.llm.download.NetworkRule
import com.github.dm17ryk.smartaikeyboard.packs.CatalogAnswer
import com.github.dm17ryk.smartaikeyboard.packs.FileAnswer
import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
import com.github.dm17ryk.smartaikeyboard.packs.PackFailure
import com.github.dm17ryk.smartaikeyboard.packs.SpeechStore
import com.github.dm17ryk.smartaikeyboard.voice.SpeechLibrary
import com.github.dm17ryk.smartaikeyboard.voice.SpeechService
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Typegrain's own speech recognition in the app (#999): the one engine of this process, its models, and which
 * languages it listens to. The phone's own recognizer is used unless the user chose this one in the settings and the
 * language's model is on the phone.
 */
object OwnVoice {
    private val files = ModelFiles()
    private var engine: OwnSpeech? = null

    /** Hears the numbers of each listening; only the debug build's try (#998) sets one, before the engine is made. */
    internal var meter: RunMeter? = null

    private var models: SpeechModels? = null

    /** Deletes files while there is no engine that might read them. */
    private val background by lazy { Executors.newSingleThreadExecutor { Thread(it, "own-speech-files").apply { isDaemon = true } } }

    /** The models on this phone; the tests bring their own. */
    fun models(context: Context): SpeechModels = models ?: PhoneSpeechModels(
        root = folder(context),
        files = files,
        library = { (if (it.parts is OwnModel.Parts.Tiny) SpeechLibrary.light else SpeechLibrary.shared).unfit() },
        memory = phoneMemory(context),
        whenFree = { task -> engine?.free(task) ?: background.execute(task) },
        store = SpeechStore(folder(context), LanguagePacks.store(context)),
        online = LanguagePacks.CATALOG_ADDRESS.isNotEmpty(),
        // A downloaded model is used without a further switch, for its languages only; the settings change it back.
        installed = context.applicationContext.let { app -> { VoicePrefs(app).ownEngine = true } },
        emptied = context.applicationContext.let { app -> { VoicePrefs(app).ownEngine = false } },
    ).also { models = it }

    @VisibleForTesting
    fun use(models: SpeechModels?) {
        this.models = models
    }

    /** In the app's private folder that no backup takes, next to the language packs. */
    internal fun folder(context: Context) = File(context.applicationContext.noBackupFilesDir, ModelFiles.DIR)

    @Synchronized
    internal fun engine(context: Context): OwnSpeech =
        engine ?: ownSpeechOfThisPhone(context, files, meter).also { engine = it }

    /** What is wrong with the files of [model]; reads them, so off the main thread. */
    internal fun look(model: OwnModel) = files.look(model)

    /** Whether own recognition listens to [language]: chosen, and its model is here. */
    fun listensTo(context: Context, language: String): Boolean = modelFor(context, language) != null

    /** Whether own recognition listens to any language: chosen, and a model is here. */
    fun listens(context: Context): Boolean = models(context).let { models -> VoicePrefs(context).ownEngine && models.all.any(models::isReady) }

    internal fun modelFor(context: Context, language: String): OwnModel? {
        if (!VoicePrefs(context).ownEngine) return null
        return installed(context, language)?.files(folder(context))
    }

    private fun installed(context: Context, language: String): SpeechModel? {
        val models = models(context)
        return models.of(language).firstOrNull(models::isReady)
    }

    /** Whether own recognition could listen to [language] now, chosen or not (#1222). */
    fun canListenTo(context: Context, language: String): Boolean = installed(context, language) != null

    /**
     * The size of the model that the voice panel offers for [language]; null when one is here, none can run or be had,
     * or own recognition was not chosen. [always]: also when it was not, as the phone's recognizer does not answer (#1222).
     */
    fun offerFor(context: Context, language: String, always: Boolean = false): Long? {
        if (!always && !VoicePrefs(context).ownEngine) return null
        val models = models(context)
        val fit = models.of(language).filter { models.unfit(it) == null }
        return if (fit.all { models.state(it) is SpeechModels.State.Absent }) fit.firstNotNullOfOrNull(models::offer) else null
    }

    /** [phone]'s recognizers, with own recognition in front for the languages [modelFor] has a model for. */
    internal fun service(
        context: Context,
        phone: SpeechService,
        hints: (language: String) -> Hints,
        modelFor: (language: String) -> OwnModel? = { OwnVoice.modelFor(context, it) },
    ): SpeechService = OwnSpeechService(phone, modelFor, { models(context).all.flatMap { it.languages }.distinct() }) {
        OwnRecognition(engine(context), phoneMicrophone(context), modelFor) { hints(SpeechModel.code(it)) }
    }

    /** From the keyboard's onTrimMemory. */
    fun onTrimMemory(level: Int) = engine?.onTrimMemory(level) ?: Unit

    /** The model leaves the memory: the keyboard is gone, or another model was chosen. */
    fun release() = engine?.release() ?: Unit
}

/**
 * The models in [root], and those the signed catalogue offers (#997), downloaded one at a time. The files are
 * compared by size here; their checksums are read before each load ([ModelFiles.look]).
 */
internal class PhoneSpeechModels(
    private val root: File,
    private val files: ModelFiles,
    /** Why the library of a model cannot be had here; null when it can. */
    private val library: (OwnModel) -> SpeechLibrary.Outcome?,
    private val memory: () -> OwnSpeech.Memory,
    /** Runs a task off the main thread, once the engine has let go of its model and while it can load none. */
    private val whenFree: (() -> Unit) -> Unit,
    private val onMain: (() -> Unit) -> Unit = Handler(Looper.getMainLooper()).let { main -> { main.post(it) } },
    private val store: SpeechStore? = null,
    /** Whether there is a catalogue to ask. */
    private val online: Boolean = false,
    /** A model was downloaded and installed. */
    private val installed: () -> Unit = {},
    /** The last model was removed; one that is being updated is here. */
    private val emptied: () -> Unit = {},
    private val downloads: Executor = thread("speech-download"),
    private val lists: Executor = thread("speech-list"),
) : SpeechModels {
    private class Job(val total: Long, val isUpdate: Boolean) {
        var done = 0L

        @Volatile
        var cancelled = false

        /** Set once: by the thread that begins it, or by a Cancel that came before. */
        val taken = AtomicBoolean()
    }

    private val running = HashMap<String, Job>()
    private val failed = HashMap<String, SpeechModels.Problem>()

    /** The room that lacked for a download that [failed], in bytes. */
    private val lacking = HashMap<String, Long>()
    private val removing = mutableSetOf<SpeechModel>()
    private val notRemoved = mutableSetOf<SpeechModel>()
    private var offered: Map<String, SpeechEntry>? = null
    private var known: List<SpeechModel>? = null

    override var listener: (() -> Unit)? = null
    override var checking = false
        private set
    override var listProblem: SpeechModels.Problem? = null
        private set
    override val canCheck: Boolean get() = online && store != null

    private fun offers(): Map<String, SpeechEntry> = offered ?: store?.offers().orEmpty().associateBy { it.id }.also { offered = it }

    override val all: List<SpeechModel> get() = known ?: find().also { known = it }

    /** What an installed model was installed as comes first, then the files the app knows, then the catalogue. */
    private fun find(): List<SpeechModel> {
        val here = store?.installedIds().orEmpty()
        val ids = LinkedHashSet(SpeechModel.entries.map { it.id }) + (offers().keys + here).sorted()
        return ids.mapNotNull { id ->
            val own = SpeechModel.entries.firstOrNull { it.id == id }
            val model = store?.definition(id)?.let(SpeechModel::from)
                ?: own?.takeIf { files.isThere(it.files(root), asShipped = true) }
                ?: offers()[id]?.let(SpeechModel::from)
                ?: own
            // In one step: the engine may be looking at the files right now.
            model?.also { files.use(id, if (it === own) null else it.expected) }
        }
    }

    override fun unfit(model: SpeechModel): SpeechModels.Unfit? {
        val files = model.files(root)
        val without = library(files)
        return when {
            without == SpeechLibrary.Outcome.WRONG_PROCESSOR -> SpeechModels.Unfit.PROCESSOR
            without != null -> SpeechModels.Unfit.VERSION
            OwnSpeech.isTooSmall(memory(), files) -> SpeechModels.Unfit.MEMORY
            else -> null
        }
    }

    override fun state(model: SpeechModel): SpeechModels.State {
        val job = running[model.id]
        return when {
            model in removing -> SpeechModels.State.Removing
            job != null -> SpeechModels.State.Downloading(job.done, job.total, job.isUpdate)
            files.isThere(model.files(root)) -> SpeechModels.State.Installed(
                SpeechModels.Problem.NOT_REMOVED.takeIf { model in notRemoved } ?: failed[model.id], lacking[model.id] ?: 0,
            )
            else -> SpeechModels.State.Absent(failed[model.id], store?.partial(model.id) ?: 0, lacking[model.id] ?: 0)
        }
    }

    override fun offer(model: SpeechModel): Long? = offers()[model.id]?.size

    override fun update(model: SpeechModel): Long? {
        val entry = offers()[model.id] ?: return null
        val here = store?.definition(model.id) ?: return null
        return entry.size.takeIf { entry.version > here.version && unfit(SpeechModel.from(entry)) == null }
    }

    override fun check() {
        val store = store ?: return
        if (checking || !online) return
        checking = true
        listProblem = null
        tell()
        lists.execute {
            val answer = store.fetchCatalog()
            onMain {
                checking = false
                when (answer) {
                    is CatalogAnswer.Ok -> {
                        offered = answer.catalog.speech.associateBy { it.id }
                        known = null
                        store.keepPartials(offers().keys + running.keys)
                        // A list with no model for this app would leave the page as it was, and the tap without an answer.
                        if (offers().isEmpty()) listProblem = SpeechModels.Problem.UNAVAILABLE
                    }
                    is CatalogAnswer.Failed ->
                        listProblem = if (answer.failure == PackFailure.SERVER) SpeechModels.Problem.UNAVAILABLE else problem(answer.failure)
                    is CatalogAnswer.Refused ->
                        listProblem = if (answer.why is CatalogResult.TooNew) SpeechModels.Problem.NEW_APP else SpeechModels.Problem.LIST_REFUSED
                    CatalogAnswer.Off -> Unit
                }
                tell()
            }
        }
    }

    override fun download(model: SpeechModel) {
        val store = store ?: return
        val entry = offers()[model.id] ?: return
        val state = state(model)
        val isUpdate = state is SpeechModels.State.Installed && update(model) != null
        if (state !is SpeechModels.State.Absent && !isUpdate) return
        val job = Job(entry.size, isUpdate)
        running[model.id] = job
        failed -= model.id
        lacking -= model.id
        notRemoved -= model
        tell()
        downloads.execute {
            if (!job.taken.compareAndSet(false, true)) return@execute
            var shown = -1L
            val answer = if (job.cancelled) FileAnswer.Failed(PackFailure.CANCELLED) else store.install(
                entry,
                progress = { done ->
                    val percent = done * PERCENT / entry.size
                    if (percent != shown) {
                        shown = percent
                        onMain {
                            job.done = done
                            tell()
                        }
                    }
                },
                cancelled = { job.cancelled },
                whenFree = { change -> if (isUpdate) changeWhenFree(entry, change) else change() },
            )
            // The part of a stopped download goes, so that nothing stays that the user did not want.
            if (job.cancelled) store.deletePartial(entry.id)
            onMain { ended(model, job, answer) }
        }
    }

    /** Runs [change] once the engine has let go of the older version, whose files are not the ones to be looked for after it. Waits for it. */
    private fun changeWhenFree(entry: SpeechEntry, change: () -> Unit) {
        val done = CountDownLatch(1)
        whenFree {
            try {
                change()
                if (store?.definition(entry.id)?.version == entry.version) files.use(entry.id, SpeechModel.from(entry).expected)
            } finally {
                done.countDown()
            }
        }
        done.await()
    }

    private fun ended(model: SpeechModel, job: Job, answer: FileAnswer) {
        running -= model.id
        known = null
        when (answer) {
            // Cancel may have come once the store had asked for the last time.
            FileAnswer.Done -> if (!job.isUpdate) { if (job.cancelled) return remove(model) else installed() }
            is FileAnswer.Waiting -> if (!job.cancelled) {
                failed[model.id] = if (answer.decision == NetworkRule.Decision.WAIT_FOR_WIFI) SpeechModels.Problem.WIFI else SpeechModels.Problem.OFFLINE
            }
            is FileAnswer.Failed -> if (!job.cancelled) {
                failed[model.id] = problem(answer.failure)
                lacking[model.id] = answer.missing
            }
        }
        tell()
    }

    override fun cancel(model: SpeechModel) {
        val job = running[model.id] ?: return
        job.cancelled = true
        // One that waits for another download leaves the queue at once.
        if (!job.taken.compareAndSet(false, true)) return
        running -= model.id
        store?.deletePartial(model.id)
        tell()
    }

    override fun remove(model: SpeechModel) {
        if (model.id in running) return
        failed -= model.id
        lacking -= model.id
        store?.deletePartial(model.id)
        if (!File(root, model.id).exists()) return tell()
        if (!removing.add(model)) return
        notRemoved -= model
        tell()
        whenFree {
            val gone = File(root, model.id).deleteRecursively()
            onMain {
                removing -= model
                known = null
                if (!gone) notRemoved += model
                else if (all.none { model -> state(model).let { it is SpeechModels.State.Installed || it is SpeechModels.State.Downloading && it.isUpdate } }) emptied()
                tell()
            }
        }
    }

    private fun tell() {
        listener?.invoke()
    }

    private fun problem(failure: PackFailure) = when (failure) {
        PackFailure.NETWORK, PackFailure.CANCELLED -> SpeechModels.Problem.NETWORK
        PackFailure.SERVER -> SpeechModels.Problem.SERVER
        PackFailure.WRONG_FILE, PackFailure.BROKEN -> SpeechModels.Problem.BROKEN
        PackFailure.STORAGE -> SpeechModels.Problem.NO_SPACE
    }

    private companion object {
        const val PERCENT = 100

        fun thread(name: String): Executor = Executors.newSingleThreadExecutor { Thread(it, name).apply { isDaemon = true } }
    }
}
