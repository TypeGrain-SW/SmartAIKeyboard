package com.github.dm17ryk.smartaikeyboard.ui.lens

/** What lifting the finger in lens mode does (#401); [id] is how the debug log names it. */
enum class LensOutcome(val id: String) {
    /** The key in focus is typed, as its tap. */
    TYPE("typed"),
    /** The extra character in focus is typed. */
    EXTRA("extra"),
    /** Lifted off the keys: nothing is typed. */
    CANCEL_OUTSIDE("outside"),
    /** Lifted with the extra characters open but none in focus: nothing is typed. */
    CANCEL_EXTRAS("no_extra"),
}

/** What a move of the finger changed (#401). */
enum class LensChange { NONE, KEY, EXTRA }

/**
 * One touch in lens mode (#401), without views: the focus is the key under the finger, one to one
 * ([focused], an index of [cells], each a key with half the gaps around it). Once a hold opens the extra
 * characters ([openExtras]) the finger picks among them instead ([extraFocused]: -1 between and outside
 * them). Lifting outside [keys] cancels. All in the keys' container's px.
 */
class LensSession(private val cells: List<LensRect>, private val keys: LensRect, start: LensPoint) {
    var finger: LensPoint = start
        private set

    /** The key in focus, an index of the cells; -1 when there are none. */
    var focused: Int = LensPick.at(cells, start)
        private set

    /** The extra characters open, or null. */
    var extras: LensExtrasGrid? = null
        private set

    /** The extra character in focus, an index of [extras]' cells; -1 for none. */
    var extraFocused: Int = -1
        private set

    /** How many times the focus moved: the debug log counts them. */
    var changes: Int = 0
        private set

    /** Whether the finger is off the keys, where lifting cancels. */
    val outside: Boolean get() = !keys.contains(finger)

    /** The finger moved to [p]: what changed. */
    fun move(p: LensPoint): LensChange {
        finger = p
        val grid = extras
        if (grid != null) {
            val now = grid.at(p)
            if (now == extraFocused) return LensChange.NONE
            extraFocused = now
            changes++
            return LensChange.EXTRA
        }
        val now = LensPick.at(cells, p)
        if (now == focused) return LensChange.NONE
        focused = now
        changes++
        return LensChange.KEY
    }

    /** A hold opened the focused key's extra characters, laid out as [grid]. */
    fun openExtras(grid: LensExtrasGrid) {
        extras = grid
        extraFocused = grid.at(finger)
    }

    /** The finger was lifted at [p]: what that does, and the key or extra character it types (else null). */
    fun release(p: LensPoint): Pair<LensOutcome, Int?> {
        move(p)
        return when {
            // With the extra characters open they decide, wherever they are drawn: one in focus, or a cancel.
            extras != null && extraFocused >= 0 -> LensOutcome.EXTRA to extraFocused
            extras != null -> LensOutcome.CANCEL_EXTRAS to null
            outside -> LensOutcome.CANCEL_OUTSIDE to null
            focused < 0 -> LensOutcome.CANCEL_OUTSIDE to null
            else -> LensOutcome.TYPE to focused
        }
    }
}
