package com.github.dm17ryk.smartaikeyboard.voice.own

import java.util.Locale

/** What the Debug page's row and the debug log say of own speech recognition: numbers and reasons, never a text. */
internal object OwnSpeechReport {
    const val TITLE = "Our own recognition (test)"
    const val NOTE = "Voice typing with Typegrain's own models, on this phone only, for the languages chosen here. " +
        "The other languages keep the phone's recognizer. The models are copied by tools/own_speech/push_models.ps1."
    const val OFF = "Off: the phone's own recognizer listens."
    const val LOOKING = "Reading the model's files…"

    fun text(files: ModelFiles.Found, refusal: Refusal?, last: RunNumbers?, unloadedMb: Long?): String = buildList {
        add(
            when {
                files.missing.isNotEmpty() -> "Files missing: ${files.missing.joinToString()}"
                files.wrong.isNotEmpty() -> "Files that are not right: ${files.wrong.joinToString()}"
                else -> "Files: all there and right"
            },
        )
        val why = refusal ?: files.refusal
        add(if (why == null) "It can run on this phone" else "It cannot run: ${reason(why)}")
        if (last != null) add(run(last))
        if (unloadedMb != null) add("The model was let go since; the app takes $unloadedMb MB now")
    }.joinToString("\n")

    private fun run(n: RunNumbers): String = buildList {
        add("Last time (${n.model}): ${n.end}")
        add(if (n.loadMs == null) "was loaded already" else "loaded in ${n.loadMs} ms, files read in ${n.checkMs ?: 0} ms")
        add(ways.getValue(n.way))
        add("${seconds(n.soundMs)} s of sound")
        n.perSecond?.let { add("${String.format(Locale.ROOT, "%.2f", it)} s of work per second") }
        add("longest wait ${n.longestMs} ms")
        n.lastTextMs?.let { add("last text $it ms after Stop") }
        add("memory ${n.memoryBeforeMb?.let { "$it MB before, " }.orEmpty()}${n.memoryAfterMb} MB after")
    }.joinToString("; ")

    private val ways = mapOf(
        "live" to "live text", "pause" to "text after a pause", "slow" to "too slow for live text, so text after a pause",
    )

    private fun seconds(ms: Long) = String.format(Locale.ROOT, "%.1f", ms / 1000.0)

    fun reason(why: Refusal): String = when (why) {
        Refusal.NO_LIBRARY -> "the speech library is not in this app or not for this processor (arm64 only)"
        Refusal.SMALL_PHONE -> "this phone has too little memory for the model"
        Refusal.NO_MEMORY_NOW -> "too little memory is free now"
        Refusal.NO_MODEL -> "files of the model are missing"
        Refusal.WRONG_FILES -> "files of the model are not the right ones"
        Refusal.BROKEN -> "the model did not load, or stopped working"
        Refusal.TOO_SLOW -> "the phone is too slow for it"
    }

    fun fields(n: RunNumbers): List<Pair<String, Any?>> = listOf(
        "what" to "own_run", "model" to n.model, "end" to n.end, "check_ms" to n.checkMs, "load_ms" to n.loadMs,
        "sound_ms" to n.soundMs, "work_ms" to n.workMs, "longest_ms" to n.longestMs, "last_text_ms" to n.lastTextMs,
        "memory_before_mb" to n.memoryBeforeMb, "memory_after_mb" to n.memoryAfterMb, "way" to n.way,
    )
}
