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
        // The launcher icon takes the Enter color of the theme (#183): off by default, as some launchers blink.
        addView(ctx.switch(ctx.getString(R.string.icon_follows_enter_switch), host.style.iconFollowsEnter) {
            host.update(host.style.copy(iconFollowsEnter = it))
        })
        addView(ctx.note(ctx.getString(R.string.icon_follows_enter_note)))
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
    // Typewriter and Antique caps take every control the other shapes do (#434). A fully round cap has
    // no free corner, though: there the corner symbols switch is greyed out with a note.
    val mechanicalSwitch = ctx.switch("Realistic mechanical keycaps", style.mechanical) { host.update(host.style.copy(mechanical = it)) }
    val accentSwitch = ctx.switch("Shift and Delete in the accent color", style.accentKeys) { host.update(host.style.copy(accentKeys = it)) }
    val glowSwitch = ctx.switch("Glowing spectrum letters", style.glowLegends) { host.update(host.style.copy(glowLegends = it)) }
    // A worn skin draws its own keys (#623): the accent switches keep the saved choice, greyed out with a note.
    // Mechanical keycaps stay on offer: they only put the skin's own caps on a 3D body.
    val skinKeysNote = ctx.note(ctx.getString(R.string.skin_own_keys_note))
    fun showSkinKeys(s: KeyboardStyle) {
        listOf(accentSwitch, glowSwitch).forEach { it.isEnabled = !s.skinWorn }
        skinKeysNote.visibility = if (s.skinWorn) View.VISIBLE else View.GONE
    }
    val hintsSwitch = ctx.switch("Symbols in the corner of keys", style.showHints) { host.update(host.style.copy(showHints = it)) }
    val hintsNote = ctx.note(ctx.getString(R.string.round_keys_hints_note))
    // Fine-tuning of the chosen shape (#138, round keys too since #434); a new shape starts from its own values again.
    val cornerSlider = ctx.slider("Corner rounding", KeyboardStyle.CORNER_RANGE, style.cornerSliderPct, "%") {
        host.update(host.style.copy(cornerPct = it))
    }
    val depthSlider = ctx.slider("3D height", KeyboardStyle.DEPTH_RANGE, style.depthSliderPct, "%") {
        host.update(host.style.copy(depthPct = it))
    }
    val resetShape = ctx.button("Reset to the shape's own") {
        host.update(host.style.copy(cornerPct = KeyboardStyle.OWN, depthPct = KeyboardStyle.OWN))
    }
    // The metal of round keys (#435): shown only while such a shape is chosen.
    val rims = RimPickers(host)
    val skins = SkinGallery(host)
    val fonts = FontGallery(host, onFontArrived = { skins.fontsArrived() })
    val letters = LetterStylePicker(host)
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
    // Lens mode (#401), switched by the Lens tool: how far above the finger its lens is, and its speech.
    val lensOffsetSlider = ctx.slider(
        ctx.getString(R.string.lens_offset_slider), KeyboardStyle.LENS_OFFSET_RANGE, style.lensOffsetDp, " dp",
        step = KeyboardStyle.LENS_OFFSET_STEP,
    ) { host.update(host.style.copy(lensOffsetDp = it)) }
    val lensSpeechSwitch = ctx.switch(ctx.getString(R.string.lens_speech_switch), style.lensSpeech) {
        if (it != host.style.lensSpeech) host.update(host.style.copy(lensSpeech = it))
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
    }
    fun showRoundCaps(s: KeyboardStyle) {
        hintsSwitch.isEnabled = s.cornerHints
        hintsNote.visibility = if (s.cornerHints) View.GONE else View.VISIBLE
    }
    // A skin sets capitals and clears the case (#494): these controls follow it without saving again.
    var syncing = false
    val caseRow = ctx.choiceRow(KeyboardCase.entries.map { it.title }, style.case.ordinal) {
        if (!syncing) host.update(host.style.withCase(KeyboardCase.entries[it]))
    }
    val capitalsSwitch = ctx.switch("Capital letters on keys", style.uppercaseLegends) {
        if (!syncing) host.update(host.style.copy(uppercaseLegends = it))
    }
    fun showCaseAndCapitals(s: KeyboardStyle) {
        syncing = true
        try {
            val caseId = caseRow.getChildAt(s.case.ordinal).id
            if (caseRow.checkedButtonId != caseId) caseRow.check(caseId)
            if (capitalsSwitch.isChecked != s.uppercaseLegends) capitalsSwitch.isChecked = s.uppercaseLegends
        } finally {
            syncing = false
        }
    }
    val root = ctx.column {
        // A whole look in one tap (#494); the sections below change its parts.
        addView(ctx.section(ctx.getString(R.string.skins_heading)))
        addView(skins.view)

        addView(ctx.section("Key shape"))
        addView(shapeGrid)
        addView(cornerSlider)
        addView(depthSlider)
        addView(resetShape)
        addView(rims.view)

        addView(ctx.section("Realism"))
        addView(mechanicalSwitch)
        addView(ctx.switch("Entrance animation", style.entrance) { host.update(host.style.copy(entrance = it)) })
        addView(ctx.note("When the keyboard opens, the keycaps snap onto their switches, with the key sound. A touch ends it at once."))
        addView(ctx.subheading("Keyboard case"))
        addView(caseRow)
        if (style.backdrop != Backdrop.NONE) addView(ctx.note("A case takes the place of the background behind the keys."))

        addView(ctx.section("Accents"))
        addView(accentSwitch)
        addView(glowSwitch)
        addView(skinKeysNote)

        addView(ctx.section("Size"))
        // One switch to big keys with big letters, for poor eyesight (#386, #387): it also moves the sliders below.
        addView(lowVisionSwitch)
        addView(ctx.note(ctx.getString(R.string.low_vision_switch_note)))
        addView(numberRowSwitch)
        addView(ctx.note(ctx.getString(R.string.number_row_note)))
        addView(heightSlider)
        addView(responsiveSwitch)
        addView(ctx.note(ctx.getString(R.string.responsive_keys_note)))
        addView(ctx.slider("Key width", KeyboardStyle.WIDTH_RANGE, style.widthPct, "%") { host.update(host.style.copy(widthPct = it)) })
        addView(legendSlider)
        addView(ctx.slider("Space between keys", KeyboardStyle.GAP_RANGE, style.gapDp, " dp") { host.update(host.style.copy(gapDp = it)) })
        addView(ctx.slider("Key spring", KeyboardStyle.SPRING_RANGE, style.springPct, "%") { host.update(host.style.copy(springPct = it)) })
        // Lens mode for low vision (#401): turned on and off with the Lens tool; set here.
        addView(ctx.subheading(ctx.getString(R.string.lens_heading)))
        addView(ctx.note(ctx.getString(R.string.lens_note)))
        addView(lensOffsetSlider)
        addView(ctx.note(ctx.getString(R.string.lens_offset_note)))
        addView(lensSpeechSwitch)
        addView(ctx.note(ctx.getString(R.string.lens_speech_note)))

        addView(ctx.section("Legends"))
        addView(ctx.subheading("Font"))
        addView(fonts.view)
        addView(hintsSwitch)
        addView(hintsNote)
        addView(capitalsSwitch)
        // How the letters are drawn (#487): the font, or one of the styles drawn from the letters' centre lines.
        addView(ctx.subheading(ctx.getString(R.string.letters_heading)))
        addView(letters.view)
    }
    fun renderShapes(s: KeyboardStyle) {
        shapeGrid.removeAllViews()
        shapeGrid.addView(ctx.twoColumns(KeyShape.entries.map { ctx.shapeCard(it, s, host) }))
    }
    renderShapes(style)
    showRoundCaps(style)
    showShapeSliders(style)
    showSkinKeys(style)
    var drawn = style
    return PageContent(root) { s ->
        // The cards are drawn in the theme, shape and keycap style: redraw only when those change.
        val changed = s.theme != drawn.theme || s.shape != drawn.shape || s.accentKeys != drawn.accentKeys ||
            s.mechanical != drawn.mechanical || s.rimColor != drawn.rimColor || s.rimFinish != drawn.rimFinish
        if (changed) renderShapes(s)
        showSkinKeys(s)
        showRoundCaps(s)
        showShapeSliders(s)
        showCaseAndCapitals(s)
        rims.onStyle(s)
        showSize(s)
        fonts.onStyle(s)
        letters.onStyle(s)
        skins.onStyle(s)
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
        background = KeycapDrawable(p, shape, t.dark, density, KeyboardStyle.releaseMs(style.springPct), t.morph, style.mechanical,
            style.metal, finish = style.rimFinish)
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
