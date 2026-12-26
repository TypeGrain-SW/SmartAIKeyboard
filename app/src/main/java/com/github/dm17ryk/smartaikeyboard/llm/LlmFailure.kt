package com.github.dm17ryk.smartaikeyboard.llm

import org.json.JSONObject

/**
 * Why a model request ended without an answer (#775), as a value: the keyboard shows [english], and
 * Settings words [kind] in the phone's language (settings/ModelTexts.kt). [detail] is the engine's own
 * words (llama.cpp's last error), kept as they are; [english] is the whole sentence the keyboard shows.
 */
data class LlmFailure(val kind: Kind, val english: String, val detail: String = "") {
    enum class Kind(val code: String) {
        /** The model service could not be bound. */
        NOT_STARTED("not_started"),

        /** The service went away while a request was being sent. */
        STOPPED("stopped"),

        /** The model process went down with the request (a memory kill, a driver fault). */
        PROCESS_STOPPED("process_stopped"),

        /** This phone cannot run the engine at all (Android or the processor). */
        UNSUPPORTED("unsupported"),

        /** The model did not load; [detail] says why when the engine said it. */
        NOT_LOADED("not_loaded"),

        /** The run failed; [detail] says why when the engine said it. */
        FAILED("failed"),

        /** A reason this build does not know (an older saved notice): [english] is all there is. */
        OTHER("");

        companion object {
            fun of(code: String?): Kind = entries.firstOrNull { it != OTHER && it.code == code } ?: OTHER
        }
    }

    /** Saved with the registry's notice (#775). */
    fun toJson(): JSONObject = JSONObject().put(KEY_KIND, kind.code).put(KEY_DETAIL, detail).put(KEY_TEXT, english)

    companion object {
        private const val KEY_KIND = "kind"
        private const val KEY_DETAIL = "detail"
        private const val KEY_TEXT = "text"

        const val NOT_STARTED_TEXT = "The model service could not start."
        const val STOPPED_TEXT = "The model stopped. Try again."
        const val PROCESS_STOPPED_TEXT = "The model stopped (the phone may have run out of memory). Try again."
        const val UNSUPPORTED_TEXT = "This phone cannot run the on-device model (it needs Android 14 and a 64-bit ARM processor)."
        const val FAILED_TEXT = "The model failed."

        fun notStarted() = LlmFailure(Kind.NOT_STARTED, NOT_STARTED_TEXT)
        fun stopped() = LlmFailure(Kind.STOPPED, STOPPED_TEXT)
        fun processStopped() = LlmFailure(Kind.PROCESS_STOPPED, PROCESS_STOPPED_TEXT)
        fun unsupported() = LlmFailure(Kind.UNSUPPORTED, UNSUPPORTED_TEXT)

        /** The model did not load, with the engine's [detail] (may be empty). */
        fun notLoaded(detail: String) = LlmFailure(Kind.NOT_LOADED, "The model did not load. ${detail.trim()}".trim(), detail.trim())

        /** A run that failed, with the engine's [detail] (may be empty). */
        fun failed(detail: String) = LlmFailure(Kind.FAILED, detail.trim().ifEmpty { FAILED_TEXT }, detail.trim())

        /** A failure saved by [toJson]; null for none or a damaged one. */
        fun fromJson(o: JSONObject?): LlmFailure? {
            o ?: return null
            val text = o.optString(KEY_TEXT)
            val kind = Kind.of(o.optString(KEY_KIND))
            if (kind == Kind.OTHER && text.isEmpty()) return null
            return LlmFailure(kind, text, o.optString(KEY_DETAIL))
        }
    }
}
