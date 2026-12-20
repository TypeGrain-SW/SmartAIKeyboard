package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.text.BidiFormatter
import android.view.View
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.ClipKeep
import com.github.dm17ryk.smartaikeyboard.ime.ClipStore
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.ime.StartLanguage
import com.github.dm17ryk.smartaikeyboard.layout.CurrencyKey
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.google.android.material.button.MaterialButton

// Pages about how typing feels and behaves: sound and vibration, typing helpers, autocorrect.

/** The assets folder of the neural models (#489, AssetSource's): bundled in debug builds only for now. */
private const val NEURAL_ASSETS = "nlm"

fun vibrationPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val style = host.style
    val root = ctx.column {
        addSoundSection(host)

        addView(ctx.section("Vibration"))
        addView(ctx.slider("Vibration", KeyboardStyle.HAPTIC_RANGE, style.hapticPct, "%") { host.update(host.style.copy(hapticPct = it)) })
        addView(ctx.note("0% turns all keyboard vibration off, including the space bar and ticks below. Bigger keys vibrate deeper, like a real switch."))
        addView(ctx.switch("Vibrate on key release too", style.releaseHaptic) { host.update(host.style.copy(releaseHaptic = it)) })
        addView(ctx.note("Press the keys below to feel it."))

        addView(ctx.section("Space bar"))
        val spaceSlider = ctx.slider("Space bar vibration", KeyboardStyle.HAPTIC_RANGE, style.spaceHapticPct, "%") {
            host.update(host.style.copy(spaceHapticPct = it))
        }.apply { visibility = if (style.spaceHapticOwn) View.VISIBLE else View.GONE }
        addView(ctx.switch("Own strength for the space bar", style.spaceHapticOwn) {
            spaceSlider.visibility = if (it) View.VISIBLE else View.GONE
            host.update(host.style.copy(spaceHapticOwn = it))
        })
        addView(spaceSlider)
        addView(ctx.note("Off: the space bar follows the key vibration above. 0% keeps the space bar silent."))

        addView(ctx.section("Ticks"))
        addView(ctx.switch("Tick while moving the cursor", style.cursorTicks) { host.update(host.style.copy(cursorTicks = it)) })
        addView(ctx.note("Hold the space bar and slide to feel a light tick for each character or line the cursor moves."))
        addView(ctx.switch("Tick while deleting", style.deleteTicks) { host.update(host.style.copy(deleteTicks = it)) })
        addView(ctx.note("Hold Delete, or slide left on it to select words to delete, or up for sentences. With Shift on, Delete deletes forward."))
    }
    return PageContent(root)
}

fun typingPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val style = host.style
    val root = ctx.column {
        addView(ctx.section("Typing"))
        addView(ctx.switch("Capitalize the start of sentences", style.autoCaps) { host.update(host.style.copy(autoCaps = it)) })
        addCapitalizeNames(ctx)
        addView(ctx.switch("Double space types a period", style.doubleSpacePeriod) { host.update(host.style.copy(doubleSpacePeriod = it)) })
        addView(ctx.switch("Hold space and slide to move the cursor", style.spaceCursor) { host.update(host.style.copy(spaceCursor = it)) })
        addFasterDelete(host)
        addView(ctx.switch("Enlarged letter while pressing", style.keyPreview) { host.update(host.style.copy(keyPreview = it)) })
        addLongPressByUse(ctx)
        addLongPressTime(host)
        addSpaceKeys(host)
        addAutoSpace(ctx)
        addCurrencyKey(ctx)
        addStartLanguage(ctx)
        addOneHanded(ctx)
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
    // Each keyboard language with the sign Automatic gives it on this phone. Each name is wrapped for the
    // page's direction, so the sign after it stays after it (a Hebrew name in an English note too).
    val bidi = BidiFormatter.getInstance()
    val bySign = KeyboardLanguage.all(ctx).joinToString(" · ") { lang ->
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
    addView(ctx.section("Privacy"))
    addView(ctx.switch("Incognito", prefs.incognito) { prefs.incognito = it })
    addView(ctx.note(
        "While it is on, nothing you type is learned and new copies are not kept in the clipboard history. " +
            "Also the Incognito tool in the tools panel."
    ))
}

/** One-handed mode (#30): off, or the keys docked to the left or right. */
private fun LinearLayout.addOneHanded(ctx: Context) {
    val prefs = TypingPrefs(ctx)
    val modes = OneHandedMode.entries
    addView(ctx.section("One-handed mode"))
    addView(ctx.choiceRow(modes.map { it.title }, modes.indexOf(prefs.oneHanded)) { i -> prefs.oneHanded = modes[i] })
    addView(ctx.note("Narrower keys at one side of the screen, for typing with one thumb. The buttons beside them move the keys to the other side or back to full width. Also in the tools panel."))
}

/**
 * The bar above the keys (#160): which tools are on it and in what order (#24), then tools behind the
 * grid button, or always on the bar.
 */
private fun LinearLayout.addToolbar(host: SettingsHost) {
    val ctx = host.activity
    val prefs = TypingPrefs(ctx)
    val buttons = SettingsPage.TOOLBAR_BUTTONS
    addView(ctx.section("Toolbar"))
    addView(
        ctx.navRow(buttons.glyph, ctx.getString(buttons.titleRes), toolbarButtonsSummary(ctx)) { host.open(buttons) },
        navRowParams(ctx),
    )
    addView(ctx.switch("Group the tools", prefs.groupTools) { prefs.groupTools = it })
    addView(ctx.note(
        "On: the bar above the keys shows a grid button; tap it to see your tools. While you type, " +
            "the suggestions and the grid share the bar. Off: your pinned tools are always on the bar."
    ))
    addView(ctx.switch(ctx.getString(R.string.separate_redo), prefs.separateRedo) { prefs.separateRedo = it })
}

/** The clipboard history (#22): on or off, and how long unpinned copies stay. */
private fun LinearLayout.addClipboard(ctx: Context) {
    val prefs = TypingPrefs(ctx)
    val keeps = ClipKeep.entries
    val keepRow = ctx.choiceRow(keeps.map { it.title }, keeps.indexOf(prefs.clipboardKeep)) { i ->
        prefs.clipboardKeep = keeps[i] // the keyboard reschedules its expiry when it sees this change
        ClipStore.prune(ctx, System.currentTimeMillis(), keeps[i].ms) // copies already past the new time go now
    }.apply { visibility = if (prefs.clipboardHistory) View.VISIBLE else View.GONE }
    addView(ctx.section("Clipboard"))
    addView(ctx.switch("Keep a clipboard history", prefs.clipboardHistory) { on ->
        prefs.clipboardHistory = on
        keepRow.visibility = if (on) View.VISIBLE else View.GONE
        if (!on) ClipStore.forget(ctx) // turning it off erases what was kept, pinned items too
    })
    addView(keepRow)
    addView(ctx.note(
        "Copied texts show in the Clipboard tool for the time chosen above; pinned ones stay until you remove them. " +
            "The history stays on the phone and is left out of backups. Copies marked as sensitive, such as passwords " +
            "from a password manager, are never kept."
    ))
}

/** Which language the keyboard opens in (#147): each app's own, the last used, or always one. */
private fun LinearLayout.addStartLanguage(ctx: Context) {
    val prefs = TypingPrefs(ctx)
    val modes = StartLanguage.entries
    val languages = KeyboardLanguage.all(ctx)
    val explain = ctx.note(prefs.startLanguage.description)
    val fixedIndex = languages.indexOfFirst { it.id == prefs.fixedLanguage }.coerceAtLeast(0)
    val fixedRow = ctx.choiceRow(languages.map { it.nameOrLabel() }, fixedIndex) { i ->
        prefs.fixedLanguage = languages[i].id
    }.apply { visibility = if (prefs.startLanguage == StartLanguage.FIXED) View.VISIBLE else View.GONE }
    addView(ctx.section("Language"))
    addView(ctx.choiceRow(modes.map { it.title }, prefs.startLanguage.ordinal) { i ->
        prefs.startLanguage = modes[i]
        explain.text = modes[i].description
        fixedRow.visibility = if (modes[i] == StartLanguage.FIXED) View.VISIBLE else View.GONE
        // "Always one" needs a language from the start: the one shown selected.
        if (modes[i] == StartLanguage.FIXED && prefs.fixedLanguage == null) prefs.fixedLanguage = languages.getOrNull(fixedIndex)?.id
    })
    addView(explain)
    addView(fixedRow)
    addView(ctx.note("Private fields, such as passwords, are never remembered."))
}

fun autocorrectPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val prefs = TypingPrefs(ctx)
    val strengths = AutocorrectStrength.entries
    val explain = ctx.note(prefs.autocorrect.description)
    val root = ctx.column {
        addView(ctx.section("Autocorrect"))
        addView(ctx.note("When you finish a word with space or punctuation, the keyboard may replace it with the word you most likely meant. Press Delete right after to get back what you typed."))
        addView(ctx.choiceRow(strengths.map { it.title }, prefs.autocorrect.ordinal) { i ->
            prefs.autocorrect = strengths[i]
            explain.text = strengths[i].description
        })
        addView(explain)

        addView(ctx.section("Suggestions"))
        // Only where the app has a neural model (#489): debug builds for now.
        if (!ctx.assets.list(NEURAL_ASSETS).isNullOrEmpty()) {
            addView(ctx.switch(ctx.getString(R.string.neural_predictions), prefs.neuralPredictions) { prefs.neuralPredictions = it })
            addView(ctx.note(ctx.getString(R.string.neural_predictions_note)))
        }
        addView(ctx.switch("Personal suggestions", prefs.personalSuggestions) { prefs.personalSuggestions = it })
        addView(ctx.note("Use what was learned from your typing: the words and phrases you use most and the typos you usually make. Off: only the dictionary and your saved words count."))
        addView(ctx.switch("Emoji suggestions", prefs.emojiSuggestions) { prefs.emojiSuggestions = it })
        addView(ctx.note("Shows an emoji for the word you type, at the right of the suggestions. Tap it before the space to put it in place of the word, or after the space to add it after the word."))
        // One switch for both ways (#288): the two offers come from one table.
        addView(ctx.switch(ctx.getString(R.string.emoticons_switch), prefs.emoticons) { prefs.emoticons = it })
        addView(ctx.note(ctx.getString(R.string.emoticons_switch_note)))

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
