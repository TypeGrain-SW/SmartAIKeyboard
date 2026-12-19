package com.github.dm17ryk.smartaikeyboard.ui

import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable

/**
 * Tells the keycaps of a New Year skin (#535) what their snow needs from the views round them: where the top of
 * the key's highest legend is now, which the snow stays above, and which key it is, so every key's drift is its
 * own (as in the approved mockups: from the key's left edge and its row). Both are asked on every draw, so they
 * follow the legends as the face sinks and a label changes.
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
            cap.newYearLegendTop = if (cap.showsPicture) null else { { legendTop(v) } }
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
     * The top of the highest legend of the key drawn by [v], in [v]: a function key's own label or icon, the
     * space bar's words, or the label and corner hint drawn over a letter's keycap (its siblings). NaN for none.
     */
    private fun legendTop(v: View): Float {
        var top = Float.NaN
        fun take(t: Float) { if (!t.isNaN() && (top.isNaN() || t < top)) top = t }
        when (v) {
            is TextView, is ImageView -> take(inkTop(v))
            is ViewGroup -> for (i in 0 until v.childCount) {
                val c = v.getChildAt(i)
                take(c.top + c.translationY + inkTop(c))
            }
            else -> (v.parent as? ViewGroup)?.let { p ->
                for (i in 0 until p.childCount) {
                    val c = p.getChildAt(i)
                    if (c !== v) take(c.top + c.translationY - v.top - v.translationY + inkTop(c))
                }
            }
        }
        return top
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
