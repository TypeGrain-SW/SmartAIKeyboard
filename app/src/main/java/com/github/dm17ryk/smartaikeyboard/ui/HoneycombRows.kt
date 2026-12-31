package com.github.dm17ryk.smartaikeyboard.ui

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Honeycomb
import kotlin.math.roundToInt

/**
 * Lays a page of keys out as a honeycomb (#482, see [Honeycomb]): tells each keycap of the rows that
 * interlock how it is staggered and how far its points reach, and moves its legend with it. The keys keep
 * their cells: only the keycaps draw past them, so the rows and the page must not clip them.
 */
internal object HoneycombRows {
    /**
     * [container]'s rows of keys, each key in a [GapFrame] whose padding is half the gap to the next key and
     * to the next row. The points close no more than [usualGapY] between the rows: a wider gap the user set
     * (#26) stays open.
     */
    fun lay(container: LinearLayout, usualGapY: Int) {
        val rows = (0 until container.childCount).mapNotNull { container.getChildAt(it) as? LinearLayout }
        val frames = rows.map { row -> (0 until row.childCount).map { row.getChildAt(it) } }
        val first = frames.firstOrNull()?.firstOrNull() ?: return
        val below = frames.getOrNull(1)?.firstOrNull() ?: return
        val gapX = first.paddingLeft + first.paddingRight
        val gapY = (first.paddingBottom + below.paddingTop).coerceAtMost(usualGapY)
        val plan = Honeycomb.plan(frames.map { Honeycomb.Row(it.size, alike(it)) }, gapX, gapY)
        container.clipChildren = false
        rows.forEachIndexed { j, row ->
            val locks = plan[j]
            row.clipChildren = false
            frames[j].forEachIndexed { i, frame -> (frame as? GapFrame)?.getChildAt(0)?.let { interlock(it, locks[i]) } }
        }
    }

    /** Whether the keys [frames] of a row are all alike: as wide as one another, sharing out the row. */
    private fun alike(frames: List<View>): Boolean {
        if (frames.isEmpty() || frames.any { it !is GapFrame }) return false
        val weights = frames.map { (it.layoutParams as? LinearLayout.LayoutParams)?.takeIf { lp -> lp.width == 0 }?.weight ?: 0f }
        return weights.first() > 0f && weights.all { it == weights.first() }
    }

    private fun interlock(key: View, lock: Honeycomb.Interlock) {
        val own = key.background as? KeycapDrawable
        if (own != null) {
            // A function key: its icon or text sits in the middle of what its padding leaves.
            own.interlock = lock
            followShift(key, own)
            return
        }
        // A letter: the keycap behind it, then its label (the corner symbol is laid on the face already).
        val cell = key as? ViewGroup ?: return
        val cap = cell.getChildAt(0)?.background as? KeycapDrawable ?: return
        cell.clipChildren = false
        cap.interlock = lock
        val label = cell.getChildAt(1) ?: return
        cap.onFaceShifted = { label.translationX = it }
    }

    /**
     * Moves a function key's legend onto its staggered face by its padding, as the key is laid out: taken
     * from one side and given to the other, so the legend keeps its full room. A side's padding may go below
     * zero: the legend then draws past the key's cell, as its face does (the rows do not clip).
     */
    private fun followShift(key: View, cap: KeycapDrawable) {
        val base = intArrayOf(key.paddingLeft, key.paddingTop, key.paddingRight, key.paddingBottom)
        val shift = FloatArray(2)
        key.addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            val bounds = cap.bounds
            val saved = android.graphics.Rect(bounds)
            bounds.set(0, 0, r - l, b - t) // a drawable gets its bounds only when drawn: measure for this size
            try { cap.interlockShift(shift) } finally { bounds.set(saved) }
            val dx = shift[0].roundToInt()
            val dy = shift[1].roundToInt()
            val pl = base[0] + dx
            val pr = base[2] - dx
            val pt = base[1] + dy
            val pb = base[3] - dy
            if (v.paddingLeft == pl && v.paddingTop == pt && v.paddingRight == pr && v.paddingBottom == pb) return@addOnLayoutChangeListener
            v.setPadding(pl, pt, pr, pb)
            // An icon is fitted into the padding only when its drawable or frame changes: set it again.
            (v as? ImageView)?.drawable?.let { d -> v.setImageDrawable(null); v.setImageDrawable(d) }
        }
    }
}
