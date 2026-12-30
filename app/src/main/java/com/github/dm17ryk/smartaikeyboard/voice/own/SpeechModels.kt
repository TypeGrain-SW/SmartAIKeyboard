package com.github.dm17ryk.smartaikeyboard.voice.own

import java.io.File
import java.util.Locale

/** The speech models of Typegrain, as the settings show them (#999): the owner's choice on #53. */
enum class SpeechModel(
    /** Its folder and its name in [ModelFiles]. */
    internal val id: String,
    val languages: List<String>,
    /** The memory a phone is sold with, in GB, that [OwnModel.phoneMb] stands for: what Android reports is always a little less. */
    val phoneGb: Int,
) {
    /** GigaAM v4: a text after each pause, with punctuation. */
    RUSSIAN_ENGLISH(ModelFiles.GIGAAM, listOf("ru", "en"), phoneGb = 4),

    /** Zipformer2: the words while they are spoken; "beta", as it makes many more mistakes. */
    HEBREW(ModelFiles.HEBREW, listOf("he"), phoneGb = 3),
    ;

    /** What its files take. */
    val bytes: Long get() = ModelFiles.KNOWN.getValue(id).sumOf { it.size }

    /** Its files, in a folder of their own in [root]. */
    internal fun files(root: File): OwnModel = File(root, id).let { if (this == HEBREW) OwnModel.hebrew(it) else OwnModel.gigaAm(it) }

    companion object {
        /** The model of a keyboard language or a tag ("ru", "ru-RU"); null when there is none. */
        fun of(language: String): SpeechModel? = code(language).let { code -> entries.firstOrNull { code in it.languages } }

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
    /** Why [model] can never run here; null when it can. */
    fun unfit(model: SpeechModel): Unfit?

    fun state(model: SpeechModel): State

    /** What there is to download for [model], in bytes; null while no catalogue has it, and then nothing offers it. */
    fun offer(model: SpeechModel): Long?

    fun download(model: SpeechModel)
    fun cancel(model: SpeechModel)
    fun remove(model: SpeechModel)

    /** Told when a [state] or an [offer] is another one. */
    var listener: (() -> Unit)?

    enum class Unfit {
        /** The library is for 64-bit ARM processors only. */
        PROCESSOR,
        MEMORY,
    }

    enum class Problem { NETWORK, NO_SPACE, BROKEN, NOT_REMOVED }

    sealed interface State {
        /** Not on this phone; [problem]: what went wrong with the last download. */
        data class Absent(val problem: Problem? = null) : State
        data class Downloading(val done: Long, val total: Long) : State

        /** On this phone; [problem]: it could not be removed. */
        data class Installed(val problem: Problem? = null) : State
        data object Removing : State
    }
}

/** [model] can be used, or can be had. */
fun SpeechModels.isWithinReach(model: SpeechModel): Boolean =
    unfit(model) == null && (state(model) !is SpeechModels.State.Absent || offer(model) != null)