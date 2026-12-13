package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import kotlin.math.abs

/**
 * One hold on Space, starting where the finger was when the hold timer fired. [lines]: the field has
 * lines to move between; in a field of one line the slide moves by character only, as before #402.
 */
internal class SpaceCursor(
    private var anchorX: Float,
    private var anchorY: Float,
    characterPx: Int,
    linePx: Int,
    private val lines: Boolean = true,
) {
    private val characterPx = characterPx.coerceAtLeast(1)

    /** Never shorter than a character step: a very short row can't make lines faster than letters. */
    private val linePx = linePx.coerceAtLeast(this.characterPx)

    var spaceOnRelease = true
        private set

    /**
     * Choose the dominant axis in screen pixels before applying either threshold. Keep the
     * remainder on that axis only. A long sideways slide can't accumulate a line of drift,
     * and a turn can start moving on the other axis without lifting the finger.
     */
    inline fun move(x: Float, y: Float, onStep: (SpecialKey) -> Unit) {
        val dx = x - anchorX
        val dy = y - anchorY
        val vertical = lines && abs(dy) > abs(dx)
        val steps = (if (vertical) dy / linePx else dx / characterPx).toInt()
        if (steps == 0) return
        val key = if (vertical) {
            anchorY += steps * linePx
            anchorX = x
            if (steps < 0) SpecialKey.CURSOR_UP else SpecialKey.CURSOR_DOWN
        } else {
            anchorX += steps * characterPx
            anchorY = y
            if (steps < 0) SpecialKey.CURSOR_LEFT else SpecialKey.CURSOR_RIGHT
        }
        spaceOnRelease = false
        repeat(abs(steps)) { onStep(key) }
    }
}
