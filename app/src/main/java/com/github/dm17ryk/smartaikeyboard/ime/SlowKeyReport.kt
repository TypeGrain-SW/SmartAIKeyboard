package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber

/**
 * The fields of the debug log's `slow_key` event (#292): numbers and names only, never text.
 *
 * - Always: `k` (the key) and `ms` (the whole time the key took), as before.
 * - `wait`: ms from the finger's release to the key being handled, for a letter tapped; a busy main
 *   thread shows here, before the key ran.
 * - With the key timed ([KeyTiming], debug mode): ms per step, `ic_read`, `commit`, `session`,
 *   `suggest`, `draw`, `log` and `rest`; `ic_reads` and `ic_writes`, the number of editor calls; `ic_max`, ms of the
 *   slowest one.
 * - On the first slow key of a field or a show ([DeviceState]): `thermal`, `powerSave`, `importance`
 *   and `foreground`, to tell a throttled phone from a slow step.
 */
object SlowKeyReport {

    /** The phone's state when typing turned slow. */
    data class DeviceState(
        /** The thermal status as `ThermalPolicy.name` gives it; null before Android 10. */
        val thermal: String?,
        /** Battery saver on; null when unknown. */
        val powerSave: Boolean?,
        /** The keyboard process's importance (ActivityManager.RunningAppProcessInfo); null when unknown. */
        val importance: Int?,
    )

    /** RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE: this or lower is a process in the foreground. */
    const val FOREGROUND_IMPORTANCE = 125

    private const val NANOS_PER_MS = 1_000_000L

    /**
     * The event's fields: the key [k] took [ms]; [waitMs] before it was handled; [timing] when it was
     * timed step by step; [device] on the first slow key of a field or a show. [keyClass]: the class of
     * a key hidden as a star (#45, [DumpScrubber.KEY_CLASS_FIELD]), or null.
     */
    fun fields(
        k: String?,
        ms: Long,
        waitMs: Long?,
        timing: KeyTiming?,
        device: DeviceState?,
        keyClass: String? = null,
    ): List<Pair<String, Any?>> {
        val out = mutableListOf<Pair<String, Any?>>()
        if (k != null) out.add("k" to k) // none for a key typed into a panel: its text is not written
        if (keyClass != null) out.add(DumpScrubber.KEY_CLASS_FIELD to keyClass)
        out.add("ms" to ms)
        if (waitMs != null) out.add("wait" to waitMs.coerceAtLeast(0L))
        if (timing != null) {
            KeyTiming.Phase.entries.forEach { out.add(it.field to millis(timing.nanos(it))) }
            out.add("ic_reads" to timing.editorReads)
            out.add("ic_writes" to timing.editorWrites)
            out.add("ic_max" to millis(timing.slowestEditorCall))
        }
        if (device != null) {
            out.add("thermal" to device.thermal)
            out.add("powerSave" to device.powerSave)
            out.add("importance" to device.importance)
            out.add("foreground" to device.importance?.let { it <= FOREGROUND_IMPORTANCE })
        }
        return out
    }

    /** Nanoseconds as whole milliseconds, rounded. */
    fun millis(nanos: Long): Long = (nanos + NANOS_PER_MS / 2) / NANOS_PER_MS
}
