package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.InsetDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * ABC (#462): back to the letters, the same key on every panel shown in place of the keys (clipboard,
 * emoji, tools, editing, Fix & style, Translate, Picture to art).
 *
 * - Its label is always one line: the key is as wide as the label needs, never narrower than [MIN_DP],
 *   and the label shrinks only when the bar is too short for it at a large font ([FittedButton]).
 * - It is a key of the keyboard: the keycap the keys are drawn with ([KeyboardStyle.keycap]), in the
 *   shape the user picked and the theme's function key colors, as 123 and Shift ([applyTheme]). On a
 *   picture theme's see-through glass it is the same glass, and a press darkens that face as on the keys.
 * - The label sits on the cap's face, whatever the shape: a rimmed cap's face inside its rim, a
 *   mechanical cap's top above its walls.
 *
 * Lay it out `WRAP_CONTENT` wide and as tall as its bar. Its id is [R.id.abc].
 */
@SuppressLint("ViewConstructor")
internal class AbcButton(context: Context, onTap: (View) -> Unit) : FittedButton(context) {

    /** The keycap behind the label, inside the bar's insets; null until [applyTheme]. */
    internal var cap: KeycapDrawable? = null
        private set

    private val face = RectF()

    init {
        id = R.id.abc
        text = context.getString(R.string.abc_label)
        contentDescription = context.getString(R.string.abc_desc)
        typeface = Typeface.DEFAULT_BOLD
        isAllCaps = false
        setSingleLine(true)
        maxLines = 1
        includeFontPadding = false
        gravity = Gravity.CENTER
        stateListAnimator = null
        minWidth = dp(MIN_DP.toFloat())
        minimumWidth = dp(MIN_DP.toFloat())
        minHeight = 0
        minimumHeight = 0
        fullPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LABEL_SP, resources.displayMetrics)
        background = null // the keycap comes with the theme
        isFocusable = false
        setOnClickListener(onTap)
    }

    /**
     * Draws the key as the keyboard draws its function keys (123, Shift) in [theme], with the keycaps of
     * [keys]: the style the keys are drawn with (its shape, corner, height, mechanical body and metal).
     */
    fun applyTheme(theme: KeyboardTheme, keys: KeyboardStyle = KeyboardStyle(theme = theme)) {
        setTextColor(theme.function.legend)
        val cap = keys.copy(theme = theme).keycap(theme.function, resources.displayMetrics.density)
        cap.wearSeed = text.hashCode()
        this.cap = cap
        background = InsetDrawable(cap, dp(INSET_H_DP), dp(INSET_V_DP), dp(INSET_H_DP), dp(INSET_V_DP))
        requestLayout() // the label's room follows the cap's face (onMeasure)
    }

    /** Puts the label on the cap's face at the bar's height, then measures as a [FittedButton]. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        placeLabel(MeasureSpec.getSize(heightMeasureSpec))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * The padding that keeps the label on the cap's resting face when the key is [height] px tall: inside
     * the bar's insets and the face's edges, [LABEL_PAD_DP] from its sides. Without a cap yet, or without
     * a height, the insets alone.
     */
    private fun placeLabel(height: Int) {
        val c = cap
        val capH = height - 2 * dp(INSET_V_DP)
        if (c == null || capH <= 0) {
            setPaddingIfChanged(dp(INSET_H_DP + LABEL_PAD_DP), dp(INSET_V_DP), dp(INSET_H_DP + LABEL_PAD_DP), dp(INSET_V_DP))
            return
        }
        // A cap wider than tall, as ABC is: the face's insets from its edges do not depend on its width.
        val capW = capH * PROBE_ASPECT
        val saved = android.graphics.Rect(c.bounds)
        c.bounds.set(0, 0, capW, capH)
        c.restingFace(face, keepToCurve = false)
        c.bounds.set(saved)
        val side = dp(LABEL_PAD_DP)
        setPaddingIfChanged(
            dp(INSET_H_DP) + ceil(face.left).toInt() + side,
            dp(INSET_V_DP) + ceil(face.top).toInt(),
            dp(INSET_H_DP) + ceil(capW - face.right).toInt() + side,
            dp(INSET_V_DP) + ceil(capH - face.bottom).toInt(),
        )
    }

    private fun setPaddingIfChanged(left: Int, top: Int, right: Int, bottom: Int) {
        if (left != paddingLeft || top != paddingTop || right != paddingRight || bottom != paddingBottom) {
            setPadding(left, top, right, bottom)
        }
    }

    private fun dp(v: Float) = (resources.displayMetrics.density * v).roundToInt()

    companion object {
        /** As wide as the panels' ABC was before (#462): a 48dp cap and its insets. */
        const val MIN_DP = 56
        private const val LABEL_SP = 15f
        /** Between the cap and the bar's edges. */
        private const val INSET_H_DP = 4f
        private const val INSET_V_DP = 5f
        /** Between the label and the face's sides. */
        private const val LABEL_PAD_DP = 8f
        /** The cap measured for the label's room: this many times as wide as tall, as ABC is about. */
        private const val PROBE_ASPECT = 2
    }
}
