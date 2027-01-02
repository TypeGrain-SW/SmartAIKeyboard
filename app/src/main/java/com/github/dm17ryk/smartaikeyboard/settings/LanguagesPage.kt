package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.text.BidiFormatter
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.widget.doAfterTextChanged
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.ime.LanguageChoice
import com.github.dm17ryk.smartaikeyboard.translate.LanguageSearch
import com.google.android.material.materialswitch.MaterialSwitch

// Settings > Languages (#476): which languages are on the keyboard, their order and the layout of each.
// It reads and writes KeyboardLanguages; the keyboard takes a change the next time it shows.

/** Which language's page is open; kept in the screen's saved state, for a process stopped meanwhile. */
object LanguagesUi {
    var open: String? = null

    /** The installed packs the tests put in place of the phone's. */
    internal var packs: (() -> List<PackSource>)? = null

    /** The downloads the tests put in place of the app's. */
    internal var work: LanguagePackWork? = null

    fun save(out: Bundle) = out.putString(KEY_OPEN, open)

    fun restore(saved: Bundle?) {
        if (open == null) open = saved?.getString(KEY_OPEN)
    }

    internal fun work(ctx: Context) = work ?: LanguagePackWork.of(ctx)

    internal fun languages(ctx: Context) = KeyboardLanguages(ctx, packs ?: work(ctx)::packs)

    private const val KEY_OPEN = "open_language"
}

fun languagesPage(host: SettingsHost): PageContent {
    val screen = LanguagesScreen(host)
    return PageContent(screen.root, onStart = screen::render)
}

private class LanguagesScreen(private val host: SettingsHost) {
    private val ctx = host.activity
    private val languages = LanguagesUi.languages(ctx)
    private var query = ""
    private val list = ctx.column()

    /** What can be downloaded; empty while there is no catalogue to ask. */
    private val offers = LanguageOffers(host, LanguagesUi.work(ctx), ::render)

    /** The rows as last drawn, so a moved or switched language keeps the screen reader's focus. */
    private val rows = mutableMapOf<String, View>()

    private val search = EditText(ctx).typedText().apply {
        hint = ctx.getString(R.string.packs_search_hint)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        doAfterTextChanged { query = it?.toString().orEmpty(); render() }
    }

    val root: View = ctx.column {
        addView(ctx.note(R.string.languages_intro))
        addView(search, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(list, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(offers.root, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    init {
        render()
    }

    fun render() {
        val all = languages.available()
        search.visibility = if (all.size + offers.count(all) >= SEARCH_FROM || query.isNotEmpty()) View.VISIBLE else View.GONE
        val byId = all.associateBy { it.id }
        val found = LanguageSearch.filter(query, all.map { it.id }) { id ->
            byId.getValue(id).let { listOf(it.name, it.englishName, ctx.languageLabel(id)) }
        }.map(byId::getValue)
        val on = all.filter { it.on }
        list.removeAllViews()
        rows.clear()
        offers.render(all, query)
        if (found.isEmpty() && offers.shown == 0) list.addView(ctx.note(ctx.getString(R.string.translate_search_none, query.trim())))
        section(R.string.languages_on, found.filter { it.on }) { language ->
            LanguagePlace(on.indexOf(language), on.size, movable = query.isBlank())
        }
        on.singleOrNull()?.let { list.addView(ctx.note(ctx.getString(R.string.languages_last, ctx.languageInText(it.id)))) }
        // Only where it makes a difference (#981): two languages of one alphabet are on.
        if (query.isBlank() && languages.canShare()) {
            list.addView(ctx.switch(R.string.languages_shared, languages.sharedPage) { languages.sharedPage = it })
            list.addView(ctx.note(R.string.languages_shared_note))
        }
        section(R.string.languages_off, found.filter { !it.on }) { null }
    }

    private fun section(title: Int, languages: List<LanguageChoice>, place: (LanguageChoice) -> LanguagePlace?) {
        if (languages.isEmpty()) return
        list.addView(ctx.section(title))
        for (language in languages) {
            val row = ctx.languageRow(language, place(language), ::act)
            rows[language.id] = row
            list.addView(row, navRowParams(ctx))
        }
    }

    private fun act(id: String, action: LanguageAction) {
        when (action) {
            LanguageAction.OPEN -> {
                LanguagesUi.open = id
                return host.open(SettingsPage.LANGUAGE)
            }
            LanguageAction.ON -> languages.setOn(id, true)
            LanguageAction.OFF -> languages.setOn(id, false)
            LanguageAction.UP -> move(id, -1)
            LanguageAction.DOWN -> move(id, 1)
        }
        render()
        // The screen reader stays on the language, now in its new place, and reads its new state.
        root.post { rows[id]?.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
    }

    private fun move(id: String, by: Int) {
        val order = languages.available().filter { it.on }.map { it.id }.toMutableList()
        val from = order.indexOf(id)
        if (from < 0 || from + by !in order.indices) return
        order.add(from + by, order.removeAt(from))
        languages.setOrder(order)
    }

    private companion object {
        /** From this many languages on, the list has a search field. */
        const val SEARCH_FROM = 10
    }
}

/** Where a language that is on stands: [index] of [count]; [movable] false in search results, which are not the order. */
private data class LanguagePlace(val index: Int, val count: Int, val movable: Boolean)

private enum class LanguageAction { OPEN, ON, OFF, UP, DOWN }

/**
 * A language's row: ↑ and ↓ when it is on ([place]), its name, its layout and what the keyboard can do in
 * it, and a switch. A tap opens the language's page. A screen reader reads the row as one, "Off" or
 * "On, 2 of 3", with Move up and Move down among its actions; the switch is a stop of its own.
 */
private fun Context.languageRow(language: LanguageChoice, place: LanguagePlace?, onAction: (String, LanguageAction) -> Unit): View =
    LinearLayout(this).apply {
        val id = language.id
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(4), dp(4), dp(8), dp(4))
        minimumHeight = dp(ROW_MIN_HEIGHT_DP)
        background = outline()
        foreground = TypedValue().let {
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
            context.getDrawable(it.resourceId)
        }
        val up = place != null && place.movable && place.index > 0
        val down = place != null && place.movable && place.index < place.count - 1
        if (up || down) addView(column {
            addView(rowArrow("↑", up) { onAction(id, LanguageAction.UP) }, LinearLayout.LayoutParams(dp(ARROW_DP), dp(ARROW_DP)))
            addView(rowArrow("↓", down) { onAction(id, LanguageAction.DOWN) }, LinearLayout.LayoutParams(dp(ARROW_DP), dp(ARROW_DP)))
        })
        val details = languageDetails(language)
        val words = getString(if (language.dictionary) R.string.languages_full else R.string.languages_layout_only)
        addView(column {
            addView(TextView(context).apply {
                text = language.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            })
            for (line in listOf(details, words)) addView(TextView(context).apply {
                text = line
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                alpha = 0.75f
            })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(if (up || down) 4 else 12); marginEnd = dp(8) })
        addView(MaterialSwitch(context).apply {
            isChecked = language.on
            isEnabled = place == null || place.count > 1
            contentDescription = getString(R.string.languages_switch, languageLabel(id))
            setOnCheckedChangeListener { _, on -> onAction(id, if (on) LanguageAction.ON else LanguageAction.OFF) }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

        contentDescription = "${language.name}. $details. $words"
        ViewCompat.setStateDescription(
            this,
            if (place != null) getString(R.string.languages_state_on, place.index + 1, place.count) else getString(R.string.languages_state_off),
        )
        setOnClickListener { onAction(id, LanguageAction.OPEN) }
        ViewCompat.replaceAccessibilityAction(this, AccessibilityActionCompat.ACTION_CLICK, getString(R.string.languages_open), null)
        if (up) ViewCompat.addAccessibilityAction(this, getString(R.string.toolbar_buttons_move_up)) { _, _ -> onAction(id, LanguageAction.UP); true }
        if (down) ViewCompat.addAccessibilityAction(this, getString(R.string.toolbar_buttons_move_down)) { _, _ -> onAction(id, LanguageAction.DOWN); true }
        isFocusable = true
    }

/** "Russian · ЙЦУКЕН": the language's name in the page's language, unless that is its own name, and its layout. */
private fun Context.languageDetails(language: LanguageChoice): String {
    // Each part is wrapped for the page's direction: "QWERTY" after a Hebrew name stays after it.
    val bidi = BidiFormatter.getInstance(resources.configuration.locales[0])
    val name = languageLabel(language.id).takeIf { !it.equals(language.name, ignoreCase = true) }
    return listOfNotNull(name, layoutTitle(language.layoutName)).joinToString(" · ") { bidi.unicodeWrap(it) }
}

private fun Context.layoutTitle(name: String?): String = name ?: getString(R.string.language_layout_standard)

/** One language: on or off, its layout with the keys drawn, and whether the keyboard has words for it. */
fun languagePage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val languages = LanguagesUi.languages(ctx)
    val work = LanguagesUi.work(ctx)
    // Restored without a language, or its pack went away: the list.
    val id = LanguagesUi.open?.takeIf { open -> languages.available().any { it.id == open } } ?: return languagesPage(host)
    val root = ctx.column()

    fun render() {
        val all = languages.available()
        val language = all.first { it.id == id }
        // Read each time: an update or a removal of its pack may have changed them.
        val layouts = languages.layouts(id)
        val last = language.on && all.count { it.on } == 1
        val label = ctx.languageLabel(id)
        val preview = LayoutPreview(ctx)
        fun show(layout: String) { preview.page = layouts.first { it.layout == layout }.spec }
        root.removeAllViews()
        with(root) {
            addView(ctx.title(language.name))
            addView(ctx.switch(ctx.getString(R.string.languages_switch, label), language.on) { on ->
                languages.setOn(id, on)
                post { render() }
            }.apply { isEnabled = !last })
            if (last) {
                addView(ctx.note(ctx.getString(R.string.languages_last, ctx.languageInText(id))))
                addLink(host.linkTo(SettingsPage.LANGUAGES))
            }
            addView(ctx.section(R.string.language_layout_section))
            val names = layouts.map { ctx.layoutTitle(it.layoutName) }
            if (layouts.size > 1) {
                addView(ctx.choiceRow(names, layouts.indexOfFirst { it.layout == language.layout }) { i ->
                    languages.setLayout(id, layouts[i].layout)
                    show(layouts[i].layout)
                })
            } else {
                addView(ctx.subheading(names.single()))
                addView(ctx.note(R.string.language_layout_one))
            }
            show(language.layout)
            addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
            addView(ctx.section(R.string.language_words_section))
            addView(ctx.subheading(if (language.dictionary) R.string.languages_full else R.string.languages_layout_only))
            addView(ctx.note(if (language.dictionary) R.string.language_full_note else R.string.language_layout_only_note))
            addPack(host, work, id, last)
        }
    }
    render()
    work.listenWhile(root) { job ->
        // Its pack was removed and the language with it: back to the list.
        if (job == null) if (languages.available().any { it.id == id }) render() else host.open(SettingsPage.LANGUAGES)
    }
    return PageContent(root)
}

/** Move up or Move down, for a finger: a screen reader has them as the row's actions instead. */
private fun Context.rowArrow(glyph: String, enabled: Boolean, onClick: () -> Unit) = TextView(this).apply {
    text = glyph
    gravity = Gravity.CENTER
    setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
    background = TypedValue().let {
        context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true)
        context.getDrawable(it.resourceId)
    }
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    // Greyed at the end of the list, where its tap does nothing and does not open the language.
    setOnClickListener { onClick() }
    isEnabled = enabled
    alpha = if (enabled) 1f else DISABLED_ALPHA
}

private const val ROW_MIN_HEIGHT_DP = 64
private const val ARROW_DP = 48
private const val DISABLED_ALPHA = 0.25f
