package com.github.dm17ryk.smartaikeyboard.voice.own

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import com.github.dm17ryk.smartaikeyboard.voice.SpeechLibrary
import com.github.dm17ryk.smartaikeyboard.voice.SpeechService
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import java.io.File
import java.util.concurrent.Executors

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

    internal fun modelFor(context: Context, language: String): OwnModel? {
        if (!VoicePrefs(context).ownEngine) return null
        return installed(context, language)?.files(folder(context))
    }

    private fun installed(context: Context, language: String): SpeechModel? {
        val models = models(context)
        return SpeechModel.of(language).firstOrNull { models.unfit(it) == null && models.state(it) is SpeechModels.State.Installed }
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
        val fit = SpeechModel.of(language).filter { models.unfit(it) == null }
        return if (fit.all { models.state(it) is SpeechModels.State.Absent }) fit.firstNotNullOfOrNull(models::offer) else null
    }

    /** [phone]'s recognizers, with own recognition in front for the languages [modelFor] has a model for. */
    internal fun service(
        context: Context,
        phone: SpeechService,
        hints: (language: String) -> Hints,
        modelFor: (language: String) -> OwnModel? = { OwnVoice.modelFor(context, it) },
    ): SpeechService = OwnSpeechService(phone, modelFor) {
        OwnRecognition(engine(context), phoneMicrophone(context), modelFor) { hints(SpeechModel.code(it)) }
    }

    /** From the keyboard's onTrimMemory. */
    fun onTrimMemory(level: Int) = engine?.onTrimMemory(level) ?: Unit

    /** The model leaves the memory: the keyboard is gone, or another model was chosen. */
    fun release() = engine?.release() ?: Unit
}

/**
 * The models in [root]. Nothing can be downloaded yet: the download and its catalogue are #997, and until then
 * [offer] is always null and the settings show no button. The files are compared by size here; their checksums are
 * read before each load ([ModelFiles.look]).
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
) : SpeechModels {
    private val removing = mutableSetOf<SpeechModel>()
    private val notRemoved = mutableSetOf<SpeechModel>()

    override var listener: (() -> Unit)? = null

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

    override fun state(model: SpeechModel): SpeechModels.State = when {
        model in removing -> SpeechModels.State.Removing
        files.isThere(model.files(root)) -> SpeechModels.State.Installed(SpeechModels.Problem.NOT_REMOVED.takeIf { model in notRemoved })
        else -> SpeechModels.State.Absent()
    }

    override fun offer(model: SpeechModel): Long? = null
    override fun download(model: SpeechModel) = Unit
    override fun cancel(model: SpeechModel) = Unit

    override fun remove(model: SpeechModel) {
        if (!removing.add(model)) return
        notRemoved -= model
        listener?.invoke()
        whenFree {
            val gone = File(root, model.id).deleteRecursively()
            onMain {
                removing -= model
                if (!gone) notRemoved += model
                listener?.invoke()
            }
        }
    }
}