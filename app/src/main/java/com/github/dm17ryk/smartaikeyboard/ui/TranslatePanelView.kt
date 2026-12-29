package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

/**
 * The Translate panel shown in place of the keys (#149). At the top the From and To pickers (flag and
 * name) with the swap button between them and the engine chip (Fast or AI); then the text to translate,
 * the answer as it comes, a Download row when a language pack is missing (with the Wi-Fi only switch), and
 * a status line; at the bottom ABC, Type, Copy and Use. A picker opens its language menu in the middle of
 * the panel, with a search field over it (#198). The pickers and the switch are the shared panel controls
 * (#236). The panel only shows things; TranslatePanelController decides.
 */
class TranslatePanelView(context: Context) : LinearLayout(context) {

    var onAbc: () -> Unit = {}
    var onFrom: () -> Unit = {}
    var onTo: () -> Unit = {}
    var onSwap: () -> Unit = {}
    var onEngine: () -> Unit = {}
    var onType: () -> Unit = {}
    var onCopy: () -> Unit = {}
    var onUse: () -> Unit = {}
    var onStop: () -> Unit = {}
    var onDownload: () -> Unit = {}
    var onWifiOnly: () -> Unit = {}
    /** Report this result (#676): only for an answer of the AI model. */
    var onReport: () -> Unit = {}
    /** A line of the open menu, by its index in the list given to [showMenu]. */
    var onMenuPick: (Int) -> Unit = {}
    var onMenuClose: () -> Unit = {}
    /** The menu's search field was tapped: the keys type the query (#198). */
    var onMenuSearch: () -> Unit = {}
    var onMenuSearchClear: () -> Unit = {}
    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    private var textColor = 0xFFE0E0E0.toInt()
    private var hintColor = 0xFF9E9E9E.toInt()
    private var accent = 0xFF4FC3F7.toInt()
    private var accentText = 0xFF000000.toInt()

    private val from = picker(context.getString(R.string.translate_from_desc)) { onFrom() }
    private val to = picker(context.getString(R.string.translate_to_desc)) { onTo() }
    /** The picker tapped last: its outline shows its menu is open (#236). */
    private var tappedPicker: DropDownButton? = null
    private val swap = ImageView(context).apply {
        setImageResource(R.drawable.ic_tr_swap)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = context.getString(R.string.translate_swap_desc)
        isFocusable = false
        setOnClickListener { feedback(it); onSwap() }
    }
    private val engine = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding(dp(10), 0, dp(10), 0)
        maxLines = 1
        isFocusable = false
        setOnClickListener { feedback(it); onEngine() }
    }

    private val source = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(12), dp(4), dp(12), dp(4))
    }
    private val divider = View(context)
    private val answer = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setPadding(dp(12), dp(6), dp(12), dp(6))
    }
    private var answerIsHint = true
    private val answerScroll = ScrollView(context).apply {
        overScrollMode = OVER_SCROLL_NEVER
        addView(answer, ViewGroup.LayoutParams(MATCH, WRAP))
    }
    private val download = barButton(context.getString(R.string.translate_download), context.getString(R.string.translate_download_desc)) { onDownload() }
        .apply {
            // Two languages' label is whole next to the Wi-Fi switch: on two lines, smaller in a large font (#883).
            maxLines = 2
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                setAutoSizeTextTypeUniformWithConfiguration(DOWNLOAD_MIN_SP, DOWNLOAD_SP, 1, TypedValue.COMPLEX_UNIT_SP)
            }
        }
    /** On: downloads wait for Wi-Fi; off: they may use mobile data (#236: a switch, not a "✓" chip). */
    private val wifiOnly = PanelSwitch(context, context.getString(R.string.translate_wifi_only), context.getString(R.string.translate_wifi_only_desc)).also { s ->
        s.onChange = { onWifiOnly() }
        s.feedback = { feedback(it) }
    }
    private val downloadRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
        addView(download, LayoutParams(0, MATCH, 1f))
        addView(wifiOnly, LayoutParams(WRAP, MATCH))
    }
    private val content = LinearLayout(context).apply {
        orientation = VERTICAL
        addView(source, LayoutParams(MATCH, WRAP))
        addView(divider, LayoutParams(MATCH, 1).apply { setMargins(dp(12), 0, dp(12), 0) })
        addView(answerScroll, LayoutParams(MATCH, 0, 1f))
        addView(downloadRow, LayoutParams(MATCH, dp(ROW_DP)))
    }

    private val menuTitle = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding(dp(12), 0, dp(12), 0)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
    }
    private val menuDone = barButton(context.getString(R.string.menu_close), context.getString(R.string.menu_close_desc)) { onMenuClose() }
    /** Looks like a text field; the keys type into it through the typing line, never into the app's field. */
    private val menuSearch = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        textAlignment = TEXT_ALIGNMENT_VIEW_START
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPaddingRelative(dp(10), 0, dp(10), 0)
        contentDescription = context.getString(R.string.translate_search_desc)
        isFocusable = false
        setOnClickListener { feedback(it); onMenuSearch() }
    }
    private val menuSearchClear = barButton("✕", context.getString(R.string.translate_search_clear)) { onMenuSearchClear() }
    private var menuQuery = ""
    private val menuList = LinearLayout(context).apply { orientation = VERTICAL }
    private val menuRows = ArrayList<TextView>()
    private val menu = LinearLayout(context).apply {
        orientation = VERTICAL
        visibility = GONE
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(menuTitle, LayoutParams(WRAP, MATCH))
            addView(menuSearch, LayoutParams(0, MATCH, 1f).apply { setMargins(0, dp(4), 0, dp(4)) })
            addView(menuSearchClear, LayoutParams(WRAP, MATCH))
            addView(menuDone, LayoutParams(WRAP, MATCH))
        }, LayoutParams(MATCH, dp(MENU_HEADER_DP)))
        addView(ScrollView(context).apply {
            overScrollMode = OVER_SCROLL_NEVER
            addView(menuList, ViewGroup.LayoutParams(MATCH, WRAP))
        }, LayoutParams(MATCH, 0, 1f))
    }

    private val status = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setPadding(dp(12), 0, dp(12), 0)
        gravity = Gravity.CENTER_VERTICAL
    }
    private val resultArea = ResultArea(context, FrameLayout(context).apply {
        addView(content, FrameLayout.LayoutParams(MATCH, MATCH))
        addView(menu, FrameLayout.LayoutParams(MATCH, MATCH))
    }, status).also { r ->
        r.onReport = { onReport() }
        r.feedback = { feedback(it) }
    }
    private var reportable = false
    private var google = false

    private val abc = AbcButton(context) { feedback(it); onAbc() }
    private val stop = barButton(context.getString(R.string.panel_stop), context.getString(R.string.translate_stop_desc)) { onStop() }
    private val type = barButton(context.getString(R.string.translate_type), context.getString(R.string.translate_type_desc)) { onType() }
    private val copy = barButton(context.getString(R.string.undo_menu_copy), context.getString(R.string.translate_copy_desc)) { onCopy() }
    private val use = barButton(context.getString(R.string.translate_use), context.getString(R.string.translate_use_desc)) { onUse() }
        .apply { typeface = Typeface.DEFAULT_BOLD }

    init {
        orientation = VERTICAL
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
            addView(from, LayoutParams(0, MATCH, 1f))
            addView(swap, LayoutParams(dp(44), MATCH))
            addView(to, LayoutParams(0, MATCH, 1f))
            addView(engine, LayoutParams(WRAP, MATCH))
        }, LayoutParams(MATCH, dp(ROW_DP)))
        addView(resultArea, LayoutParams(MATCH, 0, 1f))
        addView(ButtonBar(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(abc, LayoutParams(WRAP, MATCH))
            addView(View(context), LayoutParams(0, MATCH, 1f))
            for (b in listOf(stop, type, copy, use)) addButton(b, LayoutParams(WRAP, MATCH))
        }, LayoutParams(MATCH, dp(BAR_DP)))
        setActions(running = false, canCopy = false, canUse = false)
    }

    /** The pickers: "🇬🇧 English ▾". */
    fun setPair(fromLabel: String, toLabel: String, canSwap: Boolean) {
        from.setChoice(fromLabel)
        to.setChoice(toLabel)
        enable(swap, canSwap)
    }

    /** The engine chip: "Fast" (ML Kit) or "AI" (the on-device model). */
    fun setEngine(label: String, description: String) {
        engine.text = label
        engine.contentDescription = description
    }

    /** The text to translate, or a note in its place ([hint]). */
    fun showSource(text: String, hint: Boolean) {
        sourceIsHint = hint
        source.text = text
        source.setTextColor(if (hint) hintColor else textColor)
        source.alpha = if (hint) 1f else SOURCE_ALPHA
    }

    private var sourceIsHint = true

    /** The answer so far; [hint] shows a note in the hint color instead. */
    fun showAnswer(text: String, hint: Boolean = false) {
        answerIsHint = hint
        answer.text = text
        answer.setTextColor(if (hint) hintColor else textColor)
        if (hint) answerScroll.scrollTo(0, 0) else answerScroll.post { answerScroll.fullScroll(View.FOCUS_DOWN) }
    }

    fun showStatus(text: String) {
        status.text = text
    }

    /**
     * The row under the answer: [label] ("Download Russian (about 30 MB)"), or null to hide it. [wifiOnly]
     * shows the Wi-Fi only choice next to it (null: no choice, the row opens settings).
     */
    fun showDownload(label: String?, wifiOnly: Boolean?, downloading: Boolean) {
        downloadRow.visibility = if (label == null) GONE else VISIBLE
        download.text = label.orEmpty()
        download.contentDescription = label
        enable(download, !downloading)
        this.wifiOnly.visibility = if (wifiOnly == null) GONE else VISIBLE
        this.wifiOnly.setOn(wifiOnly == true)
        this.wifiOnly.isEnabled = !downloading
    }

    /**
     * Opens a language menu over the text: [rows] in order, [selected] marked. [query] is what the search
     * field holds (#198); the rows are the ones that match it.
     */
    fun showMenu(title: String, rows: List<String>, selected: Int, query: String) {
        menuTitle.text = title
        menuQuery = query
        paintSearch()
        menuSearchClear.visibility = if (query.isEmpty()) GONE else VISIBLE
        menuList.removeAllViews()
        menuRows.clear()
        if (rows.isEmpty() && query.isNotEmpty()) {
            menuList.addView(TextView(context).apply {
                text = context.getString(R.string.translate_search_none, query)
                setTextColor(hintColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                setPaddingRelative(dp(16), 0, dp(16), 0)
            }, LayoutParams(MATCH, dp(MENU_ROW_DP)))
        }
        rows.forEachIndexed { i, label ->
            val row = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(dp(16), 0, dp(16), 0)
                isFocusable = false
                setOnClickListener { feedback(it); onMenuPick(i) }
            }
            menuRows += row
            menuList.addView(row, LayoutParams(MATCH, dp(MENU_ROW_DP)))
        }
        paintMenu(selected)
        menu.visibility = VISIBLE
        content.visibility = INVISIBLE
        resultArea.setReportable(false) // it would lie over the list's last row
        resultArea.setGoogle(false) // no translation is on screen
        from.open = tappedPicker === from
        to.open = tappedPicker === to
        (menuList.parent as? ScrollView)?.post {
            val scroll = menuList.parent as ScrollView
            val target = menuRows.getOrNull(selected) ?: return@post scroll.scrollTo(0, 0)
            scroll.scrollTo(0, maxOf(0, target.top - dp(MENU_ROW_DP)))
        }
    }

    /** The search field: the query, or its hint. */
    private fun paintSearch() {
        val empty = menuQuery.isEmpty()
        menuSearch.text = if (empty) "🔍  " + context.getString(R.string.translate_search_hint) else "🔍  $menuQuery"
        menuSearch.setTextColor(if (empty) hintColor else textColor)
        menuSearch.background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), hintColor)
        }
    }

    fun hideMenu() {
        menu.visibility = GONE
        content.visibility = VISIBLE
        resultArea.setReportable(reportable)
        resultArea.setGoogle(google)
        from.open = false
        to.open = false
    }

    val menuOpen get() = menu.visibility == VISIBLE

    /** Whether the answer shown is an AI result that can be reported (#676); not while a list is open over it. */
    fun setReportable(on: Boolean) {
        reportable = on
        resultArea.setReportable(on && !menuOpen)
    }

    /** Whether Google Translate made the answer shown: its badge stands under it (#917). */
    fun setGoogle(on: Boolean) {
        google = on
        resultArea.setGoogle(on && !menuOpen)
    }

    /** Which bar buttons work now; Stop shows only while a translation runs. */
    fun setActions(running: Boolean, canCopy: Boolean, canUse: Boolean) {
        stop.visibility = if (running) VISIBLE else GONE
        enable(copy, canCopy && !running)
        enable(use, canUse && !running)
    }

    fun applyTheme(theme: KeyboardTheme, keys: KeyboardStyle) {
        setBackgroundColor(theme.deck)
        textColor = theme.stripText
        hintColor = theme.hint
        accent = theme.accent.top
        accentText = theme.accent.legend
        answer.setTextColor(if (answerIsHint) hintColor else textColor)
        source.setTextColor(if (sourceIsHint) hintColor else textColor)
        status.setTextColor(hintColor)
        resultArea.setTextColor(hintColor)
        resultArea.setDeck(theme.deck)
        menuTitle.setTextColor(hintColor)
        divider.setBackgroundColor(hintColor)
        divider.alpha = DIVIDER_ALPHA
        swap.setColorFilter(textColor)
        abc.applyTheme(theme, keys)
        for (b in listOf(stop, type, copy, menuDone, menuSearchClear, download)) b.setTextColor(textColor)
        val colors = PanelColors.of(theme)
        from.applyColors(colors)
        to.applyColors(colors)
        wifiOnly.applyColors(colors)
        paintSearch()
        engine.setTextColor(textColor)
        PanelControl.setFace(engine, chip(filled = false), PanelControl.OUTLINE_PAD_DP)
        // Use is the one filled button: it is what the panel is for.
        use.setTextColor(accentText)
        val face = InsetDrawable(
            GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(accent) },
            dp(4), dp(5), dp(6), dp(5),
        )
        PanelControl.setFace(use, face, PanelControl.FILLED_PAD_DP)
        PanelControl.setFace(download, chip(filled = false), PanelControl.OUTLINE_PAD_DP)
        paintMenu(-1)
    }

    private fun paintMenu(selected: Int) {
        menuRows.forEachIndexed { i, row ->
            row.setTextColor(if (i == selected) accentText else textColor)
            row.background = if (i == selected) GradientDrawable().apply { setColor(accent) } else null
        }
    }

    private fun chip(filled: Boolean) = InsetDrawable(
        GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            if (filled) setColor(accent) else setStroke(dp(1), hintColor)
        },
        dp(3), dp(6), dp(3), dp(6),
    )

    private fun enable(v: View, on: Boolean) {
        v.isEnabled = on
        v.alpha = if (on) 1f else DISABLED_ALPHA
    }

    /** A language picker: the shared drop-down button (#236); the controller opens its menu. */
    private fun picker(description: String, onTap: () -> Unit): DropDownButton = DropDownButton(context, description).apply {
        setOnClickListener {
            feedback(it)
            tappedPicker = this
            onTap()
        }
    }

    private fun barButton(label: String, description: String, onTap: () -> Unit) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(dp(12), 0, dp(12), 0)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        contentDescription = description
        isFocusable = false
        setOnClickListener { feedback(it); onTap() }
    }

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    private companion object {
        const val ROW_DP = PanelControl.TOUCH_DP
        const val BAR_DP = 44
        /** The download button's text, as the other buttons', and the smallest it gets to be whole. */
        const val DOWNLOAD_SP = 15
        const val DOWNLOAD_MIN_SP = 11
        const val MENU_ROW_DP = 44
        const val MENU_HEADER_DP = 40
        const val DISABLED_ALPHA = 0.35f
        const val SOURCE_ALPHA = 0.75f
        const val DIVIDER_ALPHA = 0.4f
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
