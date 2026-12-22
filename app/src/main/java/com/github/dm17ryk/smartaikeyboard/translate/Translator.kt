package com.github.dm17ryk.smartaikeyboard.translate

/**
 * One translation engine of the Translate panel (#149): ML Kit's language packs ([MlKitTranslator]) or
 * the on-device AI model ([LlmTranslator]). Callbacks arrive on the main thread; a cancelled run calls
 * nothing more.
 */
interface Translator {
    /** One run's progress. Every run that is not cancelled ends with exactly one of onDone or onError. */
    interface Listener {
        /** A short note on what is happening ("Loading the model…"). */
        fun onStatus(text: String) {}
        /** The answer so far, for engines that write it piece by piece. */
        fun onPiece(answer: String) {}
        /** The whole answer, and [note]: which engine wrote it (the status line shows it next to the answer). */
        fun onDone(answer: String, note: String)
        fun onError(message: String)
    }

    /**
     * Translates [text] into [to]. [from] is the text's language, or null when it is unknown: only the
     * AI model can work without it.
     */
    fun translate(from: String?, to: String, text: String, listener: Listener)

    /** Stops the running translation; its listener hears nothing more. */
    fun cancel()

    /** Frees what the engine holds. */
    fun close()
}

/** The engine on the on-device AI model ([LlmTranslator]): its answers can be reported (#676). */
interface AiTranslator : Translator {
    /** Whether the model is downloaded and checked. */
    fun ready(): Boolean

    /** The keyboard hid: on a hot phone the model is unloaded now. */
    fun keyboardHidden()
}
