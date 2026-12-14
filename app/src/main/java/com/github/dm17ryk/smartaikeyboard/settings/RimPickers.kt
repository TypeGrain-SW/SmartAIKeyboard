package com.github.dm17ryk.smartaikeyboard.settings

import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.Metal
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimColor
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimFinish

/**
 * Rim color and Rim finish for the round keys (#435), on Keys & look under the shape's sliders and
 * shown only while Typewriter or Antique is chosen. Each choice is a small card with a key drawn in it,
 * in the current theme, shape, corner and height, so the strips are a live preview; the chosen card
 * is outlined, as on the shape and font cards.
 */
internal class RimPickers(private val host: SettingsHost) {
    private val ctx = host.activity
    private val colors = strip()
    private val finishes = strip()

    val view: View = ctx.column {
        addView(ctx.subheading(ctx.getString(R.string.rim_color_heading)))
        addView(colors)
        addView(ctx.subheading(ctx.getString(R.string.rim_finish_heading)))
        addView(finishes)
        addView(ctx.note(ctx.getString(R.string.rim_note)))
    }

    /** The look the cards were drawn in. */
    private var drawn: KeyboardStyle? = null

    /** The keys drawn in the cards: a slider only reshapes them, without new cards (#434). */
    private val keys = mutableListOf<KeycapDrawable>()

    init {
        onStyle(host.style)
    }

    fun onStyle(s: KeyboardStyle) {
        view.visibility = if (s.shape.rimmed) View.VISIBLE else View.GONE
        if (!s.shape.rimmed) return
        val d = drawn
        if (d != null && s.theme == d.theme && s.shape == d.shape && s.mechanical == d.mechanical &&
            s.rimColor == d.rimColor && s.rimFinish == d.rimFinish
        ) {
            // Corner rounding or 3D height moved: every tick of the slider reshapes the same keys.
            if (s.cornerRatio != d.cornerRatio || s.depthDp != d.depthDp) keys.forEach { it.setShapeSize(s.cornerRatio, s.depthDp) }
            drawn = s
            return
        }
        drawn = s
        keys.clear()
        fill(colors.getChildAt(0) as LinearLayout, RimColor.entries.map { c ->
            Choice(ctx.getString(c.label), c.metal ?: s.theme.metal, s.rimFinish, c == s.rimColor) {
                host.update(host.style.copy(rimColor = c))
            }
        }, s)
        fill(finishes.getChildAt(0) as LinearLayout, RimFinish.entries.map { f ->
            Choice(ctx.getString(f.label), s.metal, f, f == s.rimFinish) { host.update(host.style.copy(rimFinish = f)) }
        }, s)
    }

    private class Choice(val label: String, val metal: Metal, val finish: RimFinish, val chosen: Boolean, val pick: () -> Unit)

    private fun strip() = HorizontalScrollView(ctx).apply {
        isHorizontalScrollBarEnabled = false
        addView(LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL })
    }

    private fun fill(row: LinearLayout, choices: List<Choice>, s: KeyboardStyle) {
        row.removeAllViews()
        choices.forEachIndexed { i, c ->
            row.addView(card(c, s, i), LinearLayout.LayoutParams(ctx.dp(CARD_DP), WRAP_CONTENT).apply { marginEnd = ctx.dp(8) })
        }
    }

    /** A key in [c]'s metal and finish on the theme's deck, then the choice's name. */
    private fun card(c: Choice, s: KeyboardStyle, index: Int): View {
        val t = s.theme
        val density = ctx.resources.displayMetrics.density
        val key = TextView(ctx).apply {
            text = "A"
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(t.letter.legend)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            background = KeycapDrawable(
                t.letter, s.shape, t.dark, density, KeyboardStyle.releaseMs(s.springPct), t.morph, s.mechanical, c.metal,
                cornerRatio = s.cornerRatio, depthDp = s.depthDp, finish = c.finish,
            ).also { it.wearSeed = index; keys += it }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val deck = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER
            setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8))
            setBackgroundColor(t.deck)
            addView(key, LinearLayout.LayoutParams(ctx.dp(KEY_DP), ctx.dp(KEY_DP)))
        }
        return ctx.column {
            setPadding(ctx.dp(4), ctx.dp(4), ctx.dp(4), ctx.dp(4))
            background = ctx.outline(if (c.chosen) t.accent.top else OUTLINE, if (c.chosen) 2 else 1)
            addView(deck, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, WRAP_CONTENT))
            addView(TextView(ctx).apply {
                text = c.label
                gravity = Gravity.CENTER
                maxLines = 2
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, ctx.dp(4), 0, ctx.dp(2))
            })
            contentDescription = c.label
            isSelected = c.chosen
            setOnClickListener { c.pick() }
        }
    }

    private companion object {
        const val CARD_DP = 84
        const val KEY_DP = 48
    }
}
