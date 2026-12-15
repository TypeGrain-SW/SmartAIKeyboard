package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.util.StateSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

/**
 * ABC (#462): back to the letters, the same key on every panel shown in place of the keys (clipboard,
 * emoji, tools, editing, Fix & style, Translate, Picture to art).
 *
 * - Its label is always one line: the key is as wide as the label needs, never narrower than [MIN_DP],
 *   and the label shrinks only when the bar is too short for it at a large font ([FittedButton]).
 * - It looks like a key: a keycap in the theme's function key colors, its side under its face
 *   ([applyTheme]), darker while pressed.
 *
 * Lay it out `WRAP_CONTENT` wide and as tall as its bar.
 */
@SuppressLint("ViewConstructor")
internal class AbcButton(context: Context, onTap: (View) -> Unit) : FittedButton(context) {

    init {
        text = LABEL
        contentDescription = DESCRIPTION
        typeface = Typeface.DEFAULT_BOLD
        isAllCaps = false
        setSingleLine(true)
        maxLines = 1
        includeFontPadding = false
        gravity = Gravity.CENTER
        stateListAnimator = null
        minWidth = dp(MIN_DP)
        minimumWidth = dp(MIN_DP)
        minHeight = 0
        minimumHeight = 0
        fullPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LABEL_SP, resources.displayMetrics)
        background = null // the keycap comes with the theme
        placeLabel()
        isFocusable = false
        setOnClickListener(onTap)
    }

    /** The label sits on the cap's face: inside its insets, above its side. */
    private fun placeLabel() =
        setPadding(dp(INSET_H_DP + LABEL_PAD_DP), dp(INSET_V_DP), dp(INSET_H_DP + LABEL_PAD_DP), dp(INSET_V_DP + SIDE_DP))

    /** Draws the key in [theme]'s function key colors, as Shift and 123 are drawn. */
    fun applyTheme(theme: KeyboardTheme) {
        val palette = theme.function
        setTextColor(palette.legend)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), cap(palette, palette.rimmedFace(PRESSED_DARKEN)))
            addState(StateSet.WILD_CARD, cap(palette, palette.top))
        }
        placeLabel() // a background with insets replaces the padding with them
    }

    /** The keycap: its side, and its face [face] on top, [SIDE_DP] shorter, inset into the bar. */
    private fun cap(palette: KeyPalette, face: Int): Drawable {
        val radius = dp(CORNER_DP).toFloat()
        val side = GradientDrawable().apply { cornerRadius = radius; setColor(palette.side) }
        val top = GradientDrawable().apply { cornerRadius = radius; setColor(face) }
        val layers = LayerDrawable(arrayOf(side, top)).apply { setLayerInset(1, 0, 0, 0, dp(SIDE_DP)) }
        return InsetDrawable(layers, dp(INSET_H_DP), dp(INSET_V_DP), dp(INSET_H_DP), dp(INSET_V_DP))
    }

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    companion object {
        const val LABEL = "ABC"
        const val DESCRIPTION = "Back to letters"
        /** As wide as the panels' ABC was before (#462): a 48dp cap and its insets. */
        const val MIN_DP = 56
        private const val LABEL_SP = 15f
        /** Between the cap and the bar's edges, and between the label and the cap's sides. */
        private const val INSET_H_DP = 4
        private const val INSET_V_DP = 5
        private const val LABEL_PAD_DP = 10
        /** The cap's side, under its face. */
        private const val SIDE_DP = 2
        private const val CORNER_DP = 8
        /** A pressed cap's face, this share of the way toward its side's color. */
        private const val PRESSED_DARKEN = 0.5f
    }
}
