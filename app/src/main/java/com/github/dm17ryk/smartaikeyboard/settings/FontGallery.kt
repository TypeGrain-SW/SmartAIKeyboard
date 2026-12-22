package com.github.dm17ryk.smartaikeyboard.settings

import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendTypefaces
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The legend font gallery (#162): one card per font, with a Latin, a Cyrillic and a Hebrew letter
 * drawn in it on keycaps of the current theme and shape, and the weight row under the cards. A font
 * that is not on the phone yet has a cloud mark and downloads when tapped; it is chosen once it is
 * there. Its card shows a preview fetched without a tap (see [FontPreviews], #324). Without Google
 * Play services such fonts are not shown.
 */
internal class FontGallery(
    private val host: SettingsHost,
    /** Told when a download started here ends, so the skins' cards in that font draw it (#622). */
    private val onFontArrived: () -> Unit = {},
) {
    private val ctx = host.activity
    private val provider = FontDownloads.providerPresent(ctx)
    private val grid = ctx.column()
    private val weightButtons = LinkedHashMap<LegendWeight, MaterialButton>()
    /** Set while the row is checked from code, so that does not count as the user's pick. */
    private var settingWeight = false
    private val weightRow = MaterialButtonToggleGroup(ctx).apply {
        isSingleSelection = true
        isSelectionRequired = true
        LegendWeight.entries.forEach { w ->
            val b = MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                id = View.generateViewId()
                text = w.label(ctx)
                isAllCaps = false
            }
            weightButtons[w] = b
            addView(b, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        addOnButtonCheckedListener { _, id, checked ->
            if (!checked || settingWeight) return@addOnButtonCheckedListener
            weightButtons.entries.firstOrNull { it.value.id == id }?.let { pickWeight(it.key) }
        }
    }
    private val weightNote = ctx.note("")

    /** A card's views that change with the chosen font and weight. */
    private class Card(val view: View, val samples: List<TextView>, val name: TextView) {
        /** The weight the samples should show, so a slow read for an older weight is dropped. */
        var weight: LegendWeight? = null
    }

    /** The cards on screen, so a font or weight change updates them instead of building new ones. */
    private val cards = LinkedHashMap<LegendFont, Card>()

    val view: View = ctx.column {
        addView(ctx.note(R.string.fonts_cloud_note))
        addView(grid)
        addView(ctx.subheading(R.string.fonts_weight_heading))
        addView(weightRow)
        addView(weightNote)
    }

    /** The look the cards were drawn in. */
    private var drawn: KeyboardStyle? = null

    init {
        // The newest gallery is the one a download that ends reports to (see [downloaded]).
        live = WeakReference(this)
        FontPreviews.forgetFailed()
        onStyle(host.style)
    }

    fun onStyle(s: KeyboardStyle) {
        draw(s, marks = false)
        showWeights(s)
    }

    /**
     * Builds the cards again when the keycaps' look changes; for a new font or weight only updates
     * them (25 cards of keycaps take a moment to build). [marks]: update them anyway, for a download's marks.
     */
    private fun draw(s: KeyboardStyle, marks: Boolean) {
        // The keycaps as the keyboard draws them: a worn skin's own (#623).
        val k = s.keysDrawn()
        val d = drawn?.keysDrawn()
        if (d == null || k.theme != d.theme || k.shape != d.shape || k.mechanical != d.mechanical ||
            k.cornerRatio != d.cornerRatio || k.depthDp != d.depthDp || k.metal != d.metal || k.rimFinish != d.rimFinish) {
            render(s)
        } else if (marks || s.font != d.font || s.legendWeight != d.legendWeight) {
            drawn = s
            cards.forEach { (font, card) -> fill(card, font, s) }
        }
    }

    private fun render(s: KeyboardStyle) {
        drawn = s
        cards.clear()
        val fonts = LegendFont.entries.filter { provider || FontDownloads.anyOnPhone(ctx, it) }
        grid.removeAllViews()
        grid.addView(ctx.twoColumns(fonts.map { card(it, s) }))
    }

    private fun showWeights(s: KeyboardStyle) {
        settingWeight = true
        weightButtons.forEach { (w, b) -> b.isEnabled = w in s.font.weights }
        weightButtons[s.legendWeightShown]?.let { weightRow.check(it.id) }
        settingWeight = false
        val missing = LegendWeight.entries.filter { it !in s.font.weights }
        weightNote.text = if (missing.isEmpty()) "" else ctx.getString(
            R.string.fonts_weight_missing,
            s.font.title,
            missing.joinToString(ctx.getString(R.string.fonts_weight_or)) { it.label(ctx).lowercase(Locale.ROOT) },
        )
        weightNote.visibility = if (missing.isEmpty()) View.GONE else View.VISIBLE
    }

    /** A card: three letters on keycaps in the font, then its name, a cloud mark if needed, and its kind. */
    private fun card(font: LegendFont, style: KeyboardStyle): View {
        val s = style.keysDrawn()
        val t = s.theme
        val density = ctx.resources.displayMetrics.density
        val samples = SAMPLE.map { letter ->
            TextView(ctx).apply {
                text = letter
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(t.letter.legend)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                background = KeycapDrawable(t.letter, s.shape, t.dark, density, KeyboardStyle.releaseMs(s.springPct),
                    t.morph, s.mechanical, s.metal, cornerRatio = s.cornerRatio, depthDp = s.depthDp, finish = s.rimFinish)
                isClickable = false
            }
        }
        val keys = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(ctx.dp(6), ctx.dp(8), ctx.dp(6), ctx.dp(8))
            setBackgroundColor(t.deck)
            // The letters are only a sample: the card's description speaks for them.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            samples.forEach { addView(it, LinearLayout.LayoutParams(0, ctx.dp(40), 1f).apply { setMargins(ctx.dp(2), 0, ctx.dp(2), 0) }) }
        }
        val name = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPaddingRelative(ctx.dp(4), ctx.dp(6), 0, 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val view = ctx.column {
            setPadding(ctx.dp(6), ctx.dp(6), ctx.dp(6), ctx.dp(6))
            addView(keys, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(name)
            addView(TextView(ctx).apply {
                text = font.category.label(ctx)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                alpha = 0.7f
                setPaddingRelative(ctx.dp(4), 0, 0, ctx.dp(2))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            setOnClickListener { pickFont(font) }
            // Reachable by keyboard and switch access too, and read out as a button.
            isFocusable = true
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Button::class.java.name
                }
            }
        }
        val card = Card(view, samples, name)
        cards[font] = card
        fill(card, font, s)
        return view
    }

    /** What changes with the chosen font and weight: the letters' weight, the marks, the outline. */
    private fun fill(card: Card, font: LegendFont, s: KeyboardStyle) {
        val onPhone = LegendTypefaces.isOnPhone(ctx, font, s.legendWeight)
        showLetters(card, font, s.legendWeight, onPhone)
        val downloading = FontDownloads.isDownloading(font)
        val mark = when {
            downloading -> "  …"
            !onPhone -> "  ☁"
            else -> ""
        }
        card.name.text = font.title + mark
        val chosen = font == s.font
        card.view.background = ctx.outline(if (chosen) s.theme.accent.top else OUTLINE, if (chosen) 2 else 1)
        // Selection and download state as node properties, so TalkBack reads them as states.
        card.view.isSelected = chosen
        card.view.contentDescription = ctx.getString(R.string.fonts_card_description, font.title, font.category.label(ctx))
        ViewCompat.setStateDescription(
            card.view,
            when {
                downloading -> ctx.getString(R.string.fonts_state_downloading)
                !onPhone -> ctx.getString(R.string.fonts_state_download_needed)
                else -> null
            },
        )
    }

    /**
     * Draws the card's letters in [font] itself (#324): its own typeface when it is on the phone, else a
     * preview fetched for the card without a tap. Until either is there the keys show a placeholder,
     * never the letters in a fallback font, which made every cloud font look the same.
     */
    private fun showLetters(card: Card, font: LegendFont, weight: LegendWeight, onPhone: Boolean) {
        card.weight = weight
        if (!onPhone && provider) FontPreviews.request(ctx, font, weight) { previewEnded(font) }
        // Without the provider no preview can come.
        val preview = if (provider) FontPreviews.status(font, weight) else FontPreviews.Status.FAILED
        when (CardLetters.of(onPhone, preview)) {
            CardLetters.OWN -> showOwn(card, font, weight)
            CardLetters.PREVIEW -> FontPreviews.face(font, weight)?.let { showFace(card, it) } ?: placeholder(card, LOADING)
            CardLetters.LOADING -> placeholder(card, LOADING)
            CardLetters.NO_PREVIEW -> placeholder(card, NO_PREVIEW)
        }
    }

    /**
     * A system font is made at once (no file to read), so its card is right from the first frame. A
     * downloaded one is read from its file off the main thread (a gallery of fonts would otherwise read
     * them all on it), with a placeholder meanwhile.
     */
    private fun showOwn(card: Card, font: LegendFont, weight: LegendWeight) {
        val ready = if (font.downloadable) LegendTypefaces.cached(font, weight) else LegendTypefaces.get(ctx, font, weight)
        if (ready != null) { showFace(card, ready); return }
        placeholder(card, LOADING)
        val app = ctx.applicationContext
        loader.execute {
            val face = LegendTypefaces.get(app, font, weight)
            main.post { if (!ctx.isDestroyed && card.weight == weight) showFace(card, face) }
        }
    }

    private fun showFace(card: Card, face: Typeface) = card.samples.forEachIndexed { i, key ->
        key.text = SAMPLE[i]
        key.typeface = face
    }

    /** The keys of a card whose font is not there yet: [mark] on the middle key, the others blank. */
    private fun placeholder(card: Card, mark: String) = card.samples.forEachIndexed { i, key ->
        key.text = if (i == SAMPLE.size / 2) mark else ""
        key.typeface = Typeface.DEFAULT
    }

    /** A preview ended: its card shows it, or the placeholder for none. */
    private fun previewReady(font: LegendFont) {
        cards[font]?.let { fill(it, font, host.style) }
    }

    private fun pickFont(font: LegendFont) = whenOnPhone(picks.pick(font, host.style.legendWeight, host.style))

    private fun pickWeight(weight: LegendWeight) {
        whenOnPhone(picks.pick(host.style.font, weight, host.style))
        // Until a download finishes, the row shows the weight the keys still have.
        showWeights(host.style)
    }

    /**
     * Applies the pick now when its weight is on the phone, else after it is downloaded, and then only
     * if it is still the user's latest (see [FontPicks]); otherwise the files are just kept.
     */
    private fun whenOnPhone(ticket: FontPicks.Ticket) {
        val font = ticket.font
        if (LegendTypefaces.isOnPhone(ctx, font, ticket.weight)) { apply(ticket); return }
        if (!provider) {
            // Without the provider a download cannot succeed: say so now, and keep what the keys have.
            Toast.makeText(ctx, ctx.getString(R.string.fonts_weight_not_on_phone, font.title), Toast.LENGTH_LONG).show()
            return
        }
        // A second pick of a font already downloading takes the first one's place.
        val alreadyWaiting = font in waiting
        waiting[font] = ticket
        // The callback holds no screen: it lasts as long as the download.
        if (!alreadyWaiting) FontDownloads.download(ctx, font, ticket.weight) { downloaded(font) }
        draw(host.style, marks = true)
    }

    /** A pick of a font in a weight; the other of the two is what the keys had when it was made. */
    private fun apply(ticket: FontPicks.Ticket) =
        // A font picked here is drawn upright: a skin's slant (#494) belonged to the skin's font.
        host.update(host.style.copy(font = ticket.font, legendWeight = ticket.weight, legendItalic = false))

    private fun downloadEnded(font: LegendFont, ticket: FontPicks.Ticket?) {
        if (ticket != null && picks.stillWanted(ticket, host.style)) {
            if (LegendTypefaces.isOnPhone(ctx, font, ticket.weight)) apply(ticket)
            else Toast.makeText(ctx, ctx.getString(R.string.fonts_download_failed, font.title), Toast.LENGTH_LONG).show()
        }
        draw(host.style, marks = true)
        showWeights(host.style)
        onFontArrived()
    }

    private companion object {
        /** A Latin, a Cyrillic and a Hebrew letter: every font must draw all three (#162). */
        val SAMPLE = listOf("A", "Ж", "א")
        /** The placeholder's mark while a font is on its way, and when no preview could be had. */
        const val LOADING = "…"
        const val NO_PREVIEW = "☁"
        /** Reads font files for the cards, one at a time. */
        val loader = Executors.newSingleThreadExecutor { r -> Thread(r, "font-cards").apply { isDaemon = true } }
        val main = Handler(Looper.getMainLooper())

        // Kept for the whole process (main thread only), not per gallery: the page is built again on
        // each visit and after a rotation, and a pick made on an earlier copy must still count.
        val picks = FontPicks()
        /** The latest pick waiting for each font's download. */
        val waiting = HashMap<LegendFont, FontPicks.Ticket>()
        /** The newest gallery, held weakly so a running download keeps no screen alive. */
        var live: WeakReference<FontGallery>? = null

        /** A card's preview ended: the newest gallery shows it, if one is still on screen. */
        fun previewEnded(font: LegendFont) {
            live?.get()?.takeIf { !it.ctx.isDestroyed }?.previewReady(font)
        }

        /** A download ended: its pick goes to the newest gallery, if one is still on screen. */
        fun downloaded(font: LegendFont) {
            val ticket = waiting.remove(font)
            live?.get()?.takeIf { !it.ctx.isDestroyed }?.downloadEnded(font, ticket)
        }
    }
}
