package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.view.View
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.StylePanelLogic.Target
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.llm.StyleGroup
import com.github.dm17ryk.smartaikeyboard.settings.label
import com.github.dm17ryk.smartaikeyboard.translate.LanguageSearch
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
import com.github.dm17ryk.smartaikeyboard.ui.DropMenuView
import com.github.dm17ryk.smartaikeyboard.ui.OldPhoneIcons
import com.github.dm17ryk.smartaikeyboard.ui.StylePanelView
import com.github.dm17ryk.smartaikeyboard.ui.StylePanelView.Menu
import com.github.dm17ryk.smartaikeyboard.ui.TranslateInputBar

/**
 * The two drop-down menus of the Fix & style panel (#207): the answer language, with the search of the
 * Translate menus (#198), and the grouped style menu ([StyleMenu]). A pick goes to [onTarget] or
 * [onStyle]; the panel's controller keeps the choices. The search is typed on the keys, into
 * [inputBar], never into the app's field, as in the Translate panel.
 */
class StylePanelMenus(private val context: Context, private val view: StylePanelView, private val host: Host) {

    /** What the menus need from the keyboard service. */
    interface Host {
        /** Shows the keys with [inputBar] above them; until [stopTyping], keys type the search. */
        fun startTyping()
        /** Puts the panel back in place of the keys, as it was. */
        fun stopTyping()
        fun feedback(v: View)
    }

    var targets = listOf(StylePanelLogic.SAME_LANGUAGE)
    var currentTarget: () -> Target = { StylePanelLogic.SAME_LANGUAGE }
    var currentStyle: () -> Style = { Style.DEFAULT }
    /** "Your own" (#328) is the current choice, not [currentStyle]. */
    var currentOwn: () -> Boolean = { false }
    var onTarget: (Target) -> Unit = {}
    var onStyle: (Style) -> Unit = {}
    var onOwn: () -> Unit = {}

    /** The keys type into the language search, through [inputBar]. */
    var searching = false
        private set
    private var query = ""
    private var shownTargets = emptyList<Target>()
    private var styleRows = emptyList<StyleMenu.Row>()
    private var matches = emptyList<Target>()

    val inputBar = TranslateInputBar(context).also { b ->
        b.onCancel = { endSearch(keepQuery = false) }
        b.onDone = { endSearch(keepQuery = true) }
        b.onMatch = { i -> pickMatch(i) }
        b.feedback = { host.feedback(it) }
    }

    init {
        view.onMenuButton = { which -> toggle(which) }
        view.menu.onClose = { close() }
        view.menu.onPick = { i -> pick(i) }
        view.menu.onSearch = { startSearch() }
        view.menu.onSearchClear = { query = ""; showLanguages() }
    }

    /** The menu closes; the search ends without a word to the service (the panel is going away, or it is shown). */
    fun close() {
        searching = false
        query = ""
        view.hideMenu()
    }

    /** Back: ends the search (back to the list), or closes the open menu. False when there was nothing to close. */
    fun back(): Boolean = when {
        searching -> { endSearch(keepQuery = false); true }
        view.openMenu != null -> { close(); true }
        else -> false
    }

    private fun toggle(which: Menu) {
        if (view.openMenu == which) return close()
        query = ""
        if (which == Menu.LANGUAGE) showLanguages() else showStyles()
    }

    // ------------------------------------------------------------------ the language menu

    private fun showLanguages() {
        shownTargets = StylePanelLogic.searchTargets(targets, query) { languageName(context, it) }
        val current = currentTarget()
        view.menu.show(
            context.getString(R.string.style_menu_language),
            shownTargets.map { DropMenuView.Line(menuLabel(it)) },
            shownTargets.indexOf(current),
            query,
        )
        view.showMenu(Menu.LANGUAGE)
    }

    /** "🇷🇺  Русский · Russian"; Same language as it is. */
    private fun menuLabel(t: Target): String {
        val code = t.code ?: return context.getString(R.string.ai_lang_same)
        val english = languageName(context, code)
        val name = if (t.label.equals(english, ignoreCase = true)) t.label else "${t.label} · $english"
        return "${OldPhoneIcons.shown(TranslateLogic.flag(code))}  $name"
    }

    // ------------------------------------------------------------------ the style menu

    private fun showStyles() {
        styleRows = StyleMenu.rows()
        var underLanguage = false
        val lines = styleRows.map { row ->
            when (row) {
                is StyleMenu.Row.Heading -> {
                    underLanguage = false
                    DropMenuView.Line(groupTitle(row.group), heading = true)
                }
                is StyleMenu.Row.Language -> {
                    underLanguage = true
                    DropMenuView.Line("${OldPhoneIcons.shown(TranslateLogic.flag(row.code))}  ${TranslateLogic.nativeName(row.code)}", heading = true)
                }
                is StyleMenu.Row.Item -> DropMenuView.Line(row.style.label(context), indent = underLanguage)
                StyleMenu.Row.Own -> DropMenuView.Line(context.getString(R.string.style_own_menu))
            }
        }
        val current = if (currentOwn()) StyleMenu.Row.Own else StyleMenu.Row.Item(currentStyle())
        view.menu.show(context.getString(R.string.style_menu_style), lines, styleRows.indexOf(current), null)
        view.showMenu(Menu.STYLE)
    }

    private fun groupTitle(group: StyleGroup) = context.getString(
        when (group) {
            StyleGroup.BASIC -> R.string.style_group_basic
            StyleGroup.TONE -> R.string.style_group_tone
            StyleGroup.FUN -> R.string.style_group_fun
            StyleGroup.SLANG -> R.string.style_group_slang
        }
    )

    private fun pick(index: Int) {
        when (view.openMenu) {
            Menu.LANGUAGE -> shownTargets.getOrNull(index)?.let { close(); onTarget(it) }
            Menu.STYLE -> when (val row = styleRows.getOrNull(index)) {
                is StyleMenu.Row.Item -> { close(); onStyle(row.style) }
                StyleMenu.Row.Own -> { close(); onOwn() }
                else -> Unit
            }
            null -> Unit
        }
    }

    // ------------------------------------------------------------------ the search (#198)

    private fun startSearch() {
        if (searching) return
        searching = true
        showSearch()
        host.startTyping()
    }

    private fun showSearch() {
        matches = if (query.isBlank()) emptyList()
        else StylePanelLogic.searchTargets(targets, query) { languageName(context, it) }.filter { it.code != null }.take(MAX_MATCHES)
        inputBar.showSearch(
            query,
            matches.map { "${OldPhoneIcons.shown(TranslateLogic.flag(it.code!!))} ${it.label}" },
            matches.map { menuLabel(it) },
        )
    }

    /** A key typed while the search is on: it edits the query. */
    fun type(text: String) = edit { it + text }

    fun backspace() = edit { TranslateLogic.backspace(it) }

    fun deleteWord() = edit { TranslateLogic.deleteWord(it) }

    /** Done or Enter: back to the list, filtered by the query. */
    fun doneTyping() = endSearch(keepQuery = true)

    private fun edit(change: (String) -> String) {
        if (!searching) return
        query = change(query).take(LanguageSearch.MAX_QUERY)
        showSearch()
    }

    private fun endSearch(keepQuery: Boolean) {
        if (!searching) return
        searching = false
        if (!keepQuery) query = ""
        host.stopTyping()
        showLanguages()
    }

    private fun pickMatch(index: Int) {
        val t = matches.getOrNull(index) ?: return
        if (!searching) return
        searching = false
        query = ""
        host.stopTyping()
        view.hideMenu()
        onTarget(t)
    }

    private companion object {
        /** The most languages the search line offers; Done shows them all. */
        const val MAX_MATCHES = 12
    }
}
