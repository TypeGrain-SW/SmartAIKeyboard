package com.github.dm17ryk.smartaikeyboard.settings

import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.letters.StyledLegendView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendTypefaces
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle

/**
 * Key letters (#487), on Keys & look under the legend settings: one card per [LetterStyle], each with a
 * Latin, a Cyrillic and a Hebrew letter drawn in it on keycaps of the current theme and shape, as on the
 * font cards; the chosen card is outlined. The keyboard above the page shows the choice live.
 */
internal class LetterStylePicker(private val host: SettingsHost) {
    private val ctx = host.activity
    private val grid = ctx.column()

    val view: View = ctx.column {
        addView(grid)
        addView(ctx.note(ctx.getString(R.string.letters_note)))
    }

    /** The look the cards were drawn in. */
    private var drawn: KeyboardStyle? = null

    init {
        onStyle(host.style)
    }

    fun onStyle(style: KeyboardStyle) {
        // The keycaps as the keyboard draws them: a worn skin's own (#623).
        val s = style.keysDrawn()
        val d = drawn
        if (d != null && s.theme == d.theme && s.shape == d.shape && s.mechanical == d.mechanical && s.cornerRatio == d.cornerRatio &&
            s.depthDp == d.depthDp && s.metal == d.metal && s.rimFinish == d.rimFinish && s.font == d.font &&
            s.legendWeight == d.legendWeight && s.letterStyle == d.letterStyle
        ) return
        drawn = s
        grid.removeAllViews()
        grid.addView(ctx.twoColumns(LetterStyle.entries.map { card(it, s) }))
    }

    /** The font the Normal card shows: the legend font, if it is ready without reading a file. */
    private fun normalFace(s: KeyboardStyle): Typeface =
        if (s.font.downloadable) LegendTypefaces.cached(s.font, s.legendWeight) ?: Typeface.DEFAULT
        else LegendTypefaces.get(ctx, s.font, s.legendWeight)

    /** A card: three letters on keycaps in [letters], then its name. */
    private fun card(letters: LetterStyle, s: KeyboardStyle): View {
        val t = s.theme
        val density = ctx.resources.displayMetrics.density
        val keys = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(ctx.dp(6), ctx.dp(8), ctx.dp(6), ctx.dp(8))
            setBackgroundColor(t.deck)
            // The letters are only a sample: the card's description speaks for them.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        for (letter in SAMPLE) {
            val key = if (letters == LetterStyle.NORMAL) TextView(ctx).apply { typeface = normalFace(s) } else StyledLegendView(ctx, letters)
            key.apply {
                text = letter
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(t.letter.legend)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                background = KeycapDrawable(t.letter, s.shape, t.dark, density, KeyboardStyle.releaseMs(s.springPct),
                    t.morph, s.mechanical, s.metal, cornerRatio = s.cornerRatio, depthDp = s.depthDp, finish = s.rimFinish)
                isClickable = false
            }
            keys.addView(key, LinearLayout.LayoutParams(0, ctx.dp(40), 1f).apply { setMargins(ctx.dp(2), 0, ctx.dp(2), 0) })
        }
        val chosen = letters == s.letterStyle
        val label = ctx.getString(letters.label)
        return ctx.column {
            setPadding(ctx.dp(6), ctx.dp(6), ctx.dp(6), ctx.dp(6))
            background = ctx.outline(if (chosen) t.accent.top else OUTLINE, if (chosen) 2 else 1)
            addView(keys, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(TextView(ctx).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPaddingRelative(ctx.dp(4), ctx.dp(6), 0, ctx.dp(2))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            contentDescription = label
            isSelected = chosen
            isFocusable = true
            setOnClickListener { host.update(host.style.copy(letterStyle = letters)) }
            // Read out as a button, like the font cards.
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Button::class.java.name
                }
            }
        }
    }

    private companion object {
        /** A Latin, a Cyrillic and a Hebrew letter, as on the font cards. */
        val SAMPLE = listOf("A", "Ж", "א")
    }
}
