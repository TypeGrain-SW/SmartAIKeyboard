package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.text.BidiFormatter
import android.view.View
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.ClipKeep
import com.github.dm17ryk.smartaikeyboard.ime.ClipPastes
import com.github.dm17ryk.smartaikeyboard.ime.ClipTime
import com.github.dm17ryk.smartaikeyboard.ime.ClipStore
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardModes
import com.github.dm17ryk.smartaikeyboard.ime.ScreenTurn
import com.github.dm17ryk.smartaikeyboard.layout.SplitLayout
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardWindow
import com.github.dm17ryk.smartaikeyboard.ime.StartLanguage
import com.github.dm17ryk.smartaikeyboard.layout.CurrencyKey
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch

// Pages about how typing feels and behaves: sound and vibration, typing helpers, autocorrect.

fun vibrationPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val style = host.style
    val root = ctx.column {
        addSoundSection(host)

        addView(ctx.section(R.string.vibration_title))
        addView(ctx.slider(R.string.vibration_title, KeyboardStyle.HAPTIC_RANGE, style.hapticPct, "%") { host.update(host.style.copy(hapticPct = it)) })
        addView(ctx.note(R.string.vibration_note))
        addView(ctx.switch(R.string.vibration_release, style.releaseHaptic) { host.update(host.style.copy(releaseHaptic = it)) })
        addView(ctx.note(R.string.vibration_try))

        addView(ctx.section(R.string.vibration_space_section))
        val spaceSlider = ctx.slider(R.string.vibration_space, KeyboardStyle.HAPTIC_RANGE, style.spaceHapticPct, "%") {
            host.update(host.style.copy(spaceHapticPct = it))
        }.apply { visibility = if (style.spaceHapticOwn) View.VISIBLE else View.GONE }
        addView(ctx.switch(R.string.vibration_space_own, style.spaceHapticOwn) {
            spaceSlider.visibility = if (it) View.VISIBLE else View.GONE
            host.update(host.style.copy(spaceHapticOwn = it))
        })
        addView(spaceSlider)
        addView(ctx.note(R.string.vibration_space_note))

        addView(ctx.section(R.string.vibration_ticks_section))
        addView(ctx.switch(R.string.vibration_tick_cursor, style.cursorTicks) { host.update(host.style.copy(cursorTicks = it)) })
        addView(ctx.note(R.string.vibration_tick_cursor_note))
        addView(ctx.switch(R.string.vibration_tick_delete, style.deleteTicks) { host.update(host.style.copy(deleteTicks = it)) })
        addView(ctx.note(R.string.vibration_tick_delete_note))
    }
    return PageContent(root)
}

fun typingPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val style = host.style
    val root = ctx.column {
        addView(ctx.section(R.string.typing_section))
        addView(ctx.switch(R.string.typing_auto_caps, style.autoCaps) { host.update(host.style.copy(autoCaps = it)) })
        addCapitalizeNames(ctx)
        addView(ctx.switch(R.string.typing_double_space, style.doubleSpacePeriod) { host.update(host.style.copy(doubleSpacePeriod = it)) })
        addView(ctx.switch(R.string.typing_space_cursor, style.spaceCursor) { host.update(host.style.copy(spaceCursor = it)) })
        addFasterDelete(host)
        addView(ctx.switch(R.string.typing_key_preview, style.keyPreview) { host.update(host.style.copy(keyPreview = it)) })
        addLongPressByUse(ctx)
        addLongPressTime(host)
        addSpaceKeys(host)
        addAutoSpace(ctx)
        addCurrencyKey(ctx)
        addStartLanguage(ctx)
        addKeyboardMode(ctx)
        addIncognito(ctx)
        addClipboard(ctx)
        addToolbar(host)
    }
    return PageContent(root)
}

/** A held Delete speeds up from letters to words to sentences (#407); the keyboard reads it at each press. */
private fun LinearLayout.addFasterDelete(host: SettingsHost) {
    val ctx = host.activity
    addView(ctx.switch(ctx.getString(R.string.faster_delete), host.style.fasterDelete) { host.update(host.style.copy(fasterDelete = it)) })
    addView(ctx.note(ctx.getString(R.string.faster_delete_note)))
}

/** Proper nouns get their capital letter (#370); the keyboard reads it each time it shows. */
private fun LinearLayout.addCapitalizeNames(ctx: Context) {
    val prefs = TypingPrefs(ctx)
    addView(ctx.switch(ctx.getString(R.string.capitalize_names), prefs.capitalizeNames) { prefs.capitalizeNames = it })
    addView(ctx.note(ctx.getString(R.string.capitalize_names_note)))
}

/** The long-press option picked most comes first (#120); the keyboard reads it at each long press. */
private fun LinearLayout.addLongPressByUse(ctx: Context) {
    val prefs = TypingPrefs(ctx)
    addView(ctx.switch(ctx.getString(R.string.long_press_by_use), prefs.longPressByUse) { prefs.longPressByUse = it })
    addView(ctx.note(ctx.getString(R.string.long_press_by_use_note)))
}

/**
 * How long a key is held before it counts as a long press (#39): the letters' pop-up and the space bar's
 * cursor hold. The keyboard reads it at each press, so the live keyboard below follows at once.
 */
private fun LinearLayout.addLongPressTime(host: SettingsHost) {
    val ctx = host.activity
    val unit = " " + ctx.getString(R.string.long_press_time_unit)
    addView(ctx.slider(ctx.getString(R.string.long_press_time), KeyboardStyle.LONG_PRESS_RANGE, host.style.longPressMs, unit,
        step = KeyboardStyle.LONG_PRESS_STEP) { host.update(host.style.copy(longPressMs = it)) })
    addView(ctx.note(ctx.getString(R.string.long_press_time_note)))
}

/** The comma and period keys beside the space bar (#119): each on or off; the live keyboard below shows it. */
private fun LinearLayout.addSpaceKeys(host: SettingsHost) {
    val ctx = host.activity
    addView(ctx.section(ctx.getString(R.string.space_keys_section)))
    addView(ctx.switch(ctx.getString(R.string.comma_key_switch), host.style.commaKey) { host.update(host.style.copy(commaKey = it)) })
    addView(ctx.switch(ctx.getString(R.string.period_key_switch), host.style.periodKey) { host.update(host.style.copy(periodKey = it)) })
    addView(ctx.note(ctx.getString(R.string.space_keys_note)))
}

/**
 * The spaces the keyboard adds by itself (#40): after a comma (with ; ! ?), after a period, after a picked
 * suggestion. The keyboard reads them each time it shows.
 */
private fun LinearLayout.addAutoSpace(ctx: Context) {
    val prefs = TypingPrefs(ctx)
    addView(ctx.section(ctx.getString(R.string.auto_space_section)))
    addView(ctx.switch(ctx.getString(R.string.auto_space_comma), prefs.spaceAfterComma) { prefs.spaceAfterComma = it })
    addView(ctx.switch(ctx.getString(R.string.auto_space_period), prefs.spaceAfterPeriod) { prefs.spaceAfterPeriod = it })
    addView(ctx.switch(ctx.getString(R.string.auto_space_pick), prefs.spaceAfterPick) { prefs.spaceAfterPick = it })
    addView(ctx.note(ctx.getString(R.string.auto_space_note)))
}

/**
 * The 123 page's currency key (#41): Automatic, the keyboard language picks the sign, or One sign, a
 * sign picked from [CurrencyKey.CHOICES]. The keyboard reads it each time it builds the 123 page.
 */
private fun LinearLayout.addCurrencyKey(ctx: Context) {
    val prefs = TypingPrefs(ctx)
    val kept = prefs.currencyKey
    // Each letter page (#981) with the sign Automatic gives it on this phone. Each name is wrapped for the
    // page's direction, so the sign after it stays after it (a Hebrew name in an English note too).
    val bidi = BidiFormatter.getInstance()
    val bySign = KeyboardLanguages(ctx).pages().joinToString(" · ") { lang ->
        bidi.unicodeWrap(lang.nameOrLabel()) + " " + CurrencyKey.sign(ctx, null, lang.id)
    }
    val automaticNote = ctx.getString(R.string.currency_key_automatic_note, bySign)
    val fixedNote = ctx.getString(R.string.currency_key_fixed_note)
    val explain = ctx.note(if (kept == null) automaticNote else fixedNote)
    // Shown picked before one is kept: the sign the phone's own language gives.
    val shown = kept ?: CurrencyKey.sign(ctx, null, ctx.resources.configuration.locales[0].language)
    val signs = CurrencyKey.CHOICES
    val signRow = ctx.choiceRow(signs, signs.indexOf(shown).coerceAtLeast(0)) { i -> prefs.currencyKey = signs[i] }.apply {
        // Seven one-sign buttons share the row: no button's least width or side padding pushes it off the page.
        for (i in 0 until childCount) {
            (getChildAt(i) as? MaterialButton)?.apply {
                minWidth = 0
                minimumWidth = 0
                setPaddingRelative(0, paddingTop, 0, paddingBottom)
            }
        }
        visibility = if (kept != null) View.VISIBLE else View.GONE
    }
    val modes = listOf(R.string.currency_key_automatic, R.string.currency_key_fixed).map(ctx::getString)
    addView(ctx.section(ctx.getString(R.string.currency_key_section)))
    addView(ctx.choiceRow(modes, if (kept == null) 0 else 1) { i ->
        val fixed = i == 1
        prefs.currencyKey = if (fixed) signs[signRow.indexOfChild(signRow.findViewById(signRow.checkedButtonId)).coerceAtLeast(0)] else null
        explain.text = if (fixed) fixedNote else automaticNote
        signRow.visibility = if (fixed) View.VISIBLE else View.GONE
    })
    addView(explain)
    addView(signRow)
    addView(ctx.note(ctx.getString(R.string.currency_key_note)))
}

/** Incognito (#36): the same switch as the Incognito tool on the keyboard. */
private fun LinearLayout.addIncognito(ctx: Context) {
    val prefs = TypingPrefs(ctx)
    addView(ctx.section(R.string.typing_privacy_section))
    addView(ctx.switch(R.string.tool_incognito, prefs.incognito) { prefs.incognito = it })
    addView(ctx.note(R.string.typing_incognito_note))
}

/** The keyboard's mode (#1123), one choice for the screen upright and one for sideways, as in the tools panel. */
private fun LinearLayout.addKeyboardMode(ctx: Context) {
    val prefs = TypingPrefs(ctx)
    val screen = KeyboardWindow.area(ctx)
    val density = ctx.resources.displayMetrics.density
    addView(ctx.section(R.string.typing_mode_section))
    for (turn in ScreenTurn.entries) {
        addView(ctx.subheading(if (turn == ScreenTurn.UPRIGHT) R.string.typing_mode_upright else R.string.typing_mode_sideways))
        // The same screen held the other way is as wide as it is high now: Split is there only where it fits.
        val width = (if (turn == ScreenTurn.UPRIGHT) minOf(screen.widthPx, screen.heightPx) else maxOf(screen.widthPx, screen.heightPx)) / density
        val modes = KeyboardModes.offered(width)
        val shown = KeyboardModes.shown(prefs.keyboardMode(turn), width)
        addView(ctx.choiceRow(modes.map { it.label(ctx) }, modes.indexOf(shown)) { i -> prefs.setKeyboardMode(turn, modes[i]) })
    }
    addView(ctx.note(R.string.typing_mode_note))
    if (!SplitLayout.fits(maxOf(screen.widthPx, screen.heightPx) / density)) return
    addView(ctx.slider(R.string.split_gap, SplitLayout.GAP_RANGE, prefs.split.gapPct, "%", SplitLayout.GAP_STEP) { prefs.split = prefs.split.copy(gapPct = it) })
    addView(ctx.switch(R.string.split_double_middle, prefs.split.doubleMiddle) { prefs.split = prefs.split.copy(doubleMiddle = it) })
    addView(ctx.note(R.string.split_note))
}

/**
 * The bar above the keys (#160): which tools are on it and in what order (#24), then tools behind the
 * grid button, or always on the bar.
 */
private fun LinearLayout.addToolbar(host: SettingsHost) {
    val ctx = host.activity
    val prefs = TypingPrefs(ctx)
    val buttons = SettingsPage.TOOLBAR_BUTTONS
    addView(ctx.section(R.string.typing_toolbar_section))
    addView(
        ctx.navRow(buttons.glyph, ctx.getString(buttons.titleRes), toolbarButtonsSummary(ctx)) { host.open(buttons) },
        navRowParams(ctx),
    )
    addView(ctx.switch(R.string.typing_group_tools, prefs.groupTools) { prefs.groupTools = it })
    addView(ctx.note(R.string.typing_group_tools_note))
    addView(ctx.switch(ctx.getString(R.string.separate_redo), prefs.separateRedo) { prefs.separateRedo = it })
}

/** The clipboard history (#22): on or off, and how long unpinned copies stay. */
private fun LinearLayout.addClipboard(ctx: Context) {
    val prefs = TypingPrefs(ctx)
    val keeps = ClipKeep.entries
    val keepRow = ctx.choiceRow(keeps.map { it.label(ctx) }, keeps.indexOf(prefs.clipboardKeep)) { i ->
        prefs.clipboardKeep = keeps[i] // the keyboard reschedules its expiry when it sees this change
        ClipStore.prune(ctx, System.currentTimeMillis(), keeps[i].ms) // copies already past the new time go now
    }.apply { visibility = if (prefs.clipboardHistory) View.VISIBLE else View.GONE }
    val availability = ctx.note(if (prefs.clipboardHistory) R.string.clip_chip_history else R.string.clip_chip_no_history)
    addView(ctx.section(R.string.tool_clipboard))
    addView(ctx.switch(R.string.typing_clipboard_history, prefs.clipboardHistory) { on ->
        availability.setText(if (on) R.string.clip_chip_history else R.string.clip_chip_no_history)
        prefs.clipboardHistory = on
        keepRow.visibility = if (on) View.VISIBLE else View.GONE
        if (!on) ClipStore.forgetHistory(ctx) // turning it off erases what was kept, pinned items too
    })
    addView(keepRow)
    addView(ctx.note(R.string.typing_clipboard_note))
    addClipChip(ctx, prefs, availability)
}

private fun LinearLayout.addClipChip(ctx: Context, prefs: TypingPrefs, availability: View) {
    val limits = ctx.column {
        visibility = if (prefs.clipChip) View.VISIBLE else View.GONE
        addView(ctx.subheading(R.string.clip_chip_pastes))
        val pastes = ClipPastes.entries
        addView(ctx.clipChoices(pastes.map { it.label(ctx) }, pastes.indexOf(prefs.clipPastes)) {
            prefs.clipPastes = pastes[it]
        })
        addView(ctx.subheading(R.string.clip_chip_time))
        val times = ClipTime.entries
        addView(ctx.clipChoices(times.map { it.label(ctx) }, times.indexOf(prefs.clipTime)) {
            prefs.clipTime = times[it]
        })
        addView(ctx.note(R.string.clip_chip_note))
        addView(availability)
    }
    addView(ctx.switch(R.string.clip_chip_switch, prefs.clipChip) { on ->
        prefs.clipChip = on
        limits.visibility = if (on) View.VISIBLE else View.GONE
    })
    addView(limits)
}

/** Five choices fit side by side with less horizontal padding than a three-way row. */
private fun Context.clipChoices(labels: List<String>, selected: Int, pick: (Int) -> Unit) =
    choiceRow(labels, selected, pick).apply {
        for (i in 0 until childCount) getChildAt(i).apply {
            setPadding(dp(2), paddingTop, dp(2), paddingBottom)
        }
    }

/** Which language the keyboard opens in (#147): each app's own, the last used, or always one. */
private fun LinearLayout.addStartLanguage(ctx: Context) {
    val prefs = TypingPrefs(ctx)
    val modes = StartLanguage.entries
    // A page that languages share (#981) goes by the first of them, so it is one choice.
    val languages = KeyboardLanguages(ctx).pages()
    val explain = ctx.note(prefs.startLanguage.description(ctx))
    val fixedIndex = languages.indexOfFirst { it.types(prefs.fixedLanguage) }.coerceAtLeast(0)
    val fixedRow = ctx.choiceRow(languages.map { it.nameOrLabel() }, fixedIndex) { i ->
        prefs.fixedLanguage = languages[i].id
    }.apply { visibility = if (prefs.startLanguage == StartLanguage.FIXED) View.VISIBLE else View.GONE }
    addView(ctx.section(R.string.typing_language_section))
    addView(ctx.choiceRow(modes.map { it.label(ctx) }, prefs.startLanguage.ordinal) { i ->
        prefs.startLanguage = modes[i]
        explain.text = modes[i].description(ctx)
        fixedRow.visibility = if (modes[i] == StartLanguage.FIXED) View.VISIBLE else View.GONE
        // "Always one" needs a language from the start: the one shown selected.
        if (modes[i] == StartLanguage.FIXED && prefs.fixedLanguage == null) prefs.fixedLanguage = languages.getOrNull(fixedIndex)?.id
    })
    addView(explain)
    addView(fixedRow)
    addView(ctx.note(R.string.typing_language_note))
}

fun autocorrectPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val prefs = TypingPrefs(ctx)
    val strengths = AutocorrectStrength.entries
    val explain = ctx.note(prefs.autocorrect.descriptionRes)
    val root = ctx.column {
        addView(ctx.section(R.string.typing_autocorrect_section))
        addView(ctx.note(R.string.typing_autocorrect_note))
        addView(ctx.choiceRow(strengths.map { it.titleRes }.toIntArray(), prefs.autocorrect.ordinal) { i ->
            prefs.autocorrect = strengths[i]
            explain.setText(strengths[i].descriptionRes)
        })
        addView(explain)

        addView(ctx.section(R.string.typing_suggestions_section))
        addView(ctx.switch(R.string.typing_personal, prefs.personalSuggestions) { prefs.personalSuggestions = it })
        addView(ctx.note(R.string.typing_personal_note))
        addView(ctx.switch(R.string.typing_emoji, prefs.emojiSuggestions) { prefs.emojiSuggestions = it })
        addView(ctx.note(R.string.typing_emoji_note))
        // One switch for both ways (#288): the two offers come from one table.
        addView(ctx.switch(ctx.getString(R.string.emoticons_switch), prefs.emoticons) { prefs.emoticons = it })
        addView(ctx.note(ctx.getString(R.string.emoticons_switch_note)))
        // Rude words (#907): for adults, asked each time it is turned on. Off until the answer.
        lateinit var rude: MaterialSwitch
        rude = ctx.switch(R.string.rude_words_switch, prefs.offerRudeWords) { on ->
            if (!on) prefs.offerRudeWords = false
            else ctx.askAdult { adult -> if (adult) prefs.offerRudeWords = true else rude.isChecked = false }
        }
        addView(rude)
        addView(ctx.note(R.string.rude_words_note))

        // The spelling and punctuation check (#126).
        addView(ctx.section(ctx.getString(R.string.text_check_title)))
        val checkModes = TextCheckMode.entries
        val checkTitles = checkModes.map {
            ctx.getString(if (it == TextCheckMode.OFF) R.string.text_check_off else R.string.text_check_suggest)
        }
        addView(ctx.choiceRow(checkTitles, prefs.textCheck.ordinal) { i -> prefs.textCheck = checkModes[i] })
        addView(ctx.note(ctx.getString(R.string.text_check_note)))
    }
    return PageContent(root)
}
