package com.github.dm17ryk.smartaikeyboard.voice.own

import com.github.dm17ryk.smartaikeyboard.engine.pack.SpeechEntry
import java.io.File
import java.util.Locale

/**
 * A speech model of Typegrain, as the settings show it (#999). The app knows the owner's choice on #53 and #1198
 * ([SpeechModel.entries]); a signed catalogue can describe more, and needs no new app for them (#997). Of two models
 * for one language the earlier one is used when both are here: who downloaded the larger one wants it.
 */
class SpeechModel internal constructor(
    /** Its folder and its name in [ModelFiles]. */
    internal val id: String,
    private val engine: SpeechEntry.Engine,
    val languages: List<String>,
    /** The files the library reads, each with its size and SHA-256. */
    internal val expected: List<ModelFiles.Expected>,
    private val memoryMb: Int,
    private val phoneMb: Int,
    private val sparing: Boolean = false,
    /** From the catalogue; the models of the app have texts of their own. */
    val name: String = id,
    val author: String = "",
    val license: String = "",
    private val label: String = id,
) {
    /** What its files take. */
    val bytes: Long get() = expected.sumOf { it.size }

    /** The memory a phone is sold with, in GB, that [phoneMb] stands for: what Android reports is always a little less. */
    val phoneGb: Int get() = (phoneMb * 8 + 7 * 1024 - 1) / (7 * 1024)

    /** Its files, in a folder of their own in [root]. */
    internal fun files(root: File): OwnModel = File(root, id).let { dir ->
        when (engine) {
            SpeechEntry.Engine.NEMO_TRANSDUCER -> OwnModel.gigaAm(dir, name = id, memoryMb = memoryMb, phoneMb = phoneMb)
            SpeechEntry.Engine.TINYASR -> OwnModel.tiny(
                id, dir, expected.first { it.name.endsWith(".tzf") }.name, memoryMb, isSparing = sparing, phoneMb = phoneMb,
            )
        }
    }

    override fun equals(other: Any?): Boolean = other is SpeechModel && other.id == id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = label

    companion object {
        /** GigaAM v4: a text after each pause, with punctuation. */
        val RUSSIAN_ENGLISH = own(
            "RUSSIAN_ENGLISH", ModelFiles.GIGAAM, SpeechEntry.Engine.NEMO_TRANSDUCER, listOf("ru", "en"),
            OwnModel.GIGAAM_MEMORY_MB, OwnModel.GIGAAM_PHONE_MB,
        )

        /** TinyASR (#1198): a fifth of the memory and a sixth of the size, and 5.3 instead of 3.3 % wrong words in Russian. Its Ukrainian was not measured, so it is not offered (#1001). */
        val RUSSIAN_ENGLISH_LIGHT = own(
            "RUSSIAN_ENGLISH_LIGHT", ModelFiles.TINY, SpeechEntry.Engine.TINYASR, listOf("ru", "en"),
            OwnModel.TINY_MEMORY_MB, OwnModel.TINY_PHONE_MB,
        )

        /** TinyASR as well; "beta", as it makes many more mistakes in Hebrew. */
        val HEBREW = own(
            "HEBREW", ModelFiles.TINY_HEBREW, SpeechEntry.Engine.TINYASR, listOf("he"),
            OwnModel.TINY_HEBREW_MEMORY_MB, OwnModel.TINY_PHONE_MB, sparing = true,
        )

        /** The models the app knows without a catalogue. */
        val entries: List<SpeechModel> = listOf(RUSSIAN_ENGLISH, RUSSIAN_ENGLISH_LIGHT, HEBREW)

        private fun own(
            label: String, id: String, engine: SpeechEntry.Engine, languages: List<String>, memoryMb: Int, phoneMb: Int,
            sparing: Boolean = false,
        ) = SpeechModel(id, engine, languages, ModelFiles.KNOWN.getValue(id), memoryMb, phoneMb, sparing, label = label)

        /** The model a catalogue entry describes. */
        internal fun from(entry: SpeechEntry) = SpeechModel(
            entry.id, entry.engine, entry.languages,
            entry.files.filterKeys { it != SpeechEntry.LICENSE_FILE }.map { (name, file) -> ModelFiles.Expected(name, file.bytes, file.sha256) },
            entry.memoryMb, entry.phoneMb, entry.sparing, entry.name, entry.author, entry.license,
        )

        /** Those of [entries] for a keyboard language or a tag ("ru", "ru-RU"), the one to be used first. */
        fun of(language: String): List<SpeechModel> = code(language).let { code -> entries.filter { code in it.languages } }

        /** The language of a tag as the keyboard names it. */
        internal fun code(tag: String): String = when (val code = Locale.forLanguageTag(tag).language) {
            "iw" -> "he" // the old code, which Android still gives
            else -> code
        }
    }
}

/**
 * The speech models on this phone, for the settings and the voice panel (#999): [PhoneSpeechModels], or a fake in
 * the tests. On the main thread.
 */
interface SpeechModels {
    /** All models there are to show, in the order they are used. */
    val all: List<SpeechModel> get() = SpeechModel.entries

    /** Why [model] can never run here; null when it can. */
    fun unfit(model: SpeechModel): Unfit?

    fun state(model: SpeechModel): State

    /** What there is to download for [model], in bytes; null while no catalogue has it, and then nothing offers it. */
    fun offer(model: SpeechModel): Long?

    /** What a newer version of the installed [model] takes to download, in bytes; null without one that can run here. */
    fun update(model: SpeechModel): Long? = null

    /** Downloads [model], or its [update]. */
    fun download(model: SpeechModel)
    fun cancel(model: SpeechModel)

    /** Deletes the model, or what is here of a download that did not end. */
    fun remove(model: SpeechModel)

    /** Whether there is a catalogue to ask with [check]. */
    val canCheck: Boolean get() = false
    val checking: Boolean get() = false

    /** Why the list of [check] did not come. */
    val listProblem: Problem? get() = null

    /** Asks for the catalogue's list of models. */
    fun check() = Unit

    /** Told when a [state], an [offer] or the list is another one. */
    var listener: (() -> Unit)?

    enum class Unfit {
        /** The libraries are for 64-bit ARM processors only. */
        PROCESSOR,

        /** This build has no library for it, or one that does not load: nothing the phone is to blame for. */
        VERSION,
        MEMORY,
    }

    enum class Problem { NETWORK, SERVER, NO_SPACE, BROKEN, WIFI, OFFLINE, NEW_APP, LIST_REFUSED, UNAVAILABLE, NOT_REMOVED }

    sealed interface State {
        /**
         * Not on this phone; [problem]: what went wrong with the last download; [partial]: so many bytes of it are here;
         * [missing]: so many bytes of room lacked, 0 when that is not known.
         */
        data class Absent(val problem: Problem? = null, val partial: Long = 0, val missing: Long = 0) : State

        /** [isUpdate]: the version before it is here, and goes on working. */
        data class Downloading(val done: Long, val total: Long, val isUpdate: Boolean = false) : State

        /** On this phone; [problem]: it could not be removed, or what went wrong with its update; [missing]: as in [Absent]. */
        data class Installed(val problem: Problem? = null, val missing: Long = 0) : State
        data object Removing : State
    }
}

/** The models of a keyboard language or a tag, the one to be used first. */
fun SpeechModels.of(language: String): List<SpeechModel> = SpeechModel.code(language).let { code -> all.filter { code in it.languages } }
/** [model] is on this phone and can be used, also while a newer version comes. */
internal fun SpeechModels.isReady(model: SpeechModel): Boolean =
    unfit(model) == null && state(model).let { it is SpeechModels.State.Installed || it is SpeechModels.State.Downloading && it.isUpdate }

/** [model] can be used, or can be had. */
fun SpeechModels.isWithinReach(model: SpeechModel): Boolean =
    unfit(model) == null && (state(model) !is SpeechModels.State.Absent || offer(model) != null)