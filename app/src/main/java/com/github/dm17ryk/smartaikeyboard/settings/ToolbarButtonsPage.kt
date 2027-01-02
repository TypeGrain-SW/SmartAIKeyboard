package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.PinnedTools
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.ime.Tools
import com.github.dm17ryk.smartaikeyboard.ui.WordFitText
import com.google.android.material.materialswitch.MaterialSwitch

// Toolbar buttons (#24): which tools are on the bar above the keys, and in what order. It reads and writes
// the same saved pins as the tools panel's touch and hold (PinnedTools), so both always agree. Every Tool
// is listed, so a tool added to the panel shows here by itself.

fun toolbarButtonsPage(host: SettingsHost): PageContent {
    val screen = ToolbarButtonsScreen(host.activity)
    // Back from the keyboard, where the tools panel may have pinned a tool or taken one off.
    return PageContent(screen.root, onStart = screen::render)
}

/** The Typing page's line under Toolbar buttons: the pinned tools in their order, or that there are none. */
internal fun toolbarButtonsSummary(ctx: Context): String {
    val pinned = PinnedTools.load(ctx)
    return if (pinned.isEmpty()) ctx.getString(R.string.toolbar_buttons_summary_none)
    else pinned.joinToString(", ") { it.title(ctx) }
}

private class ToolbarButtonsScreen(private val ctx: Context) {
    private val onBarHeading = ctx.section("")
    private val onBar = ctx.column()
    private val offBar = ctx.column()

    /** Says the bar is full while it is, and why a tool just turned on was not added; read out when it changes. */
    private val fullLine = ctx.note("").apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }

    /** What Reset to default did; read out when it changes. */
    private val resetLine = ctx.statusLine("").apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = View.GONE
    }

    /** The rows as last drawn, so a moved or switched tool keeps the screen reader's focus. */
    private val rows = mutableMapOf<Tool, View>()

    /** The tool a turn-on was refused for, while the bar stays full: [fullLine] names it. */
    private var refused: Tool? = null

    val root: View = ctx.column {
        addView(ctx.note(ctx.getString(R.string.toolbar_buttons_intro)))
        addView(onBarHeading)
        addView(onBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.section(ctx.getString(R.string.toolbar_buttons_off_bar)))
        addView(fullLine)
        addView(offBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.note(ctx.getString(R.string.toolbar_buttons_narrow)))
        addView(ctx.button(ctx.getString(R.string.toolbar_buttons_reset)) { reset() })
        addView(resetLine)
    }

    init {
        render()
    }

    fun render() {
        val pinned = PinnedTools.load(ctx)
        val full = pinned.size >= Tools.MAX_PINNED
        if (!full) refused = null
        onBarHeading.text = ctx.getString(R.string.toolbar_buttons_on_bar, pinned.size, Tools.MAX_PINNED).uppercase()
        fullLine.visibility = if (full) View.VISIBLE else View.GONE
        fullLine.text = refused?.let { ctx.getString(R.string.toolbar_buttons_full_tried, it.title(ctx)) }
            ?: ctx.getString(R.string.toolbar_buttons_full, Tools.MAX_PINNED)
        onBar.removeAllViews()
        offBar.removeAllViews()
        rows.clear()
        if (pinned.isEmpty()) onBar.addView(ctx.note(ctx.getString(R.string.toolbar_buttons_none)))
        pinned.forEachIndexed { i, tool -> add(onBar, tool, ctx.toolRow(tool, Place(i, pinned.size), pinned, this::act)) }
        val unpinned = Tools.unpinned(pinned)
        unpinned.forEach { tool -> add(offBar, tool, ctx.toolRow(tool, null, unpinned, this::act)) }
    }

    private fun add(list: LinearLayout, tool: Tool, row: View) {
        rows[tool] = row
        list.addView(row, navRowParams(ctx))
    }

    private fun act(tool: Tool, action: RowAction) {
        val pinned = PinnedTools.load(ctx)
        val next = when (action) {
            RowAction.TOGGLE -> Tools.toggle(pinned, tool)
            RowAction.UP -> Tools.move(pinned, tool, -1)
            RowAction.DOWN -> Tools.move(pinned, tool, 1)
        }
        // A full bar takes no more: the switch stays off, and the line above the list says why.
        refused = if (action == RowAction.TOGGLE && next == pinned && tool !in pinned) tool else null
        if (next != pinned) PinnedTools.save(ctx, next)
        resetLine.visibility = View.GONE
        render()
        keepFocus(tool)
    }

    private fun reset() {
        PinnedTools.reset(ctx)
        refused = null
        render()
        resetLine.text = ctx.getString(R.string.toolbar_buttons_reset_done)
        resetLine.visibility = View.VISIBLE
    }

    /** The screen reader stays on [tool]'s row, now in its new place, and reads its new state. */
    private fun keepFocus(tool: Tool) {
        root.post { rows[tool]?.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
    }
}

/** Where a pinned tool is on the bar: [index] of [count]. */
private data class Place(val index: Int, val count: Int)

private enum class RowAction { TOGGLE, UP, DOWN }

/**
 * A tool's row: its icon and name, Move up and Move down when it is on the bar ([place]), and a switch.
 * The whole row is one switch for a screen reader: "Translate, on the bar, 2 of 5", with Move up and
 * Move down as its actions, so the order can be changed without dragging. A tap anywhere but the arrows
 * turns it on or off. Where the longest word in the [list] has no room beside the arrows and the switch, the
 * names get a little smaller, or the arrows and the switch go under them (#1267).
 */
private fun Context.toolRow(tool: Tool, place: Place?, list: List<Tool>, onAction: (Tool, RowAction) -> Unit): View = LinearLayout(this).apply {
    val on = place != null
    val title = tool.title(context)
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = dp(ROW_MIN_HEIGHT_DP)
    setPaddingRelative(dp(12), dp(ROW_PAD_DP), dp(8), dp(ROW_PAD_DP))
    background = outline()
    foreground = TypedValue().let {
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
        context.getDrawable(it.resourceId)
    }
    val label = WordFitText(context).apply {
        text = title
        setFullSize(16f)
    }
    val controls = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    addView(ImageView(context).apply {
        setImageResource(tool.icon)
        // The keyboard's icons are white: drawn here in the page's text color, light or dark.
        imageTintList = label.textColors
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(16) })
    addView(
        LabelAndControls(context, label, controls, list.map { it.title(context) }).apply { minimumHeight = dp(ROW_MIN_HEIGHT_DP - 2 * ROW_PAD_DP) },
        LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
    )
    if (place != null) {
        controls.addView(arrow("↑", place.index > 0) { onAction(tool, RowAction.UP) }, LinearLayout.LayoutParams(dp(ARROW_DP), dp(ARROW_DP)))
        controls.addView(arrow("↓", place.index < place.count - 1) { onAction(tool, RowAction.DOWN) }, LinearLayout.LayoutParams(dp(ARROW_DP), dp(ARROW_DP)))
    }
    controls.addView(MaterialSwitch(context).apply {
        isChecked = on
        // The row takes the taps and speaks for it.
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(4) })

    contentDescription = title
    ViewCompat.setStateDescription(
        this,
        if (place != null) getString(R.string.toolbar_buttons_state_on, place.index + 1, place.count)
        else getString(R.string.toolbar_buttons_state_off),
    )
    ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = SWITCH_CLASS
            info.isCheckable = true
            info.checked = if (on) AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE else AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE
        }
    })
    if (place != null && place.index > 0) {
        ViewCompat.addAccessibilityAction(this, getString(R.string.toolbar_buttons_move_up)) { _, _ -> onAction(tool, RowAction.UP); true }
    }
    if (place != null && place.index < place.count - 1) {
        ViewCompat.addAccessibilityAction(this, getString(R.string.toolbar_buttons_move_down)) { _, _ -> onAction(tool, RowAction.DOWN); true }
    }
    setOnClickListener { onAction(tool, RowAction.TOGGLE) }
    isFocusable = true
}

/**
 * Move up or Move down, for a finger: a screen reader has them as the row's actions instead. One that
 * cannot move further is greyed and does nothing, and its tap does not reach the row's switch.
 */
private fun Context.arrow(glyph: String, enabled: Boolean, onClick: () -> Unit) = TextView(this).apply {
    text = glyph
    gravity = Gravity.CENTER
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
    background = TypedValue().let {
        context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true)
        context.getDrawable(it.resourceId)
    }
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    setOnClickListener { onClick() }
    isEnabled = enabled
    alpha = if (enabled) 1f else DISABLED_ALPHA
}

private const val ROW_MIN_HEIGHT_DP = 56
private const val ROW_PAD_DP = 4
private const val ARROW_DP = 48
private const val DISABLED_ALPHA = 0.25f

/** What a screen reader calls the row: a switch, read with its on or off state. */
private const val SWITCH_CLASS = "android.widget.Switch"
