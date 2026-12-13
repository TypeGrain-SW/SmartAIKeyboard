package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.DynamicTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeMode
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes

// Pages about how the keyboard looks: themes and keys (the Lights page is in LightsPage.kt).

fun themesPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val swatches = mutableListOf<Pair<ThemeSwatchView, KeyboardTheme>>()
    val collections = DynamicTheme.build(ctx)?.let { listOf("Material You" to listOf(it)) + Themes.COLLECTIONS } ?: Themes.COLLECTIONS
    val root = ctx.column {
        // Light, dark or the phone's own (#46, #311): the rule is in ThemeModes.
        addView(ctx.subheading("Mode"))
        addView(ctx.choiceRow(ThemeMode.entries.map { it.title }, host.style.themeMode.ordinal) {
            host.update(host.style.copy(themeMode = ThemeMode.entries[it]))
        })
        addView(ctx.note(MODE_NOTE))
        collections.forEach { (collection, themes) ->
            addView(ctx.subheading(collection))
            addView(ctx.gallery(themes, host, swatches))
        }
    }
    // Each card shows the side the mode gives (#311): drawn again when the mode changes.
    var drawnMode = host.style.themeMode
    return PageContent(root) { style ->
        val modeChanged = style.themeMode != drawnMode
        drawnMode = style.themeMode
        swatches.forEach { (v, t) ->
            v.chosen = t.id == style.theme.id
            if (modeChanged) v.theme = ctx.sideShown(t, style)
        }
    }
}

/** What the Mode choice does, under it on the Themes page. */
private const val MODE_NOTE =
    "System follows the phone's dark mode. Every theme has a light and a dark side, and the mode picks one. " +
        "AMOLED makes the dark side's background pure black and its keys darker."

/** The side of [theme] the keyboard shows with [style]'s mode now: what its card previews. */
private fun Context.sideShown(theme: KeyboardTheme, style: KeyboardStyle): KeyboardTheme =
    StylePrefs.shown(this, style.copy(theme = theme)).theme

/** A row of theme previews; tapping one applies it. */
private fun Context.gallery(themes: List<KeyboardTheme>, host: SettingsHost, swatches: MutableList<Pair<ThemeSwatchView, KeyboardTheme>>) =
    HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        val strip = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        themes.forEach { theme ->
            val swatch = ThemeSwatchView(context, context.sideShown(theme, host.style)).apply { chosen = theme.id == host.style.theme.id }
            swatches += swatch to theme
            val card = column {
                addView(swatch, LinearLayout.LayoutParams(dp(132), dp(84)))
                addView(TextView(context).apply {
                    text = theme.name
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setPaddingRelative(dp(2), dp(4), 0, 0)
                })
                contentDescription = theme.name
                setOnClickListener { host.update(host.style.withTheme(theme)) }
            }
            strip.addView(card, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(10) })
        }
        addView(strip)
    }

fun keysPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val style = host.style
    val shapeGrid = ctx.column()
    // Typewriter and Antique caps have a look of their own and carry the letter only: these two
    // switches do nothing on them, so they are greyed out with a note while such a shape is chosen.
    val mechanicalSwitch = ctx.switch("Realistic mechanical keycaps", style.mechanical) { host.update(host.style.copy(mechanical = it)) }
    val mechanicalNote = ctx.note("Round keys have their own look; this applies to the other shapes.")
    val hintsSwitch = ctx.switch("Symbols in the corner of keys", style.showHints) { host.update(host.style.copy(showHints = it)) }
    val hintsNote = ctx.note("Round keys show the letter only; the symbol is still on a long press.")
    // Fine-tuning of the chosen shape (#138); a new shape starts from its own values again.
    val cornerSlider = ctx.slider("Corner rounding", KeyboardStyle.CORNER_RANGE, style.cornerSliderPct, "%") {
        host.update(host.style.copy(cornerPct = it))
    }
    val depthSlider = ctx.slider("3D height", KeyboardStyle.DEPTH_RANGE, style.depthSliderPct, "%") {
        host.update(host.style.copy(depthPct = it))
    }
    val resetShape = ctx.button("Reset to the shape's own") {
        host.update(host.style.copy(cornerPct = KeyboardStyle.OWN, depthPct = KeyboardStyle.OWN))
    }
    val shapeNote = ctx.note("Round typewriter keys keep their own corners and height.")
    val fonts = FontGallery(host)
    // The toolbar's grabber sets the same height (#25); its description points here.
    val heightSlider = ctx.slider(ctx.getString(R.string.resize_height_slider), KeyboardStyle.HEIGHT_RANGE, style.heightPct, "%") {
        host.update(host.style.copy(heightPct = it))
    }
    val responsiveSwitch = ctx.switch(ctx.getString(R.string.responsive_keys_switch), style.responsiveKeys) {
        host.update(host.style.copy(responsiveKeys = it))
    }
    // Large keys for low vision (#386, #387): on, the large keys layout and the size preset; off, the
    // standard layout and the sizes as they were (those the user has not changed since).
    val lowVisionSwitch = ctx.switch(ctx.getString(R.string.low_vision_switch), style.largeKeysLayout) {
        host.update(if (it) host.style.withLargeKeys() else host.style.withoutLargeKeys())
    }
    // The digit row of the layout chosen now (#387): each layout keeps its own setting.
    val numberRowSwitch = ctx.switch(ctx.getString(R.string.number_row_switch), style.numberRowSetting) {
        host.update(host.style.withNumberRow(it))
    }
    val legendSlider = ctx.slider("Letter size", KeyboardStyle.LEGEND_RANGE, style.legendPct, "%") {
        host.update(host.style.copy(legendPct = it))
    }
    /** The size settings as [s] has them: Large keys for low vision (#386) moves them all at once. */
    fun showSize(s: KeyboardStyle) {
        heightSlider.setSlider(s.heightPct)
        legendSlider.setSlider(s.legendPct)
        if (responsiveSwitch.isChecked != s.responsiveKeys) responsiveSwitch.isChecked = s.responsiveKeys
        if (lowVisionSwitch.isChecked != s.largeKeysLayout) lowVisionSwitch.isChecked = s.largeKeysLayout
        if (numberRowSwitch.isChecked != s.numberRowSetting) numberRowSwitch.isChecked = s.numberRowSetting
    }
    fun showShapeSliders(s: KeyboardStyle) {
        cornerSlider.setSlider(s.cornerSliderPct)
        depthSlider.setSlider(s.depthSliderPct)
        val on = s.shapeAdjustable
        for (v in listOf(cornerSlider, depthSlider, resetShape)) v.visibility = if (on) View.VISIBLE else View.GONE
        shapeNote.visibility = if (on) View.GONE else View.VISIBLE
    }
    fun showRoundCaps(s: KeyboardStyle) {
        val round = s.shape.rimmed
        mechanicalSwitch.isEnabled = !round
        hintsSwitch.isEnabled = !round
        mechanicalNote.visibility = if (round) View.VISIBLE else View.GONE
        hintsNote.visibility = if (round) View.VISIBLE else View.GONE
    }
    val root = ctx.column {
        addView(ctx.section("Key shape"))
        addView(shapeGrid)
        addView(cornerSlider)
        addView(depthSlider)
        addView(resetShape)
        addView(shapeNote)

        addView(ctx.section("Realism"))
        addView(mechanicalSwitch)
        addView(mechanicalNote)
        addView(ctx.switch("Entrance animation", style.entrance) { host.update(host.style.copy(entrance = it)) })
        addView(ctx.note("When the keyboard opens, the keycaps snap onto their switches, with the key sound. A touch ends it at once."))
        addView(ctx.subheading("Keyboard case"))
        addView(ctx.choiceRow(KeyboardCase.entries.map { it.title }, style.case.ordinal) { host.update(host.style.withCase(KeyboardCase.entries[it])) })
        if (style.backdrop != Backdrop.NONE) addView(ctx.note("A case takes the place of the background behind the keys."))

        addView(ctx.section("Accents"))
        addView(ctx.switch("Shift and Delete in the accent color", style.accentKeys) { host.update(host.style.copy(accentKeys = it)) })
        addView(ctx.switch("Glowing spectrum letters", style.glowLegends) { host.update(host.style.copy(glowLegends = it)) })

        addView(ctx.section("Size"))
        // One switch to big keys with big letters, for poor eyesight (#386, #387): it also moves the sliders below.
        addView(lowVisionSwitch)
        addView(ctx.note(ctx.getString(R.string.low_vision_note)))
        addView(numberRowSwitch)
        addView(ctx.note(ctx.getString(R.string.number_row_note)))
        addView(heightSlider)
        addView(responsiveSwitch)
        addView(ctx.note(ctx.getString(R.string.responsive_keys_note)))
        addView(ctx.slider("Key width", KeyboardStyle.WIDTH_RANGE, style.widthPct, "%") { host.update(host.style.copy(widthPct = it)) })
        addView(legendSlider)
        addView(ctx.slider("Space between keys", KeyboardStyle.GAP_RANGE, style.gapDp, " dp") { host.update(host.style.copy(gapDp = it)) })
        addView(ctx.slider("Key spring", KeyboardStyle.SPRING_RANGE, style.springPct, "%") { host.update(host.style.copy(springPct = it)) })

        addView(ctx.section("Legends"))
        addView(ctx.subheading("Font"))
        addView(fonts.view)
        addView(hintsSwitch)
        addView(hintsNote)
        addView(ctx.switch("Capital letters on keys", style.uppercaseLegends) { host.update(host.style.copy(uppercaseLegends = it)) })
    }
    fun renderShapes(s: KeyboardStyle) {
        shapeGrid.removeAllViews()
        shapeGrid.addView(ctx.twoColumns(KeyShape.entries.map { ctx.shapeCard(it, s, host) }))
    }
    renderShapes(style)
    showRoundCaps(style)
    showShapeSliders(style)
    var drawn = style
    return PageContent(root) { s ->
        // The cards are drawn in the theme, shape and keycap style: redraw only when those change.
        val changed = s.theme != drawn.theme || s.shape != drawn.shape || s.accentKeys != drawn.accentKeys || s.mechanical != drawn.mechanical
        if (changed) renderShapes(s)
        showRoundCaps(s)
        showShapeSliders(s)
        showSize(s)
        fonts.onStyle(s)
        drawn = s
    }
}

/** Shape card: a letter key and Enter drawn in the current theme; the chosen one is outlined. */
private fun Context.shapeCard(shape: KeyShape, style: KeyboardStyle, host: SettingsHost): View {
    val t = style.theme
    val density = resources.displayMetrics.density
    fun cap(p: KeyPalette, label: String, sp: Float = 15f) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(p.legend)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        background = KeycapDrawable(p, shape, t.dark, density, KeyboardStyle.releaseMs(style.springPct), t.morph, style.mechanical, t.metal)
        isClickable = false
    }
    val keys = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(10), dp(8), dp(10))
        setBackgroundColor(t.deck)
        addView(cap(t.letter, "A"), LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(8) })
        addView(cap(t.accent, "↵", 24f), LinearLayout.LayoutParams(dp(76), dp(44)))
    }
    val chosen = shape == style.shape
    return column {
        setPadding(dp(6), dp(6), dp(6), dp(6))
        background = outline(if (chosen) t.accent.top else OUTLINE, if (chosen) 2 else 1)
        addView(keys, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(TextView(context).apply {
            text = shape.title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPaddingRelative(dp(4), dp(6), 0, dp(2))
        })
        contentDescription = shape.title
        setOnClickListener { host.update(host.style.withShape(shape)) }
    }
}
