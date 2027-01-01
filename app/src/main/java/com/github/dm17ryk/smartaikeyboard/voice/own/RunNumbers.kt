package com.github.dm17ryk.smartaikeyboard.voice.own

/**
 * What one time of listening took (#998), for a try on a phone: numbers and the reason of its end only, never a
 * text, nor how long a text was.
 */
internal data class RunNumbers(
    val model: String,
    /** "ended", "silence", "cancel", or the [Refusal]. */
    val end: String,
    /** Reading the files' checksums, and loading the model; null when it was loaded already. */
    val checkMs: Long?,
    val loadMs: Long?,
    /** The sound heard, and the time its recognition took. */
    val soundMs: Long,
    val workMs: Long,
    /** The longest wait of all for one block of sound: about what the longest piece took. */
    val longestMs: Long,
    /** From the user's stop to the last text; null when there was no stop. */
    val lastTextMs: Long?,
    /** The app's memory in MB: before the model was loaded (null when it was already), and at the end. */
    val memoryBeforeMb: Long?,
    val memoryAfterMb: Long,
    /** "live", "pause", or "slow": live text was too much for the phone, and it went on after pauses. */
    val way: String = "pause",
) {
    /** The time a second of sound took. */
    val perSecond: Double? get() = if (soundMs > 0) workMs.toDouble() / soundMs else null
}

/** Hears the [RunNumbers], on the worker's thread. */
internal interface RunMeter {
    /** The app's memory now, in MB. */
    fun memoryMb(): Long

    fun now(): Long

    fun ran(numbers: RunNumbers)

    /** The model was let go; [memoryMb] is what the app takes without it. */
    fun unloaded(memoryMb: Long)
}
