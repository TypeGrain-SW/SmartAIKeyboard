package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardMode
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.ime.Tools
import com.github.dm17ryk.smartaikeyboard.settings.label
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

/**
 * The tools panel (#24), shown in place of the keys by More on the tool row (or by the grid when the
 * tools are not grouped, #160): every tool as a tile.
 * A tap uses the tool; touch and hold pins it to the toolbar or takes it off. Pinned tiles have an
 * accent outline; a switch that is on (Incognito) is filled with the accent. ABC goes back to the keys.
 * The Keyboard mode tool puts the modes (#1123) in place of the tools, the one in use filled ([showModes]).
 */
class ToolsPanelView(context: Context) : LinearLayout(context) {

    var onTool: (Tool) -> Unit = {}
    var onPin: (Tool) -> Unit = {}
    /** A mode's tile was tapped, also the one in use. */
    var onMode: (KeyboardMode) -> Unit = {}
    var onAbc: () -> Unit = {}
    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    private var textColor = 0xFFE0E0E0.toInt()
    private var hintColor = 0xFF9E9E9E.toInt()
    private var accent = 0xFF4FC3F7.toInt()
    private var accentIcon = 0xFF000000.toInt()
    private var tileColor = 0x22FFFFFF

    private var tools = emptyList<Tool>()
    private var pinned = emptyList<Tool>()
    private var switchedOn = emptySet<Tool>()
    private var leftOut = emptySet<Tool>()
    /** The modes shown in place of the tools; empty while the tools are shown. */
    private var modes = emptyList<KeyboardMode>()
    private var mode = KeyboardMode.STANDARD

    /** The tiles are the keyboard's modes, not the tools. */
    val showsModes: Boolean get() = modes.isNotEmpty()

    private val grid = ToolsGridView(context).apply { setPadding(dp(6), dp(4), dp(6), dp(4)) }
    private val note = BarNote(context)
    private val abc = AbcButton(context) { feedback(it); onAbc() }

    init {
        orientation = VERTICAL
        // The keys' container is always left to right (the keys keep their places); the tiles read in
        // the phone's language direction, as the toolbar above them does: Hebrew starts at the right.
        layoutDirection = LAYOUT_DIRECTION_LOCALE
        val scroll = ScrollView(context).apply {
            overScrollMode = OVER_SCROLL_NEVER
            addView(grid, ViewGroup.LayoutParams(MATCH, WRAP))
        }
        addView(scroll, LayoutParams(MATCH, 0, 1f))
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(abc, LayoutParams(WRAP, MATCH))
            addView(note, LayoutParams(0, MATCH, 1f))
        }
        addView(bar, LayoutParams(MATCH, dp(BAR_DP)))
        showNote(context.getString(R.string.tools_how_to))
    }

    /**
     * Shows [tools] as tiles; the [pinned] ones are outlined, the [switchedOn] ones (Incognito, Lens) filled. The
     * pinned ones the bar has no room for at this window's width ([leftOut], #463) have a dashed outline
     * and say so.
     */
    fun setTools(tools: List<Tool>, pinned: List<Tool>, switchedOn: Set<Tool> = emptySet(), leftOut: Set<Tool> = emptySet()) {
        this.tools = tools
        this.pinned = pinned
        this.switchedOn = switchedOn
        this.leftOut = leftOut
        rebuild()
    }

    /** Shows [modes] as tiles in place of the tools, [current] filled as the one in use. */
    fun showModes(modes: List<KeyboardMode>, current: KeyboardMode) {
        this.modes = modes
        mode = current
        rebuild()
    }

    /** Back from the modes to the tools. */
    fun showTools() {
        if (!showsModes) return
        modes = emptyList()
        rebuild()
    }

    /** A short line under the tiles: how pinning works, or what just happened. */
    fun showNote(text: String) {
        note.text = text
    }

    fun applyTheme(theme: KeyboardTheme, keys: KeyboardStyle) {
        setBackgroundColor(theme.deck)
        textColor = theme.stripText
        hintColor = theme.hint
        accent = theme.accent.top
        accentIcon = theme.accent.legend
        tileColor = (textColor and 0x00FFFFFF) or 0x1A000000
        abc.applyTheme(theme, keys)
        note.setTextColor(hintColor)
        rebuild()
    }

    /**
     * The rows fit the panel above its bottom bar (#267): the grid learns that height before it is
     * measured, and picks its columns from the panel's own width (not the screen's: the keyboard's
     * padding and case take some of it). See [ToolsGrid].
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val fit = MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom - dp(BAR_DP)
        if (fit != grid.fitHeight) {
            grid.fitHeight = fit
            grid.forceLayout()
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun rebuild() {
        grid.removeAllViews()
        if (showsModes) for (m in modes) grid.addView(modeTile(m)) else for (tool in tools) grid.addView(tile(tool))
    }

    private fun modeTile(m: KeyboardMode): View {
        val label = m.label(context)
        val used = m == mode
        val described = if (used) context.getString(R.string.tool_switched_on_desc, label) else label
        return tile(modeIcon(m), label, described, filled = used).apply {
            isSelected = used
            setOnClickListener { feedback(it); onMode(m) }
        }
    }

    private fun modeIcon(m: KeyboardMode): Int = when (m) {
        KeyboardMode.STANDARD -> R.drawable.ic_mode_standard
        KeyboardMode.ONE_HANDED_LEFT -> R.drawable.ic_mode_left
        KeyboardMode.ONE_HANDED_RIGHT -> R.drawable.ic_tb_one_hand
        KeyboardMode.SPLIT -> R.drawable.ic_mode_split
        KeyboardMode.FLOATING -> R.drawable.ic_mode_floating
    }

    private fun tile(tool: Tool): View {
        val switched = tool in switchedOn
        val on = tool in pinned
        val hidden = on && tool in leftOut
        // A switch (Incognito, Lens) is read with its state, on or off (#401).
        val described = if (tool in Tools.SWITCHES) tool.switchDescription(context, switched) else tool.description(context)
        val read = if (hidden) context.getString(R.string.tools_tile_left_out, described) else described
        return tile(tool.icon, tool.title(context), read, filled = switched, outlined = on, dashed = hidden).apply {
            setOnClickListener { feedback(it); onTool(tool) }
            setOnLongClickListener { feedback(it); onPin(tool); true }
        }
    }

    private fun tile(
        icon: Int, label: String, description: String, filled: Boolean, outlined: Boolean = false, dashed: Boolean = false,
    ) = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        contentDescription = description
        isFocusable = false
        // A switch that is on fills its tile with the accent, as the toolbar marks an open panel.
        val ink = if (filled) accentIcon else textColor
        background = InsetDrawable(
            GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(if (filled) accent else tileColor)
                val outline = dp(ToolsGrid.TILE_OUTLINE_DP)
                val color = if (filled) ink else accent
                // Dashed: pinned, but the bar has no room for it in this window (#463).
                if (dashed) setStroke(outline, color, dp(DASH_DP).toFloat(), dp(DASH_DP).toFloat())
                else if (outlined) setStroke(outline, color)
            },
            dp(ToolsGrid.TILE_MARGIN_DP),
        )
        // After the background, which would set the margin alone as the padding: the icon and label stay
        // inside the drawn shape and its outline, and the grid's smallest row counts this room (#267).
        val pad = dp(ToolsGrid.TILE_PADDING_DP)
        setPadding(pad, pad, pad, pad)
        addView(ImageView(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(ink)
        }, LayoutParams(dp(28), dp(28)))
        addView(TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            // Two lines at most, broken between words: "Next language" on a narrow tile.
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(ink)
            // Room under the label too: it sits low, beside the shape's rounded corners.
            setPadding(0, dp(4), 0, dp(LABEL_BOTTOM_DP))
        }, LayoutParams(MATCH, WRAP))
    }

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    companion object {
        /** The dashes of a pinned tile's outline when the bar has no room for it. */
        private const val DASH_DP = 4
        private const val BAR_DP = 44
        /** The room under a label, inside the tile's padding, that keeps its text clear of the rounded corners. */
        private const val LABEL_BOTTOM_DP = 2
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
