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
 * ([focused], an index of [cells], each a key with half the gaps around it; none while the finger is off
 * [keys], so coming back is a new focus and a new hold). Once a hold opens the extra characters
 * ([openExtras]) the finger picks among them instead ([extraFocused]: -1 between and outside them); one
 * already under the finger when they open is picked only once the finger has left it, so lifting in place
 * never types one. Lifting outside [keys] cancels. All in the keys' container's px.
 */
class LensSession(private val cells: List<LensRect>, private val keys: LensRect, start: LensPoint) {
    var finger: LensPoint = start
        private set

    /** The key in focus, an index of the cells; -1 when there are none or the finger is off the keys. */
    var focused: Int = keyAt(start)
        private set

    /** The extra character under the finger as they opened, not picked until the finger leaves it; else -1. */
    private var notYet = -1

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

    /**
     * Whether the lens shows that lifting here cancels (dimmed, nothing outlined). With the extra characters
     * open they decide, wherever they are drawn (also below the key rows): only a finger away from them, none
     * in focus, cancels that way. Otherwise, a finger off the keys.
     */
    val cancelling: Boolean get() = extras?.let { extraFocused < 0 && !it.box.contains(finger) } ?: outside

    /** The finger moved to [p]: what changed. */
    fun move(p: LensPoint): LensChange {
        finger = p
        val grid = extras
        if (grid != null) {
            val under = grid.at(p)
            if (under != notYet) notYet = -1
            val now = if (under == notYet) -1 else under
            if (now == extraFocused) return LensChange.NONE
            extraFocused = now
            changes++
            return LensChange.EXTRA
        }
        val now = keyAt(p)
        if (now == focused) return LensChange.NONE
        focused = now
        changes++
        return LensChange.KEY
    }

    /** A hold opened the focused key's extra characters, laid out as [grid]: none in focus yet. */
    fun openExtras(grid: LensExtrasGrid) {
        extras = grid
        notYet = grid.at(finger)
        extraFocused = -1
    }

    /** The key under [p] (the nearest one in a gap), or -1 off the keys. */
    private fun keyAt(p: LensPoint): Int = if (keys.contains(p)) LensPick.at(cells, p) else -1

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
