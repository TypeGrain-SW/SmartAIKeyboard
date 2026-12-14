package com.github.dm17ryk.smartaikeyboard.ui

/**
 * One slide from Delete (#38, #406): what the finger at a point selects to delete. Pure, so it can be
 * tested without a View; the caller tells whether the point is above the keys.
 * - Left: from [wordStartPx] of travel on, one more word back per [wordStepPx].
 * - Up: one more sentence back per [rowPx] (a key row) of travel. From the first row on the vertical
 *   axis takes over and the horizontal one is not counted; back down below one row, the words count again.
 * - Back on Delete (less than [wordStartPx] left, less than a row up), or above the keys: nothing, so
 *   the release deletes nothing. The keys area counts as "up"; only above the keys cancels.
 */
internal class DeleteSlide(
    private val downX: Float,
    private val downY: Float,
    private val wordStartPx: Int,
    wordStepPx: Int,
    rowPx: Int,
) {
    /** What is selected: [count] of [unit] (a word or a sentence) back from the cursor; [NONE] for nothing. */
    data class Pick(val unit: DeleteUnit, val count: Int) {
        companion object {
            val NONE = Pick(DeleteUnit.WORD, 0)
        }
    }

    private val wordStepPx = wordStepPx.coerceAtLeast(1)
    private val rowPx = rowPx.coerceAtLeast(1)

    /** What the finger at [x], [y] (screen pixels) selects; [aboveKeys]: the point is above the keys. */
    fun at(x: Float, y: Float, aboveKeys: Boolean): Pick {
        if (aboveKeys) return Pick.NONE
        val rows = ((downY - y) / rowPx).toInt()
        if (rows >= 1) return Pick(DeleteUnit.SENTENCE, rows)
        val pulled = downX - x
        if (pulled < wordStartPx) return Pick.NONE
        return Pick(DeleteUnit.WORD, 1 + ((pulled - wordStartPx) / wordStepPx).toInt())
    }
}
