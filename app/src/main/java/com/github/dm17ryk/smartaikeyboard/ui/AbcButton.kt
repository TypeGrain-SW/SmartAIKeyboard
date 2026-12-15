package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.InsetDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import kotlin.math.roundToInt

/**
 * ABC (#462): back to the letters, the same key on every panel shown in place of the keys (clipboard,
 * emoji, tools, editing, Fix & style, Translate, Picture to art).
 *
 * - Its label is always one line: the key is as wide as the label needs, never narrower than [MIN_DP],
 *   and the label shrinks only when the bar is too short for it at a large font ([FittedButton]).
 * - It looks like a key: the keyboard's own keycap ([KeycapDrawable]) in the theme's function key
 *   colors, as 123 and Shift are drawn ([applyTheme]). On a picture theme's see-through glass it is the
 *   same glass, and a press darkens that face as on the keys, without turning it solid.
 *
 * Lay it out `WRAP_CONTENT` wide and as tall as its bar. Its id is [R.id.abc].
 */
@SuppressLint("ViewConstructor")
internal class AbcButton(context: Context, onTap: (View) -> Unit) : FittedButton(context) {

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
        placeLabel()
        isFocusable = false
        setOnClickListener(onTap)
    }

    /** The label sits on the cap's resting face: inside the insets and the face's edge, above its side. */
    private fun placeLabel() {
        val side = dp(INSET_H_DP + SHAPE.insetDp + LABEL_PAD_DP)
        setPadding(side, dp(INSET_V_DP + SHAPE.insetDp / 2f), side, dp(INSET_V_DP + SHAPE.depthDp + SHADOW_DP))
    }

    /** Draws the key as the keyboard draws its function keys (123, Shift) in [theme]. */
    fun applyTheme(theme: KeyboardTheme) {
        setTextColor(theme.function.legend)
        val cap = KeycapDrawable(
            theme.function, SHAPE, theme.dark, resources.displayMetrics.density,
            KeyboardStyle.releaseMs(SPRING_PCT), morph = theme.morph,
        )
        background = InsetDrawable(cap, dp(INSET_H_DP), dp(INSET_V_DP), dp(INSET_H_DP), dp(INSET_V_DP))
        placeLabel() // a background with insets replaces the padding with them
    }

    private fun dp(v: Float) = (resources.displayMetrics.density * v).roundToInt()

    companion object {
        /** As wide as the panels' ABC was before (#462): a 48dp cap and its insets. */
        const val MIN_DP = 56
        private const val LABEL_SP = 15f
        /** Between the cap and the bar's edges, and between the label and the face's sides. */
        private const val INSET_H_DP = 4f
        private const val INSET_V_DP = 5f
        private const val LABEL_PAD_DP = 8f
        /** The shadow [KeycapDrawable] draws under a key with a side. */
        private const val SHADOW_DP = 1.5f
        /**
         * The keyboard's own keycap shape and spring when nothing else is set ([KeyboardStyle]'s defaults):
         * the panels know the theme, not the shape the user picked.
         */
        private val SHAPE: KeyShape = KeyboardStyle().shape
        private val SPRING_PCT = KeyboardStyle().springPct
    }
}
