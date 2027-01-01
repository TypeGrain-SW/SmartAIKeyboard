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
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendTypefaces
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight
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
    private val switches = ctx.column()

    /** A card's sample keys, which are drawn again in place when its font comes or the keys turn mechanical. */
    private class Card(val view: View, val keys: List<SampleKey>, val row: SampleRow)

    /**
     * Each skin's card, built once with the page (#622). A card shows its own skin, whatever skin is on: a
     * pick only moves the outline, as building all the cards and their decks again froze the page for seconds.
     */
    private val cards = LinkedHashMap<String, Card>()

    /** The skins whose cards show their font's fallback, as it was not on the phone when they were drawn. */
    private val withoutFont = HashSet<Skin>()

    /** Whether the cards' keys are drawn mechanical: the one key option a skin keeps from the user's style. */
    private var mechanical = host.style.mechanical

    val view: View = ctx.column {
        addView(ctx.twoColumns(Skins.ALL.map { skin -> card(skin, host.style).also { cards[skin.id] = it }.view }))
        addView(switches)
        addView(ctx.note(ctx.getString(R.string.skins_note)))
    }

    /** Draws the cards that are on the screen or near it (#632). */
    private val pictures = SkinCardPictures(view, cards.values.map { it.row }, ctx.lifecycle)

    /** The outlined card's skin and the outline's color. */
    private var outlined: Skin? = null
    private var outlineColor = 0

    /** The look the switches were drawn for. */
    private var drawn: KeyboardStyle? = null

    init {
        onStyle(host.style)
    }

    fun onStyle(s: KeyboardStyle) {
        outline(s)
        if (s.mechanical != mechanical) {
            // Only the sample keys change: the cards and their decks stay.
            mechanical = s.mechanical
            Skins.ALL.forEach { restyle(it, s) }
        } else {
            // A font downloaded meanwhile (here, or for a pick in the Font gallery) that some cards wait for.
            fontsArrived(s)
        }
        val d = drawn
        if (d != null && s.skin == d.skin && s.theme == d.theme && s.effects == d.effects && s.deck == d.deck) return
        drawn = s
        switches.removeAllViews()
        // The saved skin, even under another theme: a theme picked later keeps the skin's decorations and
        // background, so their switches stay (#496 review).
        val skin = s.chosenSkin ?: return
        if (!skin.effects.isEmpty) {
            switches.addView(ctx.switch(ctx.getString(R.string.skins_decor), !s.effects.isEmpty) {
                host.update(host.style.copy(effects = if (it) skin.effects else KeyEffects.NONE))
            })
        }
        if (skin.deck != null) {
            switches.addView(ctx.switch(ctx.getString(R.string.skins_deck), s.deck != null) {
                host.update(if (it) withDeck(host.style, skin) else host.style.copy(deck = null))
            })
        }
    }

    /** Outlines the card of the skin [s] wears, in its theme's accent; only the old and the new card change. */
    private fun outline(s: KeyboardStyle) {
        val worn = Skins.ALL.firstOrNull { s.wears(it) }
        val color = s.theme.accent.top
        if (worn == outlined && (worn == null || color == outlineColor)) return
        outlined?.let { mark(it, chosen = false) }
        outlined = worn
        outlineColor = color
        worn?.let { mark(it, chosen = true) }
    }

    private fun mark(skin: Skin, chosen: Boolean) {
        val card = cards[skin.id]?.view ?: return
        card.background = ctx.outline(if (chosen) outlineColor else OUTLINE, if (chosen) 2 else 1)
        card.isSelected = chosen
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
    private fun card(skin: Skin, s: KeyboardStyle): Card {
        val look = s.withSkin(skin)
        val samples = ArrayList<SampleKey>()
        // Laid out only: [drawKeys] draws them below.
        val keys = ctx.skinSampleKeys(skin, look, samples, inGallery = true)
        val label = ctx.getString(skin.name)
        // Not chosen yet: [outline] marks the chosen card.
        val view = ctx.column {
            setPadding(ctx.dp(6), ctx.dp(6), ctx.dp(6), ctx.dp(6))
            background = ctx.outline(OUTLINE, 1)
            addView(keys, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(TextView(ctx).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPaddingRelative(ctx.dp(4), ctx.dp(6), 0, ctx.dp(2))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            val description = skin.descriptionRes?.let { ctx.getString(it) }
            if (description != null) {
                addView(TextView(ctx).apply {
                    text = description
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setPaddingRelative(ctx.dp(4), 0, ctx.dp(4), ctx.dp(2))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
            }
            contentDescription = if (description == null) label else "$label. $description"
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
        return Card(view, samples, keys).also { drawKeys(skin, it, look) }
    }

    /**
     * Draws [card]'s sample keys in [look]: its keycaps, and its font, or the font's fallback while it is not on
     * the phone (then [fontsArrived] draws them again once it is).
     */
    private fun drawKeys(skin: Skin, card: Card, look: KeyboardStyle) {
        ctx.drawSampleKeys(card.keys, look, card.row)
        // Only a typeface read from its file is kept: none kept means the fallback was drawn.
        if (look.font.downloadable && LegendTypefaces.cached(look.font, look.legendWeight) == null) withoutFont += skin
        else withoutFont -= skin
    }

    /** Draws [skin]'s sample keys again in [s]'s key options, in place: the card keeps its outline. */
    private fun restyle(skin: Skin, s: KeyboardStyle) {
        val card = cards[skin.id] ?: return
        drawKeys(skin, card, s.withSkin(skin))
    }

    /**
     * Fonts that came to the phone (a skin's, or one downloaded in the Font gallery): the cards that showed their
     * fallback are drawn in them now. The keyboard takes a skin's font the next time it opens.
     */
    fun fontsArrived(s: KeyboardStyle = host.style) {
        if (withoutFont.isEmpty() || ctx.isDestroyed) return
        // One look for the file per font and weight.
        val onPhone = HashMap<Pair<LegendFont, LegendWeight>, Boolean>()
        withoutFont.filter { onPhone.getOrPut(it.font.font to it.font.weight) { LegendTypefaces.isOnPhone(ctx, it.font.font, it.font.weight) } }
            .forEach { restyle(it, s) }
    }

    /**
     * Puts [skin] on. Its font may come from Google Fonts: it is fetched now, and until it is on the phone the
     * keys show the font's fallback (#494).
     */
    private fun pick(skin: Skin) {
        DebugLog.event(
            "skin_pick", "skin" to skin.id, "outline" to skin.outline.name, "font" to skin.font.font.name,
        )
        host.update(host.style.withSkin(skin))
        val font = skin.font.font
        val weight = font.nearest(skin.font.weight)
        if (!font.downloadable || LegendTypefaces.isOnPhone(ctx, font, weight) || !FontDownloads.providerPresent(ctx)) return
        // The callback holds no screen: it lasts as long as the download.
        val gallery = WeakReference(this)
        // Every card in that font is drawn in it when it comes, whichever skin is on by then.
        FontDownloads.download(ctx, font, weight) { gallery.get()?.fontsArrived() }
    }

}

/** A Latin, a Cyrillic and a Hebrew letter, as on the font and letter cards. */
private val SKIN_SAMPLE = listOf("a", "ж", "א")

/** The row the sample letters stand for: the first row of letters (row 0 is the digits). */
private const val SKIN_SAMPLE_ROW = 1

/**
 * A few keys of [skin] drawn by the keyboard's own keycaps on its deck, in [look] (a style wearing the
 * skin): a Latin, a Cyrillic and a Hebrew letter and Enter. Only a sample: hidden from accessibility, the
 * view it is part of speaks for it. A skin card's picture, and an announcement's (#181). Without a [skin], the
 * keys of [look] on its theme's deck (the wizard's standard look, #1180).
 */
internal fun Context.skinSample(skin: Skin?, look: KeyboardStyle): LinearLayout {
    val samples = ArrayList<SampleKey>()
    return skinSampleKeys(skin, look, samples).also { drawSampleKeys(samples, look, it) }
}

/** A sample key: its view and what it is drawn from. */
private class SampleKey(val view: TextView, val palette: KeyPalette, val role: KeyRole, val label: String)

/**
 * Draws the sample [keys] of [row] in [look]: their font and keycaps (#622: a card's are drawn again in place). The
 * keycaps of a card that is not shown are made when it is (#632).
 */
private fun Context.drawSampleKeys(keys: List<SampleKey>, look: KeyboardStyle, row: SampleRow) {
    val density = resources.displayMetrics.density
    val face = LegendTypefaces.get(this, look.font, look.legendWeight, look.legendItalic)
    keys.forEach { it.view.typeface = face }
    row.caps = { keys.forEach { k -> k.view.background = look.keycap(k.palette, density, k.role, k.label.hashCode()) } }
}

/**
 * [skinSample]'s keys laid out on the deck and put in [samples], not drawn yet. [inGallery]: one card of many,
 * whose deck [SkinCardPictures] renders off the main thread.
 */
private fun Context.skinSampleKeys(
    skin: Skin?, look: KeyboardStyle, samples: MutableList<SampleKey>, inGallery: Boolean = false,
): SampleRow {
    val t = look.theme
    val density = resources.displayMetrics.density
    val keys = SampleRow(this, skin?.deck?.middle ?: t.deck).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(6), dp(8), dp(6), dp(8))
        if (inGallery) {
            shown = false
            deck = skin?.deck?.let { CardDeck(it, density) }
        }
        background = skin?.deck?.let { (deck ?: DeckDrawable(it, density)).withBed(haloBed(skin.effects), this, density, look.cornerRatio) }
            ?: android.graphics.drawable.ColorDrawable(t.deck)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
    fun key(label: String, palette: KeyPalette, role: KeyRole, weight: Float) = TextView(this).apply {
        text = if (look.uppercaseLegends) label.uppercase(Locale.ROOT) else label
        gravity = Gravity.CENTER
        includeFontPadding = false
        setTextColor(palette.legend)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        isClickable = false
        keys.addView(this, LinearLayout.LayoutParams(0, dp(42), weight).apply { setMargins(dp(2), 0, dp(2), 0) })
        samples += SampleKey(this, palette, role, label)
    }
    // Each letter in the palette the keyboard gives a letter key there: a skin's letter color by role, or its
    // scattered colors. The theme's own letter palette can be another kind of key's (#535).
    SKIN_SAMPLE.forEachIndexed { i, letter ->
        key(letter, t.paletteFor(KeyRole.LETTER, t.letterAt(SKIN_SAMPLE_ROW, (i + 0.5f) / SKIN_SAMPLE.size)), KeyRole.LETTER, 1f)
    }
    key("↵", t.paletteFor(KeyRole.ENTER, t.accent), KeyRole.ENTER, 1.3f)
    return keys
}
