package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.TypedValue
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import kotlin.math.roundToInt

/** Position only the contents of the original views. Their layout, hit boxes and actions stay intact. */
internal object AnimalLabels {
    /** Physical top left even in RTL. Use the live drawable so Caps Lock and editor actions still update. */
    fun badge(view: View, cap: KeycapDrawable) {
        val face = RectF()
        view.addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            val w = r - l
            val h = b - t
            cap.restingFaceIn(w, h, face)
            val radius = AnimalPainter.badgeRadius(face.width(), face.height())
            val cx = face.left + radius * 1.22f
            val cy = face.top + radius * 1.22f
            val half = radius * if (v is ImageView) 0.76f else 0.87f
            val left = (cx - half).roundToInt()
            val top = (cy - half).roundToInt()
            val right = w - (cx + half).roundToInt()
            val bottom = h - (cy + half).roundToInt()
            if (v.paddingLeft == left && v.paddingRight == right && v.paddingTop == top && v.paddingBottom == bottom) {
                return@addOnLayoutChangeListener
            }
            v.setPadding(left, top, right, bottom)
            if (v is ImageView) v.drawable?.let { v.setImageDrawable(null); v.setImageDrawable(it) }
            if (v is TextView) {
                v.includeFontPadding = false
                v.letterSpacing = 0f
                v.setTextSize(TypedValue.COMPLEX_UNIT_PX, radius * 0.84f)
            }
        }
    }

    /** Measure the ink itself, including descenders and punctuation, inside the pink pad. */
    fun paw(label: TextView, cap: KeycapDrawable, requestedPx: Float) {
        val face = RectF()
        val ink = Rect()
        val paint = Paint(label.paint)
        label.setTextColor(-1)
        label.setSingleLine()
        label.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            cap.restingFaceIn(r - l, b - t, face)
            val size = AnimalPainter.pawSize(face.width(), face.height())
            val text = label.text.toString()
            paint.textSize = requestedPx
            paint.getTextBounds(text, 0, text.length, ink)
            val scale = minOf(1f, size * 0.53f / ink.width().coerceAtLeast(1), size * 0.36f / ink.height().coerceAtLeast(1))
            val px = requestedPx * scale
            if (label.textSize != px) label.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
            paint.textSize = px
            paint.getTextBounds(text, 0, text.length, ink)
            val center = face.top + AnimalPainter.padCenter(face.width(), face.height())
            val baseline = ((b - t) - paint.ascent() - paint.descent()) / 2
            label.translationY = center - baseline - ink.exactCenterY()
        }
    }
}
