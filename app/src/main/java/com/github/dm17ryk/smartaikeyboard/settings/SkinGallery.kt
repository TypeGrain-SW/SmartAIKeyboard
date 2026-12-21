package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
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
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendTypefaces
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyEffects
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.haloBed
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.withBed
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * Skins (#494), at the top of Keys & look: one card per [Skin], drawn by the keyboard's own keycaps on the
 * skin's deck, with a Latin, a Cyrillic and a Hebrew letter and Enter. A tap puts the whole skin on; the
 * chosen card is outlined. Under the cards, the chosen skin's decorations and background can be turned off.
 */
internal class SkinGallery(private val host: SettingsHost) {
    private val ctx = host.activity
    private val body = ctx.column()

    val view: View = ctx.column {
        addView(body)
        addView(ctx.note(ctx.getString(R.string.skins_note)))
    }

    /** The look the cards and switches were drawn for. */
    private var drawn: KeyboardStyle? = null

    init {
        onStyle(host.style)
    }

    fun onStyle(s: KeyboardStyle) {
        val d = drawn
        if (d != null && s.skin == d.skin && s.theme == d.theme && s.effects == d.effects && s.deck == d.deck) return
        drawn = s
        body.removeAllViews()
        body.addView(ctx.twoColumns(Skins.ALL.map { card(it, s) }))
        // The saved skin, even under another theme: a theme picked later keeps the skin's decorations and
        // background, so their switches stay (#496 review).
        val skin = s.chosenSkin ?: return
        if (!skin.effects.isEmpty) {
            body.addView(ctx.switch(ctx.getString(R.string.skins_decor), !s.effects.isEmpty) {
                host.update(host.style.copy(effects = if (it) skin.effects else KeyEffects.NONE))
            })
        }
        if (skin.deck != null) {
            body.addView(ctx.switch(ctx.getString(R.string.skins_deck), s.deck != null) {
                host.update(if (it) withDeck(host.style, skin) else host.style.copy(deck = null))
            })
        }
    }

    /**
     * [s] with [skin]'s background on. A case or a background picture is drawn in its place, so it replaces
     * them, as a case and a background replace each other (#496 review).
     */
    private fun withDeck(s: KeyboardStyle, skin: Skin): KeyboardStyle {
        val plain = if (s.backdrop != Backdrop.NONE) s.withBackdrop(Backdrop.NONE) else s
        return plain.copy(deck = skin.deck, case = KeyboardCase.NONE)
    }

    /** A card: the skin's keys on its deck, then its name. */
    private fun card(skin: Skin, s: KeyboardStyle): View {
        val keys = ctx.skinSample(skin, s.withSkin(skin))
        val chosen = s.wears(skin)
        val label = ctx.getString(skin.name)
        return ctx.column {
            setPadding(ctx.dp(6), ctx.dp(6), ctx.dp(6), ctx.dp(6))
            background = ctx.outline(if (chosen) s.theme.accent.top else OUTLINE, if (chosen) 2 else 1)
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
            setOnClickListener { pick(skin) }
            // Read out as a button, like the font and letter cards.
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Button::class.java.name
                }
            }
        }
    }

    /**
     * Puts [skin] on. Its font may come from Google Fonts: it is fetched now, and until it is on the phone the
     * keys show the font's fallback (#494).
     */
    private fun pick(skin: Skin) {
        host.update(host.style.withSkin(skin))
        val font = skin.font.font
        val weight = font.nearest(skin.font.weight)
        if (!font.downloadable || LegendTypefaces.isOnPhone(ctx, font, weight) || !FontDownloads.providerPresent(ctx)) return
        // The callback holds no screen: it lasts as long as the download.
        val gallery = WeakReference(this)
        FontDownloads.download(ctx, font, weight) { ok -> gallery.get()?.fontArrived(skin, ok) }
    }

    /** The skin's font came: the cards are drawn again in it, the keyboard takes it the next time it opens. */
    private fun fontArrived(skin: Skin, ok: Boolean) {
        if (!ok || ctx.isDestroyed || !host.style.wears(skin)) return
        drawn = null
        onStyle(host.style)
    }

}

/** A Latin, a Cyrillic and a Hebrew letter, as on the font and letter cards. */
private val SKIN_SAMPLE = listOf("a", "ж", "א")

/** The row the sample letters stand for: the first row of letters (row 0 is the digits). */
private const val SKIN_SAMPLE_ROW = 1

/**
 * A few keys of [skin] drawn by the keyboard's own keycaps on its deck, in [look] (a style wearing the
 * skin): a Latin, a Cyrillic and a Hebrew letter and Enter. Only a sample: hidden from accessibility, the
 * view it is part of speaks for it. A skin card's picture, and an announcement's (#181).
 */
internal fun Context.skinSample(skin: Skin, look: KeyboardStyle): LinearLayout {
    val t = look.theme
    val density = resources.displayMetrics.density
    val keys = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(6), dp(8), dp(6), dp(8))
        background = skin.deck?.let { DeckDrawable(it, density).withBed(haloBed(skin.effects), this, density, look.cornerRatio) }
            ?: android.graphics.drawable.ColorDrawable(t.deck)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
    val face = LegendTypefaces.get(this, look.font, look.legendWeight, look.legendItalic)
    fun key(label: String, palette: KeyPalette, role: KeyRole, weight: Float) = TextView(this).apply {
        text = if (look.uppercaseLegends) label.uppercase(Locale.ROOT) else label
        gravity = Gravity.CENTER
        includeFontPadding = false
        typeface = face
        setTextColor(palette.legend)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        background = look.keycap(palette, density, role, label.hashCode())
        isClickable = false
        keys.addView(this, LinearLayout.LayoutParams(0, dp(42), weight).apply { setMargins(dp(2), 0, dp(2), 0) })
    }
    // Each letter in the palette the keyboard gives a letter key there: a skin's letter color by role, or its
    // scattered colors. The theme's own letter palette can be another kind of key's (#535).
    SKIN_SAMPLE.forEachIndexed { i, letter ->
        key(letter, t.paletteFor(KeyRole.LETTER, t.letterAt(SKIN_SAMPLE_ROW, (i + 0.5f) / SKIN_SAMPLE.size)), KeyRole.LETTER, 1f)
    }
    key("↵", t.paletteFor(KeyRole.ENTER, t.accent), KeyRole.ENTER, 1.3f)
    return keys
}
