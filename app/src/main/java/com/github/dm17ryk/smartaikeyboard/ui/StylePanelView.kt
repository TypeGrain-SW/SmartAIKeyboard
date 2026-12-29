package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

/**
 * The Fix & style panel shown in place of the keys (#127, #133, #137): two drop-down buttons at the top,
 * the answer language and the style (#207), each opening its menu over the rest of the panel; under
 * them the answer as it streams in, where it runs, and a bottom bar with ABC, Undo, Add, Insert and the
 * main action (Translate / Fix / Rewrite / Run, Stop while running). For "Your own" (#328) a one-line
 * field with the user's instruction and the recent instructions as chips sit over the answer. An open menu closes on its Close, on its
 * button tapped again, and on Back. The panel only shows things; StylePanelController decides.
 */
class StylePanelView(context: Context) : LinearLayout(context) {

    /** Which drop-down is open. */
    enum class Menu { LANGUAGE, STYLE }

    var onAbc: () -> Unit = {}
    /** A drop-down button was tapped: it opens its menu, or closes it when open. */
    var onMenuButton: (Menu) -> Unit = {}
    /** The main button: run the chosen task, or stop it while it runs. */
    var onAction: () -> Unit = {}
    var onUndo: () -> Unit = {}
    var onAdd: () -> Unit = {}
    var onInsert: () -> Unit = {}
    /** The own instruction's field was tapped (#328): type it on the keys. */
    var onOwnField: () -> Unit = {}
    /** A recent instruction was tapped, by its index in [showOwn]'s list: run it. */
    var onRecent: (Int) -> Unit = {}
    /** A recent instruction's ✕ was tapped: delete it. */
    var onForgetRecent: (Int) -> Unit = {}
    /** Report this result (#676). */
    var onReport: () -> Unit = {}
    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    private var textColor = 0xFFE0E0E0.toInt()
    private var hintColor = 0xFF9E9E9E.toInt()
    private var accent = 0xFF4FC3F7.toInt()
    private var accentText = 0xFF000000.toInt()

    private val languageButton = dropButton(context.getString(R.string.style_language_desc)) { onMenuButton(Menu.LANGUAGE) }
    private val styleButton = dropButton(context.getString(R.string.style_style_desc)) { onMenuButton(Menu.STYLE) }

    /** The menu the controller fills; open over the answer. */
    val menu = DropMenuView(context).also { m ->
        m.visibility = GONE
        m.feedback = { feedback(it) }
    }
    /** Which menu is open; null when none is. */
    var openMenu: Menu? = null
        private set

    private val answer = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setPadding(dp(12), dp(6), dp(12), dp(6))
    }
    private var answerIsHint = true
    private val answerScroll = ScrollView(context).apply {
        overScrollMode = OVER_SCROLL_NEVER
        addView(answer, ViewGroup.LayoutParams(MATCH, WRAP))
    }
    private val status = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(12), 0, dp(12), 0)
        gravity = Gravity.CENTER_VERTICAL
    }
    private val resultArea = ResultArea(context, answerScroll, status).also { r ->
        r.onReport = { onReport() }
        r.feedback = { feedback(it) }
    }

    /** The own instruction (#328): the one-line field, then the recent ones as chips. Shown for "Your own". */
    private val ownField = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        textAlignment = TEXT_ALIGNMENT_VIEW_START
        setPaddingRelative(dp(14), 0, dp(14), 0)
        contentDescription = context.getString(R.string.style_own_field_desc)
        isFocusable = false
        setOnClickListener { feedback(it); onOwnField() }
    }
    private val recentRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val recentScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        addView(recentRow, ViewGroup.LayoutParams(WRAP, MATCH))
    }
    private val ownSection = LinearLayout(context).apply {
        orientation = VERTICAL
        visibility = GONE
        setPadding(dp(4), 0, dp(4), 0)
        addView(ownField, LayoutParams(MATCH, dp(OWN_FIELD_DP)))
        addView(recentScroll, LayoutParams(MATCH, dp(RECENT_DP)))
    }
    private var ownInstruction: String? = null
    private var recent = emptyList<String>()

    /** The answer, the status line and the bar: under an open menu. */
    private val content = LinearLayout(context).apply { orientation = VERTICAL }

    private val abc = AbcButton(context) { feedback(it); onAbc() }
    private val action = barButton(context.getString(R.string.style_fix_button), context.getString(R.string.style_fix_button)) { onAction() }.apply { typeface = Typeface.DEFAULT_BOLD }
    private val undo = barButton(context.getString(R.string.toolbar_undo_desc), context.getString(R.string.style_undo_desc)) { onUndo() }
    private val add = barButton(context.getString(R.string.style_add), context.getString(R.string.style_add_desc)) { onAdd() }
    private val insert = barButton(context.getString(R.string.style_insert), context.getString(R.string.style_insert_desc)) { onInsert() }

    init {
        orientation = VERTICAL
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
            addView(languageButton, LayoutParams(0, MATCH, 1f))
            addView(styleButton, LayoutParams(0, MATCH, 1f))
        }, LayoutParams(MATCH, dp(ROW_DP)))
        val bar = ButtonBar(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(abc, LayoutParams(WRAP, MATCH))
            addView(View(context), LayoutParams(0, MATCH, 1f))
            for (b in listOf(undo, add, insert, action)) addButton(b, LayoutParams(WRAP, MATCH))
        }
        content.addView(ownSection, LayoutParams(MATCH, WRAP))
        content.addView(resultArea, LayoutParams(MATCH, 0, 1f))
        content.addView(bar, LayoutParams(MATCH, dp(BAR_DP)))
        // An open menu takes everything under the buttons, so it shows as many lines as it can.
        addView(FrameLayout(context).apply {
            addView(content, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(menu, FrameLayout.LayoutParams(MATCH, MATCH))
        }, LayoutParams(MATCH, 0, 1f))
        setActions(running = false, actionLabel = context.getString(R.string.style_fix_button), canApply = false, canUndo = false)
    }

    /** The two buttons: "Same language ▾", "Fix errors ▾". */
    fun setChoices(languageLabel: String, styleLabel: String) {
        languageButton.setChoice(languageLabel)
        styleButton.setChoice(styleLabel)
    }

    /** Opens [which] over the answer; the controller has filled [menu] just before. */
    fun showMenu(which: Menu) {
        openMenu = which
        menu.visibility = VISIBLE
        content.visibility = INVISIBLE
        paintButtons()
    }

    fun hideMenu() {
        openMenu = null
        menu.visibility = GONE
        content.visibility = VISIBLE
        paintButtons()
    }

    /** The answer so far; [hint] shows a note in the hint color instead (what will be rewritten, a problem). */
    fun showAnswer(text: String, hint: Boolean = false) {
        answerIsHint = hint
        answer.text = text
        answer.setTextColor(if (hint) hintColor else textColor)
        if (hint) answerScroll.scrollTo(0, 0) else answerScroll.post { answerScroll.fullScroll(View.FOCUS_DOWN) }
    }

    /** [whole]: a problem, shown to its end over more than one line. */
    fun showStatus(text: String, whole: Boolean = false) = resultArea.setStatus(text, whole)

    /**
     * The own instruction (#328): [instruction] in its field (blank: the question "What should I do with
     * the text?"), and the [recent] ones as chips, each with a ✕ that deletes it. A null [instruction]
     * hides it all: a ready style is chosen.
     */
    fun showOwn(instruction: String?, recent: List<String>) {
        ownInstruction = instruction
        this.recent = recent
        ownSection.visibility = if (instruction == null) GONE else VISIBLE
        if (instruction == null) return
        ownField.text = instruction.ifBlank { context.getString(R.string.style_own_hint) }
        recentScroll.visibility = if (recent.isEmpty()) GONE else VISIBLE
        recentRow.removeAllViews()
        recent.forEachIndexed { i, label -> recentRow.addView(recentChip(i, label), LayoutParams(WRAP, MATCH)) }
        // The newest first in sight: on the left, or on the right in a right-to-left layout.
        recentScroll.post {
            val end = (recentRow.width - recentScroll.width).coerceAtLeast(0)
            recentScroll.scrollTo(if (layoutDirection == LAYOUT_DIRECTION_RTL) end else 0, 0)
        }
        paintOwn()
    }

    /** One recent instruction: its words (tap: run it) and a ✕ (tap: delete it). */
    private fun recentChip(index: Int, label: String) = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = InsetDrawable(
            GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setStroke(dp(1), hintColor) },
            dp(2), dp(4), dp(2), dp(4),
        )
        addView(TextView(context).apply {
            text = label
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(RECENT_MAX_DP)
            setPaddingRelative(dp(12), 0, dp(4), 0)
            contentDescription = context.getString(R.string.style_own_recent_desc, label)
            isFocusable = false
            setOnClickListener { feedback(it); onRecent(index) }
        }, LayoutParams(WRAP, MATCH))
        addView(TextView(context).apply {
            text = "✕"
            setTextColor(hintColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            setPaddingRelative(dp(6), 0, dp(10), 0)
            contentDescription = context.getString(R.string.style_own_forget_desc, label)
            isFocusable = false
            setOnClickListener { feedback(it); onForgetRecent(index) }
        }, LayoutParams(WRAP, MATCH))
    }

    /** The field's outline and text in the theme's colors; the chips are drawn again in them. */
    private fun paintOwn() {
        ownField.setTextColor(if (ownInstruction.isNullOrBlank()) hintColor else textColor)
        ownField.background = InsetDrawable(
            GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setStroke(dp(1), accent) },
            dp(2), dp(4), dp(2), dp(4),
        )
    }

    /**
     * Which bar buttons work now. The main button shows [actionLabel] (Translate, Fix or Rewrite), or Stop
     * while the model writes; Undo shows only when it can work.
     */
    fun setActions(running: Boolean, actionLabel: String, canApply: Boolean, canUndo: Boolean) {
        action.text = if (running) context.getString(R.string.panel_stop) else actionLabel
        action.contentDescription = action.text
        enable(add, canApply && !running)
        enable(insert, canApply && !running)
        enable(undo, canUndo && !running)
        undo.visibility = if (canUndo) VISIBLE else GONE
    }

    /** Whether the answer shown is an AI result that can be reported (#676). */
    fun setReportable(on: Boolean) = resultArea.setReportable(on)

    fun applyTheme(theme: KeyboardTheme, keys: KeyboardStyle) {
        setBackgroundColor(theme.deck)
        textColor = theme.stripText
        hintColor = theme.hint
        accent = theme.accent.top
        accentText = theme.accent.legend
        answer.setTextColor(if (answerIsHint) hintColor else textColor)
        status.setTextColor(hintColor)
        resultArea.setTextColor(hintColor)
        abc.applyTheme(theme, keys)
        for (b in listOf(undo, add, insert)) b.setTextColor(textColor)
        // The main action is the one filled button, so it is clear what to press.
        action.setTextColor(accentText)
        val face = InsetDrawable(
            GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(accent) },
            dp(4), dp(5), dp(6), dp(5),
        )
        PanelControl.setFace(action, face, PanelControl.FILLED_PAD_DP)
        menu.applyColors(textColor, hintColor, accent, accentText)
        val colors = PanelColors.of(theme)
        languageButton.applyColors(colors)
        styleButton.applyColors(colors)
        paintButtons()
        showOwn(ownInstruction, recent)
    }

    /** The drop-down buttons (#236): the one whose menu is open is outlined in the accent color. */
    private fun paintButtons() {
        languageButton.open = openMenu == Menu.LANGUAGE
        styleButton.open = openMenu == Menu.STYLE
    }

    private fun enable(b: TextView, on: Boolean) {
        b.isEnabled = on
        b.alpha = if (on) 1f else DISABLED_ALPHA
    }

    /** A drop-down button: the shared one (#236); the controller fills and opens its menu. */
    private fun dropButton(description: String, onTap: () -> Unit) = DropDownButton(context, description).apply {
        setOnClickListener { feedback(it); onTap() }
    }

    private fun barButton(label: String, description: String, onTap: () -> Unit) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(dp(12), 0, dp(12), 0)
        contentDescription = description
        isFocusable = false
        setOnClickListener { feedback(it); onTap() }
    }

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    private companion object {
        const val ROW_DP = PanelControl.TOUCH_DP
        const val BAR_DP = 44
        const val OWN_FIELD_DP = 44
        const val RECENT_DP = 38
        /** The widest a recent instruction's chip shows its words; longer ones end in "…". */
        const val RECENT_MAX_DP = 200
        const val DISABLED_ALPHA = 0.35f
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
