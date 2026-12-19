package com.github.dm17ryk.smartaikeyboard.ui.lens

/** What lifting the finger off the lens does (#401); [id] is how the debug log names it. */
enum class LensOutcome(val id: String) {
    /** The key under the lens is typed. */
    TYPE("typed"),
    /** Lifted outside the keyboard: nothing is typed. */
    CANCEL_OUTSIDE("outside"),
    /** Lifted on the lens key after leaving it and coming back: nothing is typed. */
    CANCEL_HOME("home"),
}

/**
 * The cancel rules of one hold of the lens key (#401): lifting outside the keyboard ([keyboard]) cancels,
 * and so does lifting on the lens key ([lensKey], its cell) once the finger has left it and come back
 * ("home"). Anywhere else the key under the lens is typed. All in the keys' container's px.
 */
class LensGesture(private val lensKey: LensRect, private val keyboard: LensRect) {
    private var left = false

    /** Whether the finger is home: back on the lens key after it left it. */
    var home = false
        private set

    /** The finger is at [p]; returns [home]. */
    fun move(p: LensPoint): Boolean {
        val on = lensKey.contains(p)
        if (!on) left = true
        home = on && left
        return home
    }

    /** The finger was lifted at [p]: what that does. */
    fun release(p: LensPoint): LensOutcome {
        move(p)
        return when {
            !keyboard.contains(p) -> LensOutcome.CANCEL_OUTSIDE
            home -> LensOutcome.CANCEL_HOME
            else -> LensOutcome.TYPE
        }
    }
}

/**
 * One hold of the lens key (#401), without views: the lens's centre ([focus]) moves by [motion], stays over
 * the keys' [cells] (each a key with half the gaps around it) and picks the key under it ([selected], an
 * index of [cells]). It starts at [start]. While the finger is home ([LensGesture]) the lens stands still.
 */
class LensSession(
    private val cells: List<LensRect>,
    private val gesture: LensGesture,
    private val motion: LensMotion,
    start: LensPoint,
) {
    /** Where the lens's centre may go: over the keys. */
    private val bounds: LensRect? = cells.reduceOrNull { a, b -> a.union(b) }

    var focus: LensPoint = bounds?.clamp(start) ?: start
        private set

    /** The key under the lens's centre, an index of the cells; -1 when there are none. */
    var selected: Int = LensPick.at(cells, focus)
        private set

    /** How many times [selected] changed: the debug log counts them. */
    var changes: Int = 0
        private set

    /** Whether the finger is home: lifting it there cancels. */
    val home: Boolean get() = gesture.home

    /**
     * [dtMs] ms went by with the finger at [finger], [dx], [dy] px from where it went down. Returns whether
     * the key under the lens changed.
     */
    fun step(finger: LensPoint, dx: Float, dy: Float, dtMs: Long): Boolean {
        if (!gesture.move(finger)) {
            val moved = motion.next(focus, dx, dy, dtMs)
            focus = bounds?.clamp(moved) ?: moved
        }
        val now = LensPick.at(cells, focus)
        if (now == selected) return false
        selected = now
        changes++
        return true
    }

    /** The finger was lifted at [finger]: the key to type, or null with the reason it is not. */
    fun release(finger: LensPoint): Pair<LensOutcome, Int?> {
        val outcome = gesture.release(finger)
        return outcome to selected.takeIf { outcome == LensOutcome.TYPE && it >= 0 }
    }
}
