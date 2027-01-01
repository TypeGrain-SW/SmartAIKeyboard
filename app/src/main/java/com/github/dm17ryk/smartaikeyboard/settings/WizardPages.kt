package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.view.doOnLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.LogLevel
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.GithubLinks
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins479
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins480
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// The first start's wizard (#1180): five short pages, one tap for each. Which page is open and when the wizard
// opens by itself is in FirstWizard.kt; SettingsActivity shows it and handles Back.

/**
 * The page [WizardUi.page]: the steps' line, the page's own part, and at the bottom of the screen its button
 * ([PageContent.footer]), always at the same place. Nothing here turns on sending but the agree button of
 * [WizardPage.HELP].
 */
internal fun wizardPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val page = WizardUi.page
    FirstRunHelp.wizard(ctx).shown(page)
    WizardUi.pageCame()
    val part = when (page) {
        WizardPage.KEYBOARD -> keyboardPart(host)
        WizardPage.LANGUAGES -> languagesPart(host)
        WizardPage.FEEL -> feelPart(host)
        WizardPage.HELP -> helpPart(host)
        WizardPage.READY -> readyPart(host)
    }
    val content = ReadableColumn(ctx, ctx.resources.getDimensionPixelSize(R.dimen.help_step_max_width)).apply {
        addView(ctx.stepLine(WizardUi.pages.indexOf(page), WizardUi.pages.size))
        addView(part.view)
    }
    val footer = ctx.footer(part.buttons)
    if (page == WizardPage.HELP) content.afterTextIfLong(footer)
    return PageContent(
        FrameLayout(ctx).apply { addView(content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL)) },
        onStart = part.onStart,
        footer = footer,
        preview = page == WizardPage.FEEL,
        // The letters of the language just chosen, the first of those that are on.
        previewLetters = if (page == WizardPage.FEEL) LanguagesUi.languages(ctx).enabled().first() else null,
        onStyle = part.onStyle,
    )
}

/**
 * What is sent must stand before the button that agrees to it (#1180). Where the whole page does not fit the window
 * (a phone on its side, a large font), [footer] moves from the bottom of the screen to the end of the text.
 */
private fun ViewGroup.afterTextIfLong(footer: View) = doOnLayout {
    post {
        val scroll = generateSequence(parent) { it.parent }.filterIsInstance<ScrollView>().firstOrNull() ?: return@post
        if (scroll.getChildAt(0).height <= scroll.height) return@post
        (footer.parent as? ViewGroup)?.removeView(footer)
        footer.setPadding(0, footer.paddingTop, 0, footer.paddingBottom)
        addView(footer, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
}

/** One page's own part, and its buttons at the bottom of the screen, the first the main one. */
private class WizardPart(
    val view: View,
    val buttons: List<View>,
    val onStart: () -> Unit = {},
    val onStyle: (KeyboardStyle) -> Unit = {},
)

private fun SettingsHost.goTo(page: WizardPage) {
    WizardUi.go(page)
    open(SettingsPage.WIZARD)
}

/** Runs [what], a tap that changes the page, unless the page only just came ([WizardUi.settled]). */
private fun whenSettled(what: () -> Unit) {
    if (WizardUi.settled) what()
}

private fun SettingsHost.goNext() = goTo(WizardUi.next ?: WizardPage.READY)

// Page 1: turn the keyboard on and choose it. The page notices by itself when each is done.

private fun keyboardPart(host: SettingsHost): WizardPart {
    val ctx = host.activity
    val enable = ctx.wideButton(ctx.getString(R.string.wizard_keyboard_turn_on)) {
        host.turnKeyboardOn()
    }
    val choose = ctx.wideButton(ctx.getString(R.string.wizard_keyboard_choose)) {
        FirstRunHelp.showPicker(ctx)
    }
    // For those who came back from Android's list without turning it on (#1243): a tap on the name there leads here.
    val hint = ctx.bodyText("${ctx.getString(R.string.keyboard_list_switch)} ${ctx.getString(R.string.wizard_keyboard_name_note)}").apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    val enabled = ctx.doneLine(R.string.wizard_keyboard_turned_on)
    val chosen = ctx.doneLine(R.string.wizard_keyboard_chosen)
    // Until the keyboard is on, turning it on is the main thing here; Next is as easy to tap all the same.
    val next = host.nextButton()
    val main = next.look()
    val tonal = ctx.wideButton("", tonal = true) {}.look()
    fun render() {
        val on = FirstRunHelp.keyboardEnabled(ctx)
        val ready = FirstRunHelp.keyboardReady(ctx)
        if (on) WizardUi.listOpened = false
        enable.visibility = if (on) View.GONE else View.VISIBLE
        hint.visibility = if (WizardUi.listOpened) View.VISIBLE else View.GONE
        enabled.visibility = if (on) View.VISIBLE else View.GONE
        choose.visibility = if (ready) View.GONE else View.VISIBLE
        choose.isEnabled = on
        chosen.visibility = if (ready) View.VISIBLE else View.GONE
        next.wear(if (ready) main else tonal)
    }
    render()
    val view = ctx.column {
        addTop("⌨️", R.string.wizard_keyboard_title, R.string.wizard_keyboard_text)
        listOf(enable, hint, enabled, choose, chosen).forEach { addView(it, gapAbove(8)) }
        addView(ctx.note(R.string.wizard_keyboard_note), gapAbove(16))
    }
    return WizardPart(view, listOf(next), onStart = ::render)
}

// Page 2: languages. On a new phone its own languages are on already.

private fun languagesPart(host: SettingsHost): WizardPart {
    val ctx = host.activity
    val languages = LanguagesUi.languages(ctx)
    // On a new phone its own languages are on already; a keyboard in use keeps what it has.
    if (FirstRunHelp.wizard(ctx).takeLanguagesDue()) {
        if (TypingPrefs(ctx).languages == null) {
            val locales = Resources.getSystem().configuration.locales
            val wanted = languagesForPhone((0 until locales.size()).map(locales::get), languages.available().map { it.id })
            wanted.forEach { languages.setOn(it, true) }
            languages.available().filter { it.on && it.id !in wanted }.forEach { languages.setOn(it.id, false) }
            languages.setOrder(wanted)
        }
    }
    val list = ctx.column()
    // The rows keep their places while the page is open, whatever is turned on or off.
    val order = languages.available().map { it.id }
    fun render() {
        val now = languages.available().associateBy { it.id }
        val single = now.values.count { it.on } == 1
        list.removeAllViews()
        order.mapNotNull(now::get).forEach { language ->
            list.addView(ctx.wideSwitch(language.name, language.on) { on ->
                languages.setOn(language.id, on)
                list.post(::render)
            }.apply { isEnabled = !(language.on && single) })
        }
        if (single) now.values.first { it.on }.let { list.addView(ctx.note(ctx.getString(R.string.languages_last, ctx.languageInText(it.id)))) }
    }
    render()
    val view = ctx.column {
        addTop("🌐", R.string.wizard_languages_title, R.string.wizard_languages_text)
        addView(list, gapAbove(8))
        addView(ctx.note(R.string.wizard_languages_note), gapAbove(8))
    }
    return WizardPart(view, listOf(host.nextButton()))
}

// Page 3: sound, vibration, key size, skin; the live keyboard under the page shows them. Its defaults are on already.

/** The key sizes offered: the smaller, the standard and the larger one, in percent. */
internal val WIZARD_SIZES = listOf(85, 100, 115)

/** The skins offered, after the standard look: only ones in the phone's own fonts, so a pick downloads nothing. */
internal val WIZARD_SKINS: List<Skin> = listOf(Skins480.SPACE_MISSION, Skins479.PINK_CRYSTAL, Skins479.SMOKED_AMBER, Skins480.INDUSTRIAL)

private fun feelPart(host: SettingsHost): WizardPart {
    val ctx = host.activity
    val sound = SoundPrefs(ctx)

    val cards = (listOf<Skin?>(null) + WIZARD_SKINS).associateWith { ctx.wizardSkinCard(it, host) }
    fun mark(style: KeyboardStyle) = cards.forEach { (skin, card) ->
        val on = if (skin == null) style.isStandardLook() else style.wears(skin)
        card.background = ctx.outline(if (on) MaterialColors.getColor(card, androidx.appcompat.R.attr.colorPrimary) else OUTLINE, if (on) 2 else 1)
        card.isSelected = on
    }
    mark(host.style)
    val view = ctx.column {
        addTop(null, R.string.wizard_feel_title, R.string.wizard_feel_text)
        addView(ctx.wideSwitch(ctx.getString(R.string.wizard_feel_sound), sound.volumePct > 0) {
            // Turned off and on again here, a strength set earlier comes back.
            if (!it) WizardUi.volumeBefore = sound.volumePct
            sound.volumePct = if (it) WizardUi.volumeBefore.takeIf { v -> v > 0 } ?: SoundPrefs.DEFAULT_VOLUME else 0
        })
        addView(ctx.wideSwitch(ctx.getString(R.string.wizard_feel_vibration), host.style.hapticPct > 0) {
            if (!it) WizardUi.hapticBefore = host.style.hapticPct
            val on = WizardUi.hapticBefore.takeIf { v -> v > 0 } ?: KeyboardStyle().hapticPct
            host.update(host.style.copy(hapticPct = if (it) on else 0))
        })
        addView(ctx.subheading(R.string.wizard_feel_size))
        val sizes = intArrayOf(R.string.wizard_feel_size_small, R.string.wizard_feel_size_standard, R.string.wizard_feel_size_large)
        // A height set elsewhere to another value has no button chosen (-1): a tap on any of them sets its size.
        addView(ctx.choiceRow(sizes, WIZARD_SIZES.indexOf(host.style.heightPct)) { host.update(host.style.copy(heightPct = WIZARD_SIZES[it])) })
        addView(ctx.subheading(R.string.wizard_feel_skin))
        addView(HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(ctx).apply {
                cards.values.forEach { addView(it, LinearLayout.LayoutParams(ctx.dp(SKIN_CARD_DP), MATCH_PARENT).apply { marginEnd = ctx.dp(10) }) }
            })
        })
        addView(ctx.note(R.string.wizard_feel_note), gapAbove(8))
    }
    return WizardPart(view, listOf(host.nextButton()), onStyle = ::mark)
}

/** The look of a new install: no skin, the first theme. */
private fun KeyboardStyle.isStandardLook(): Boolean = skin.isEmpty() && theme.id == KeyboardStyle().theme.id

/** This style in the look of a new install; the size, vibration and all that is not the look stay. */
internal fun KeyboardStyle.withStandardLook(): KeyboardStyle {
    val new = KeyboardStyle()
    return withShape(new.shape).copy(
        cornerPct = new.cornerPct, theme = new.theme, skin = new.skin, outline = new.outline, effects = new.effects, deck = new.deck,
        font = new.font, legendWeight = new.legendWeight, legendItalic = new.legendItalic,
        uppercaseLegends = new.uppercaseLegends, letterStyle = new.letterStyle,
        case = new.case, backdrop = new.backdrop, rimColor = new.rimColor, rimFinish = new.rimFinish,
    )
}

private fun Context.wizardSkinCard(skin: Skin?, host: SettingsHost): View = column {
    val name = getString(skin?.name ?: R.string.wizard_feel_skin_standard)
    val look = if (skin == null) StylePrefs.shown(this@wizardSkinCard, KeyboardStyle()) else KeyboardStyle().withSkin(skin)
    setPadding(dp(6), dp(6), dp(6), dp(6))
    addView(skinSample(skin, look), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    addView(TextView(context).apply {
        text = name
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPaddingRelative(dp(4), dp(6), 0, dp(2))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    })
    contentDescription = name
    isFocusable = true
    setOnClickListener { host.update(if (skin == null) host.style.withStandardLook() else host.style.withSkin(skin)) }
    accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = Button::class.java.name
        }
    }
}

// Page 4: help the keyboard. A consent: what is sent stands before the button, nothing is ticked, and only the button agrees.

private fun HelpKind.title(): Int = when (this) {
    HelpKind.CRASHES -> R.string.wizard_help_crashes
    HelpKind.STATS -> R.string.wizard_help_stats
    HelpKind.WORDS -> R.string.wizard_help_words
}

private fun HelpKind.text(): Int = when (this) {
    HelpKind.CRASHES -> R.string.wizard_help_crashes_text
    HelpKind.STATS -> R.string.wizard_help_stats_text
    HelpKind.WORDS -> R.string.wizard_help_words_text
}

private fun helpPart(host: SettingsHost): WizardPart {
    val ctx = host.activity
    // Google Play saying the user is too young turns off what was on (#451), as Help & feedback does.
    AgeGate.enforce(ctx)
    val age = AgeGate.minAge(ctx)
    val open = HelpKind.entries.filter { !WizardConsents.isOn(ctx, it) }
    // A page with no boxes has no Choose to go back from.
    if (WizardConsents.blocked(ctx) || open.isEmpty()) WizardUi.choosing = false
    if (WizardConsents.blocked(ctx)) {
        // Too young, as said before or by Google Play: nothing is asked. The answer is changed in Help & feedback.
        val view = ctx.column {
            addTop(null, R.string.wizard_help_title, null)
            addView(ctx.bodyText(ctx.getString(ageNote(AgeGate.state(ctx)), age)))
        }
        return WizardPart(view, listOf(host.nextButton()))
    }
    if (open.isEmpty()) {
        val view = ctx.column {
            addTop(null, R.string.wizard_help_title, null)
            addView(ctx.bodyText(ctx.helpIntro(choosing = false)))
            HelpKind.entries.forEach { addView(ctx.helpCard(it, on = true), gapAbove(8)) }
            addView(ctx.detailsButton(), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        return WizardPart(view, listOf(host.nextButton()))
    }
    val choosing = WizardUi.choosing
    val agree = ctx.wideButton(ctx.getString(if (choosing) R.string.wizard_help_agree_ticked else R.string.wizard_help_agree, age)) {
        // A second tap on the Next of the page before lands here: it must neither agree nor say no.
        whenSettled {
            WizardConsents.agree(ctx, if (choosing) WizardUi.ticked.toSet() else open.toSet())
            host.goNext()
        }
    }
    val notNow = ctx.wideButton(ctx.getString(R.string.wizard_help_not_now), tonal = true) {
        whenSettled {
            WizardConsents.notNow(ctx)
            host.goNext()
        }
    }
    val view = ctx.column {
        // No sign here: the whole text should be seen at once.
        addTop(null, R.string.wizard_help_title, null)
        addView(ctx.bodyText(ctx.helpIntro(choosing)))
        if (choosing) {
            addBoxes(ctx, open) { agree.isEnabled = WizardUi.ticked.isNotEmpty() }
        } else {
            HelpKind.entries.forEach { addView(ctx.helpCard(it, on = it !in open), gapAbove(8)) }
        }
        addView(ctx.cardText(R.string.logs_model), gapAbove(8))
        addView(ctx.cardText(R.string.wizard_help_note), gapAbove(8))
        addView(LinearLayout(ctx).apply {
            if (!choosing) addView(ctx.textButton(ctx.getString(R.string.wizard_help_choose)) {
                whenSettled {
                    WizardUi.choosing = true
                    host.open(SettingsPage.WIZARD)
                }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(ctx.detailsButton(), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }, gapAbove(4))
        if (choosing) addView(ctx.textButton(ctx.getString(R.string.wizard_help_younger, age)) {
            whenSettled {
                WizardConsents.younger(ctx)
                host.goNext()
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
    return WizardPart(view, listOf(agree, notNow))
}

/** A box for each of [open], none ticked until the user ticks it; the corrected words only on top of the stats. */
private fun LinearLayout.addBoxes(ctx: Context, open: List<HelpKind>, changed: () -> Unit) {
    val boxes = HashMap<HelpKind, MaterialCheckBox>()
    fun wordsAllowed() = HelpKind.STATS !in open || HelpKind.STATS in WizardUi.ticked
    fun follow() {
        boxes[HelpKind.WORDS]?.let { words ->
            words.isEnabled = wordsAllowed()
            if (!wordsAllowed()) words.isChecked = false
        }
        changed()
    }
    HelpKind.entries.forEach { kind ->
        if (kind !in open) {
            addView(ctx.helpCard(kind, on = true), gapAbove(8))
            return@forEach
        }
        val box = MaterialCheckBox(ctx).apply {
            text = ctx.getString(kind.title())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, Typeface.BOLD)
            isChecked = kind in WizardUi.ticked
            setOnCheckedChangeListener { _, on ->
                if (on) WizardUi.ticked += kind else WizardUi.ticked -= kind
                follow()
            }
        }
        boxes[kind] = box
        addView(ctx.column {
            background = ctx.outline()
            setPaddingRelative(ctx.dp(12), 0, ctx.dp(12), ctx.dp(8))
            addView(box, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(ctx.cardText(kind.text()))
            if (kind == HelpKind.WORDS && HelpKind.STATS in open) addView(ctx.cardText(R.string.wizard_help_words_need_stats))
        }, gapAbove(8))
    }
    follow()
}

/** One of the three things in short: its name, what it sends and what it never sends. */
private fun Context.helpCard(kind: HelpKind, on: Boolean): View = column {
    background = outline()
    setPaddingRelative(dp(12), dp(8), dp(12), dp(10))
    addView(TextView(context).apply {
        text = getString(kind.title())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTypeface(typeface, Typeface.BOLD)
    })
    if (on) addView(cardText(R.string.wizard_help_on).apply { text = getString(R.string.wizard_help_on).let { "✓ $it" } })
    addView(cardText(kind.text()))
}

private fun Context.cardText(@StringRes text: Int) = TextView(this).apply {
    this.text = getString(text)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
    setPadding(0, dp(2), 0, 0)
}

private fun Activity.detailsButton() = textButton(getString(R.string.wizard_help_details)) { showHelpDetails() }

/**
 * The first text of the help page. It says that nothing is sent before the user agrees only where that is so: not with
 * a kind already on (marked on its card or in its place among the boxes), nor with Debug mode's full log going out,
 * which it names whatever else is on.
 */
internal fun Context.helpIntro(choosing: Boolean): String {
    val on = HelpKind.entries.count { WizardConsents.isOn(this, it) }
    val full = LogLevel.FULL in RelayLogs.sentLevels(this)
    if (on == 0) {
        return getString(
            when {
                full -> R.string.wizard_help_intro_debug_on
                choosing -> R.string.wizard_help_choose_intro
                else -> R.string.wizard_help_intro
            },
        )
    }
    val kinds = getString(if (on == HelpKind.entries.size) R.string.wizard_help_all_on else R.string.wizard_help_intro_some_on)
    return if (full) "$kinds ${getString(R.string.wizard_help_intro_also_debug)}" else kinds
}

/** All details: the full texts the switches' own dialogs show in Help & feedback, unchanged, and the policy. */
private fun Activity.showHelpDetails() {
    val text = SpannableStringBuilder()
    fun part(@StringRes title: Int, body: String) {
        if (text.isNotEmpty()) text.append("\n\n\n")
        val from = text.length
        text.append(getString(title))
        text.setSpan(StyleSpan(Typeface.BOLD), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.append("\n\n").append(body)
    }
    part(R.string.crash_relay_auto_switch, getString(R.string.crash_relay_consent_text) + "\n\n" + getString(R.string.crash_relay_auto_note))
    part(R.string.logs_stats_switch, getString(R.string.logs_stats_consent_text))
    part(R.string.logs_words_switch, getString(R.string.logs_words_consent_text))
    part(R.string.logs_section, getString(R.string.logs_model) + "\n\n" + getString(R.string.logs_access))
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.wizard_help_details)
        .setMessage(text)
        .setPositiveButton(R.string.common_done, null)
        .setNeutralButton(R.string.help_us_privacy) { _, _ -> openInTab(GithubLinks.PRIVACY_POLICY) }
        .show()
}

// Page 5: done, with a field to try the keyboard and what is on.

private fun readyPart(host: SettingsHost): WizardPart {
    val ctx = host.activity
    val setUp = ctx.column {
        addView(ctx.bodyText(ctx.getString(R.string.wizard_ready_not_keyboard)))
        addView(ctx.wideButton(ctx.getString(R.string.wizard_ready_turn_on), tonal = true) { whenSettled { host.goTo(WizardPage.KEYBOARD) } }, gapAbove(0))
    }
    val field = EditText(ctx).typedText().apply { hint = ctx.getString(R.string.wizard_ready_try) }
    var tried = false
    fun render() {
        val ready = FirstRunHelp.keyboardReady(ctx)
        setUp.visibility = if (ready) View.GONE else View.VISIBLE
        if (ready && !tried) {
            tried = true
            field.tryAtOnce()
        }
    }
    render()
    val view = ctx.column {
        addTop("🎉", R.string.wizard_ready_title, null, signFromHeightDp = READY_SIGN_FROM_HEIGHT_DP)
        addView(setUp)
        addView(field, gapAbove(8))
        val names = LanguagesUi.languages(ctx).available().filter { it.on }.joinToString(", ") { it.name }
        addView(ctx.bodyText(ctx.getString(R.string.wizard_ready_languages, names)), gapAbove(16))
        if (RelayLogs.available) addView(ctx.bodyText(ctx.sentLine()))
    }
    return WizardPart(view, listOf(ctx.wideButton(ctx.getString(R.string.common_done)) { whenSettled { host.closeWizard() } }), onStart = ::render)
}

/**
 * The cursor stands in the field and the keyboard comes up by itself. Not in a short window, where it would cover what
 * the page says, and not under a screen reader, which starts at the title.
 */
private fun EditText.tryAtOnce() {
    val reader = context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled
    if (reader || resources.configuration.screenHeightDp < SIGN_FROM_HEIGHT_DP) return
    post {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }
}

/** What is sent from now on, Debug mode's full log included, or that nothing is. */
internal fun Context.sentLine(): String {
    val on = HelpKind.entries.filter { WizardConsents.isOn(this, it) }.map {
        getString(when (it) {
            HelpKind.CRASHES -> R.string.wizard_ready_name_crashes
            HelpKind.STATS -> R.string.wizard_ready_name_stats
            HelpKind.WORDS -> R.string.wizard_ready_name_words
        })
    }
    val kinds = if (on.isEmpty()) null else getString(R.string.wizard_ready_sent, on.joinToString(", "))
    val debug = if (LogLevel.FULL in RelayLogs.sentLevels(this)) getString(R.string.wizard_ready_debug_on) else null
    return listOfNotNull(kinds, debug).joinToString(" ").ifEmpty { getString(R.string.wizard_ready_not_sent) }
}

// The parts every page is made of.

/** The page's sign (not in a short window, where the text needs the room), its title and what it is about. */
private fun LinearLayout.addTop(sign: String?, @StringRes title: Int, @StringRes text: Int?, signFromHeightDp: Int = SIGN_FROM_HEIGHT_DP) {
    if (sign != null && resources.configuration.screenHeightDp >= signFromHeightDp) {
        addView(TextView(context).apply {
            this.text = sign
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 28f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(MaterialColors.getColor(this@addTop, com.google.android.material.R.attr.colorSecondaryContainer))
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(context.dp(56), context.dp(56)).apply { bottomMargin = context.dp(12) })
    }
    val heading = context.title(title).apply {
        setPadding(0, 0, 0, context.dp(4))
        ViewCompat.setAccessibilityHeading(this, true)
    }
    addView(heading)
    if (text != null) addView(context.bodyText(context.getString(text)))
    // A screen reader starts each page at its title.
    heading.post { heading.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
}

/** The steps as a line of [count] parts, those up to [index] filled; read out as "Step 2 of 5". */
private fun Context.stepLine(index: Int, count: Int): View = LinearLayout(this).apply {
    contentDescription = getString(R.string.wizard_step, index + 1, count)
    isFocusable = true
    setPadding(0, dp(4), 0, dp(16))
    val done = MaterialColors.getColor(this@stepLine, androidx.appcompat.R.attr.colorPrimary, OUTLINE)
    repeat(count) { i ->
        addView(View(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(2).toFloat()
                setColor(if (i <= index) done else OUTLINE)
            }
        }, LinearLayout.LayoutParams(0, dp(4), 1f).apply { if (i > 0) marginStart = dp(6) })
    }
}

/** A button's fill and text color, to give a button another one's. */
private fun MaterialButton.look(): Pair<ColorStateList?, ColorStateList> = backgroundTintList to textColors

private fun MaterialButton.wear(look: Pair<ColorStateList?, ColorStateList>) {
    backgroundTintList = look.first
    setTextColor(look.second)
}

private fun SettingsHost.nextButton(): MaterialButton = activity.wideButton(activity.getString(R.string.wizard_next)) { whenSettled { goNext() } }

/** A large button; [tonal] ones are as large and as readable, without the main one's color. */
private fun Context.wideButton(text: String, tonal: Boolean = false, onClick: () -> Unit): MaterialButton {
    val button = if (tonal) MaterialButton(this, null, com.google.android.material.R.attr.materialButtonTonalStyle) else MaterialButton(this)
    return button.apply {
        this.text = text
        isAllCaps = false
        minHeight = dp(56)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setOnClickListener { onClick() }
    }
}

private fun Context.wideSwitch(label: String, on: Boolean, changed: (Boolean) -> Unit) = switch(label, on, changed).apply {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    minHeight = dp(52)
    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
}

/** A step that is done, said aloud when it appears. */
private fun Context.doneLine(@StringRes text: Int) = bodyText(getString(text).let { "✓ $it" }).apply {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    setTypeface(typeface, Typeface.BOLD)
    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
}

private fun LinearLayout.gapAbove(dp: Int) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = context.dp(dp) }

/**
 * The page's [buttons] under the scrolling part, in the same column width: one over the other, the main one first,
 * or side by side in a wide window, the main one at the end. All are equally large.
 */
private fun Context.footer(buttons: List<View>): View {
    val beside = buttons.size > 1 && resources.configuration.screenWidthDp >= BESIDE_FROM_WIDTH_DP
    val column = ReadableColumn(this, resources.getDimensionPixelSize(R.dimen.help_step_max_width)).apply {
        if (beside) {
            addView(LinearLayout(context).apply {
                buttons.reversed().forEachIndexed { i, button ->
                    addView(button, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { if (i > 0) marginStart = dp(12) })
                }
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        } else {
            buttons.forEach { addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        }
    }
    return FrameLayout(this).apply {
        setPadding(dp(PAGE_SIDE_DP), dp(8), dp(PAGE_SIDE_DP), dp(8))
        addView(column, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
    }
}

private const val SKIN_CARD_DP = 148

/** The window's height from which a page has its sign. */
private const val SIGN_FROM_HEIGHT_DP = 600

/** The same for the last page, where the keyboard comes up under its text. */
private const val READY_SIGN_FROM_HEIGHT_DP = 800

/** The window's width from which two buttons stand side by side. */
private const val BESIDE_FROM_WIDTH_DP = 600

/** For how long a button that changes the page takes no tap after its page came. */
internal const val SETTLE_MS = 500L
