package com.github.dm17ryk.smartaikeyboard.llm

import org.json.JSONObject

/**
 * Why a model cannot be added, downloaded or run (#327), as a value and not as a sentence (#775): a
 * Settings page words it in the phone's language when it shows it (settings/ModelTexts.kt), and a
 * download keeps it with its numbers ([toJson]), so it is worded again in the language of the day it is
 * shown. [toString] is for logs and tests.
 */
sealed interface ModelProblem {
    /** A file of [size] bytes and [ModelLimits.SPARE_BYTES] more do not fit in the [free] bytes there. */
    data class NoSpace(val size: Long, val free: Long) : ModelProblem

    /** The default model's download (#127): [size] bytes and some to spare do not fit in [free]. */
    data class NoSpaceForDefault(val size: Long, val free: Long) : ModelProblem

    /** A file of [size] bytes is more than this phone's [memory] can hold with everything else. */
    data class TooBig(val size: Long, val memory: Long) : ModelProblem

    /** A catalogue model with no chat template: a base model the keyboard cannot talk to. */
    data object NotChat : ModelProblem

    /** A file whose chat template the keyboard cannot write: it would answer with nonsense. */
    data object NoTemplate : ModelProblem

    /** The same file is listed already. */
    data object Already : ModelProblem

    /** The file could not be copied or moved into the models folder. */
    data object CopyFailed : ModelProblem

    /** The copy was stopped so that [ModelLimits.SPARE_BYTES] stay free on the phone. */
    data object NoRoom : ModelProblem

    /** The picked file could not be read at all. */
    data object Unreadable : ModelProblem

    /** Android does not let the keyboard read the picked file (any more): it is to be picked again. */
    data object NoAccess : ModelProblem

    /** Not a GGUF file. */
    data object NotGguf : ModelProblem

    /** A GGUF file that ends early or holds numbers no real model has. */
    data object Damaged : ModelProblem

    /** A GGUF file of a [version] the keyboard cannot read (only 2 and 3). */
    data class OldGguf(val version: Int) : ModelProblem

    /** A GGUF file that does not name its architecture. */
    data object NoArchitecture : ModelProblem

    /** The system's download of the default model failed, with DownloadManager's [code]. */
    data class DownloadFailed(val code: Int) : ModelProblem

    /** Saved with a download (#775): its kind and its numbers. */
    fun toJson(): JSONObject = when (this) {
        is NoSpace -> JSONObject().put(KIND, "no_space").put(SIZE, size).put(FREE, free)
        is NoSpaceForDefault -> JSONObject().put(KIND, "no_space_default").put(SIZE, size).put(FREE, free)
        is TooBig -> JSONObject().put(KIND, "too_big").put(SIZE, size).put(MEMORY, memory)
        is OldGguf -> JSONObject().put(KIND, "old_gguf").put(VERSION, version)
        is DownloadFailed -> JSONObject().put(KIND, "download_failed").put(CODE, code)
        else -> JSONObject().put(KIND, SIMPLE.entries.first { it.value == this }.key)
    }

    companion object {
        private const val KIND = "kind"
        private const val SIZE = "size"
        private const val FREE = "free"
        private const val MEMORY = "memory"
        private const val VERSION = "version"
        private const val CODE = "code"

        private val SIMPLE: Map<String, ModelProblem> = mapOf(
            "not_chat" to NotChat, "no_template" to NoTemplate, "already" to Already, "copy_failed" to CopyFailed,
            "no_room" to NoRoom, "unreadable" to Unreadable, "no_access" to NoAccess, "not_gguf" to NotGguf, "damaged" to Damaged,
            "no_architecture" to NoArchitecture,
        )

        /** A problem saved by [toJson]; null for one this build does not know, or a damaged one. */
        fun fromJson(o: JSONObject?): ModelProblem? {
            o ?: return null
            return when (val kind = o.optString(KIND)) {
                "no_space" -> NoSpace(o.optLong(SIZE), o.optLong(FREE))
                "no_space_default" -> NoSpaceForDefault(o.optLong(SIZE), o.optLong(FREE))
                "too_big" -> TooBig(o.optLong(SIZE), o.optLong(MEMORY))
                "old_gguf" -> OldGguf(o.optInt(VERSION))
                "download_failed" -> DownloadFailed(o.optInt(CODE))
                else -> SIMPLE[kind]
            }
        }
    }
}

/** A GGUF file the keyboard does not take, and why ([problem]). */
class GgufException(val problem: ModelProblem) : java.io.IOException(problem.toString())
