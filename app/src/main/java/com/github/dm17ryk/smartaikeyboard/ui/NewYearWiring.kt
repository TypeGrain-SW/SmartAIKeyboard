package com.github.dm17ryk.smartaikeyboard.ui

import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.NewYearLegends

/**
 * Tells the keycaps of a New Year skin (#535) what their snow needs from the views round them: where the key's
 * legends are now, the label the snow stays above and the corner hint it stays clear of, and which key it is,
 * so every key's drift is its own (as in the approved mockups: from the key's left edge and its row). Both are
 * asked on every draw, so they follow the legends as the face sinks and a label changes. A key that shows a
 * picture has its function as a badge over the keys: the keys are drawn again as its face sinks, so the badge
 * sinks with it.
 */
internal object NewYearWiring {
    /**
     * Wires every keycap of a New Year skin in the rows of [keys]. The snow heaps up over a key's top edge, past
     * its cell, into the gap above it (and into the page's padding over the top row): nothing between a key and
     * the page clips it, and the page does not clip to its padding.
     */
    fun wire(keys: ViewGroup) {
        keys.clipChildren = false
        keys.clipToPadding = false
        for (i in 0 until keys.childCount) wireIn(keys.getChildAt(i), keys)
    }

    private fun wireIn(v: View, keys: ViewGroup) {
        val cap = v.background as? KeycapDrawable
        if (cap?.newYearRole != null) {
            cap.newYearSeed = { seedOf(v, keys) }
            // A key with a picture shows no legend of its own: its snow takes its usual depth.
            cap.newYearLegends = if (cap.showsPicture) null else { out -> legends(v, out) }
            if (cap.showsPicture && cap.onFaceMoved == null) cap.onFaceMoved = { keys.invalidate() }
            var parent = v.parent
            while (parent is ViewGroup && parent !== keys) {
                parent.clipChildren = false
                parent = parent.parent
            }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) wireIn(v.getChildAt(i), keys)
    }

    /** The key's left edge in [keys] times 31 plus its row (the [LinearLayout] children of [keys], from 0). */
    private fun seedOf(v: View, keys: ViewGroup): Int {
        var x = 0f
        var at: View = v
        while (true) {
            x += at.left + at.translationX
            val parent = at.parent as? View ?: return 0
            if (parent === keys) break
            at = parent
        }
        var row = 0
        for (i in 0 until keys.childCount) {
            val c = keys.getChildAt(i)
            if (c === at) break
            if (c is LinearLayout) row++
        }
        return x.toInt() * 31 + row
    }

    /**
     * Where the legends of the key drawn by [v] are, in [v], written to [out]: a function key's own label or
     * icon, the space bar's words, or the label drawn over a letter's keycap (a sibling), its top; and the
     * letter's corner hint (the sibling laid at the top of the cell), its box.
     */
    private fun legends(v: View, out: NewYearLegends) {
        when (v) {
            is TextView, is ImageView -> out.takeTop(inkTop(v))
            is ViewGroup -> for (i in 0 until v.childCount) {
                val c = v.getChildAt(i)
                out.takeTop(c.top + c.translationY + inkTop(c))
            }
            else -> (v.parent as? ViewGroup)?.let { p ->
                val dx = -v.left - v.translationX
                val dy = -v.top - v.translationY
                for (i in 0 until p.childCount) {
                    val c = p.getChildAt(i)
                    if (c === v) continue
                    val top = c.top + c.translationY + dy + inkTop(c)
                    if (isCorner(c)) out.takeHint(c.left + c.translationX + dx, top, c.right + c.translationX + dx)
                    else out.takeTop(top)
                }
            }
        }
    }

    /** Whether [c] is a letter's corner hint: laid at the top of the key's cell, not over all of it. */
    private fun isCorner(c: View): Boolean {
        val lp = c.layoutParams as? FrameLayout.LayoutParams ?: return false
        return lp.height != ViewGroup.LayoutParams.MATCH_PARENT && lp.gravity and Gravity.VERTICAL_GRAVITY_MASK == Gravity.TOP
    }

    private val textBounds = Rect()
    private val iconBox = RectF()

    /** The top of what [c] shows, in [c] (without its translation); NaN when it shows nothing. */
    private fun inkTop(c: View): Float {
        if (c.visibility != View.VISIBLE) return Float.NaN
        return when (c) {
            is TextView -> {
                val text = c.text?.toString().orEmpty()
                if (text.isBlank() || Color.alpha(c.currentTextColor) == 0 || c.layout == null) return Float.NaN
                c.paint.getTextBounds(text, 0, text.length, textBounds)
                (c.baseline + textBounds.top).toFloat()
            }
            is ImageView -> {
                val d = c.drawable ?: return Float.NaN
                if (c.imageAlpha == 0) return Float.NaN
                if (d.intrinsicWidth > 0 && d.intrinsicHeight > 0) iconBox.set(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
                else iconBox.set(d.bounds)
                c.imageMatrix.mapRect(iconBox)
                c.paddingTop + iconBox.top
            }
            else -> Float.NaN
        }
    }
}
