package com.github.dm17ryk.smartaikeyboard.voice.own

import java.io.File
import java.util.Locale

/**
 * The speech models of Typegrain, as the settings show them (#999): the owner's choice on #53 and #1198. Of two models
 * for one language the earlier one is used when both are here: who downloaded the larger one wants it.
 */
enum class SpeechModel(
    /** Its folder and its name in [ModelFiles]. */
    internal val id: String,
    val languages: List<String>,
    /** The memory a phone is sold with, in GB, that [OwnModel.phoneMb] stands for: what Android reports is always a little less. */
    val phoneGb: Int,
) {
    /** GigaAM v4: a text after each pause, with punctuation. */
    RUSSIAN_ENGLISH(ModelFiles.GIGAAM, listOf("ru", "en"), phoneGb = 4),

    /** TinyASR (#1198): a fifth of the memory and a sixth of the size, and 5.3 instead of 3.3 % wrong words in Russian. Its Ukrainian was not measured, so it is not offered (#1001). */
    RUSSIAN_ENGLISH_LIGHT(ModelFiles.TINY, listOf("ru", "en"), phoneGb = 2),

    /** TinyASR as well; "beta", as it makes many more mistakes in Hebrew. */
    HEBREW(ModelFiles.TINY_HEBREW, listOf("he"), phoneGb = 2),
    ;

    /** What its files take. */
    val bytes: Long get() = ModelFiles.KNOWN.getValue(id).sumOf { it.size }

    /** Its files, in a folder of their own in [root]. */
    internal fun files(root: File): OwnModel = File(root, id).let {
        when (this) {
            RUSSIAN_ENGLISH -> OwnModel.gigaAm(it)
            RUSSIAN_ENGLISH_LIGHT -> OwnModel.tiny(it)
            HEBREW -> OwnModel.tinyHebrew(it)
        }
    }

    companion object {
        /** The models of a keyboard language or a tag ("ru", "ru-RU"), the one to be used first; empty when there is none. */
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
        /** The libraries are for 64-bit ARM processors only. */
        PROCESSOR,

        /** This build has no library for it, or one that does not load: nothing the phone is to blame for. */
        VERSION,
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