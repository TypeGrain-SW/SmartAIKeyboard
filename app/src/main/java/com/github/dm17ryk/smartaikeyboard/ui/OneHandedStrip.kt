package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.OneHanded
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import kotlin.math.roundToInt

/**
 * The free strip next to the keyboard in one-handed mode (#30), with two buttons: move the keyboard
 * to the other side, and back to the full width. It sits on the keyboard's own background and keeps
 * its buttons above the navigation bar, like the keys.
 */
class OneHandedStrip(context: Context) : LinearLayout(context) {

    var onSwap: () -> Unit = {}
    var onFullWidth: () -> Unit = {}
    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    private val swap = button(R.drawable.ic_onehand_swap, context.getString(R.string.onehand_swap_desc)) { onSwap() }
    private val full = button(R.drawable.ic_onehand_full, context.getString(R.string.onehand_full_desc)) { onFullWidth() }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        visibility = GONE
        addView(swap, LayoutParams(dp(BUTTON_DP), dp(BUTTON_DP)))
        addView(full, LayoutParams(dp(BUTTON_DP), dp(BUTTON_DP)).apply { topMargin = dp(GAP_DP) })
        // The keys make room for the navigation bar the same way (see LlmKeyboardService).
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            v.setPadding(0, 0, 0, NavBarRoom.under(v, nav.bottom))
            insets
        }
    }

    fun applyTheme(theme: KeyboardTheme) {
        val text = theme.stripText
        val tile = (text and 0x00FFFFFF) or 0x1A000000
        for (b in listOf(swap, full)) {
            b.imageTintList = ColorStateList.valueOf(text)
            b.background = InsetDrawable(
                GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(tile)
                },
                dp(4),
            )
        }
    }

    /**
     * Puts [body] (the toolbar and the keys) and this strip side by side in [row] as [split] says, or
     * gives [body] the row and hides the strip when one-handed mode is off. A row wider than the keys
     * may be (#264) keeps them in its middle. One-handed, the keys keep to their edge and this strip
     * to them; a row wider than both (#268) keeps the rest past the strip, on the side away from the
     * keys. That spare room is the row's own background, the keyboard's, and a touch there is the
     * row's, which types nothing.
     */
    fun place(row: LinearLayout, body: View, split: OneHanded.Split) {
        (parent as? ViewGroup)?.takeIf { it !== row }?.removeView(this)
        if (split.stripPx <= 0) {
            visibility = GONE
            body.layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = split.sparePx / 2
                rightMargin = split.sparePx - split.sparePx / 2
            }
            return
        }
        // Weights, not pixels: the shares follow the row's real width after padding. The spare room is
        // the strip's margin on its far side, taken off the row before the weights share the rest.
        body.layoutParams = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, split.keysPx.toFloat())
        val lp = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, split.stripPx.toFloat()).apply {
            if (split.stripFirst) leftMargin = split.sparePx else rightMargin = split.sparePx
        }
        // Moved only when it is not already on the wanted side; otherwise only its share changes.
        val onWantedSide = parent === row && row.indexOfChild(this) == (if (split.stripFirst) 0 else row.childCount - 1)
        if (onWantedSide) {
            layoutParams = lp
        } else {
            if (parent === row) row.removeView(this)
            row.addView(this, if (split.stripFirst) 0 else row.childCount, lp)
        }
        visibility = VISIBLE
        // The arrow points to the edge the keys move to: this strip's own side.
        swap.scaleX = if (split.stripFirst) 1f else -1f
        ViewCompat.requestApplyInsets(this)
    }

    private fun button(icon: Int, label: String, action: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        contentDescription = label
        scaleType = ImageView.ScaleType.CENTER
        isFocusable = false
        setOnClickListener { feedback(it); action() }
    }

    private fun dp(v: Int) = (resources.displayMetrics.density * v).roundToInt()

    private companion object {
        /** Fits the narrowest strip ([OneHanded.MIN_STRIP_DP]). */
        const val BUTTON_DP = OneHanded.MIN_STRIP_DP
        const val GAP_DP = 12
    }
}
