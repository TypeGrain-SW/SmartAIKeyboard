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
import com.github.dm17ryk.smartaikeyboard.ui.theme.SuggestionSize
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeMode
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import java.util.Locale

// Pages about how the keyboard looks: themes and keys (the Lights page is in LightsPage.kt).

fun themesPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val swatches = mutableListOf<Pair<ThemeSwatchView, KeyboardTheme>>()
    val collections = DynamicTheme.build(ctx)?.let { listOf("Material You" to listOf(it)) + Themes.COLLECTIONS } ?: Themes.COLLECTIONS
    val root = ctx.column {
        // Light, dark or the phone's own (#46, #311): the rule is in ThemeModes.
        addView(ctx.subheading(R.string.look_mode_heading))
        addView(ctx.choiceRow(ThemeMode.entries.map { it.label(ctx) }, host.style.themeMode.ordinal) {
            host.update(host.style.copy(themeMode = ThemeMode.entries[it]))
        })
        addView(ctx.note(R.string.look_mode_note))
        // The launcher icon takes the Enter color of the theme (#183): off by default, as some launchers blink.
        addView(ctx.switch(R.string.icon_follows_enter_switch, host.style.iconFollowsEnter) {
            host.update(host.style.copy(iconFollowsEnter = it))
        })
        addView(ctx.note(R.string.icon_follows_enter_note))
        collections.forEach { (collection, themes) ->
            addView(ctx.subheading(collectionLabel(ctx, collection)))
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

/** The side of [theme] the keyboard shows with [style]'s mode now: what its card previews. */
private fun Context.sideShown(theme: KeyboardTheme, style: KeyboardStyle): KeyboardTheme =
    StylePrefs.shown(this, style.copy(theme = theme)).theme

/** The width of a theme's card and of its name under it, in dp, and the name's text size (a test checks the names fit). */
internal const val THEME_CARD_DP = 132
internal const val THEME_NAME_SP = 12f

/** A row of theme previews; tapping one applies it. */
private fun Context.gallery(themes: List<KeyboardTheme>, host: SettingsHost, swatches: MutableList<Pair<ThemeSwatchView, KeyboardTheme>>) =
    HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        val strip = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        themes.forEach { theme ->
            val swatch = ThemeSwatchView(context, context.sideShown(theme, host.style)).apply { chosen = theme.id == host.style.theme.id }
            swatches += swatch to theme
            val card = column {
                addView(swatch, LinearLayout.LayoutParams(dp(THEME_CARD_DP), dp(84)))
                // As wide as the card (#775): a long name in Russian or Hebrew wraps under it, never widens or cuts it.
                addView(TextView(context).apply {
                    text = theme.label(context)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, THEME_NAME_SP)
                    setPaddingRelative(dp(2), dp(4), 0, 0)
                }, LinearLayout.LayoutParams(dp(THEME_CARD_DP), WRAP_CONTENT))
                contentDescription = theme.label(context)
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
    val mechanicalSwitch = ctx.switch(R.string.look_keycaps, style.mechanical) { host.update(host.style.copy(mechanical = it)) }
    val hintsSwitch = ctx.switch(R.string.look_corner_hints, style.showHints) { host.update(host.style.copy(showHints = it)) }
    val hintsNote = ctx.note(ctx.getString(R.string.round_keys_hints_note))
    // Fine-tuning of the chosen shape (#138, round keys too since #434); a new shape starts from its own values again.
    val cornerSlider = ctx.slider(R.string.look_corner_rounding, KeyboardStyle.CORNER_RANGE, style.cornerSliderPct, "%") {
        host.update(host.style.copy(cornerPct = it))
    }
    val depthSlider = ctx.slider(R.string.look_depth, KeyboardStyle.DEPTH_RANGE, style.depthSliderPct, "%") {
        host.update(host.style.copy(depthPct = it))
    }
    val resetShape = ctx.button(R.string.look_reset_shape) {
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
    // Lens mode (#401), switched by the Lens tool: how far above the finger its lens is,
    // how long a key is held there for its extra characters (#682), and its speech.
    val lensOffsetSlider = ctx.slider(
        ctx.getString(R.string.lens_offset_slider), KeyboardStyle.LENS_OFFSET_RANGE, style.lensOffsetDp, " dp",
        step = KeyboardStyle.LENS_OFFSET_STEP,
    ) { host.update(host.style.copy(lensOffsetDp = it)) }
    val lensHoldSlider = ctx.slider(
        ctx.getString(R.string.lens_hold_slider), KeyboardStyle.LENS_HOLD_RANGE, style.lensHoldMs,
        shown = { ctx.getString(R.string.lens_hold_value, String.format(Locale.getDefault(), "%.1f", it / 1000f)) },
        step = KeyboardStyle.LENS_HOLD_STEP,
    ) { host.update(host.style.copy(lensHoldMs = it)) }
    val lensSpeechSwitch = ctx.switch(ctx.getString(R.string.lens_speech_switch), style.lensSpeech) {
        if (it != host.style.lensSpeech) host.update(host.style.copy(lensSpeech = it))
    }
    // The digit row of the layout chosen now (#387): each layout keeps its own setting.
    val numberRowSwitch = ctx.switch(ctx.getString(R.string.number_row_switch), style.numberRowSetting) {
        host.update(host.style.withNumberRow(it))
    }
    val legendSlider = ctx.slider(R.string.look_letter_size, KeyboardStyle.LEGEND_RANGE, style.legendPct, "%") {
        host.update(host.style.copy(legendPct = it))
    }
    // Follows the space between keys until the user moves it (#26).
    val rowGapSlider = ctx.slider(R.string.look_row_gap, KeyboardStyle.ROW_GAP_RANGE, style.rowGapShownDp, " dp") {
        host.update(host.style.withRowGap(it))
    }
    /** The size settings as [s] has them: Large keys for low vision (#386) moves them all at once. */
    fun showSize(s: KeyboardStyle) {
        heightSlider.setSlider(s.heightPct)
        legendSlider.setSlider(s.legendPct)
        rowGapSlider.setSlider(s.rowGapShownDp)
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
    val caseRow = ctx.choiceRow(KeyboardCase.entries.map { it.label(ctx) }, style.case.ordinal) {
        if (!syncing) host.update(host.style.withCase(KeyboardCase.entries[it]))
    }
    val capitalsSwitch = ctx.switch(R.string.look_capital_letters, style.uppercaseLegends) {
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

        addView(ctx.section(R.string.look_section_key_shape))
        addView(shapeGrid)
        addView(cornerSlider)
        addView(depthSlider)
        addView(resetShape)
        addView(rims.view)

        addView(ctx.section(R.string.look_section_realism))
        addView(mechanicalSwitch)
        addView(ctx.switch(R.string.look_entrance, style.entrance) { host.update(host.style.copy(entrance = it)) })
        addView(ctx.note(R.string.look_entrance_note))
        addView(ctx.subheading(R.string.look_case_heading))
        addView(caseRow)
        if (style.backdrop != Backdrop.NONE) addView(ctx.note(R.string.look_case_note))

        addView(ctx.section(R.string.look_section_accents))
        addView(ctx.switch(R.string.look_accent_keys, style.accentKeys) { host.update(host.style.copy(accentKeys = it)) })
        addView(ctx.switch(R.string.look_glow_letters, style.glowLegends) { host.update(host.style.copy(glowLegends = it)) })

        addView(ctx.section(R.string.look_section_size))
        // One switch to big keys with big letters, for poor eyesight (#386, #387): it also moves the sliders below.
        addView(lowVisionSwitch)
        addView(ctx.note(ctx.getString(R.string.low_vision_switch_note)))
        addView(numberRowSwitch)
        addView(ctx.note(ctx.getString(R.string.number_row_note)))
        addView(heightSlider)
        addView(responsiveSwitch)
        addView(ctx.note(ctx.getString(R.string.responsive_keys_note)))
        addView(ctx.slider(R.string.look_key_width, KeyboardStyle.WIDTH_RANGE, style.widthPct, "%") { host.update(host.style.copy(widthPct = it)) })
        addView(legendSlider)
        addView(ctx.slider(R.string.look_key_gap, KeyboardStyle.GAP_RANGE, style.gapDp, " dp") { host.update(host.style.copy(gapDp = it)) })
        addView(rowGapSlider)
        addView(ctx.slider(R.string.look_space_below, KeyboardStyle.SPACE_BELOW_RANGE, style.spaceBelowDp, " dp", step = KeyboardStyle.SPACE_BELOW_STEP) {
            host.update(host.style.copy(spaceBelowDp = it))
        })
        addView(ctx.note(R.string.look_space_below_note))
        addView(ctx.slider(R.string.look_key_spring, KeyboardStyle.SPRING_RANGE, style.springPct, "%") { host.update(host.style.copy(springPct = it)) })
        // Larger words in the suggestion bar (#27).
        addView(ctx.subheading(R.string.look_suggestion_size))
        addView(ctx.choiceRow(SuggestionSize.entries.map { it.label(ctx) }, style.suggestionSize.ordinal) {
            host.update(host.style.copy(suggestionSize = SuggestionSize.entries[it]))
        })
        addView(ctx.note(R.string.look_suggestion_size_note))
        // Lens mode for low vision (#401): turned on and off with the Lens tool; set here.
        addView(ctx.subheading(ctx.getString(R.string.lens_heading)))
        addView(ctx.note(ctx.getString(R.string.lens_note)))
        addView(lensOffsetSlider)
        addView(ctx.note(ctx.getString(R.string.lens_offset_note)))
        addView(lensHoldSlider)
        addView(ctx.note(ctx.getString(R.string.lens_hold_note)))
        addView(lensSpeechSwitch)
        addView(ctx.note(ctx.getString(R.string.lens_speech_note)))

        addView(ctx.section(R.string.look_section_legends))
        addView(ctx.subheading(R.string.look_font_heading))
        addView(fonts.view)
        addView(hintsSwitch)
        addView(hintsNote)
        addView(capitalsSwitch)
        addView(ctx.switch(R.string.look_blank_keys, style.blankKeys) { host.update(host.style.copy(blankKeys = it)) })
        addView(ctx.note(R.string.look_blank_keys_note))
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
    var drawn = style
    return PageContent(root) { s ->
        // The cards are drawn in the theme, shape and keycap style: redraw only when those change.
        val changed = s.theme != drawn.theme || s.shape != drawn.shape || s.accentKeys != drawn.accentKeys ||
            s.mechanical != drawn.mechanical || s.rimColor != drawn.rimColor || s.rimFinish != drawn.rimFinish
        if (changed) renderShapes(s)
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
            text = shape.label(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPaddingRelative(dp(4), dp(6), 0, dp(2))
        })
        contentDescription = shape.label(context)
        setOnClickListener { host.update(host.style.withShape(shape)) }
    }
}
