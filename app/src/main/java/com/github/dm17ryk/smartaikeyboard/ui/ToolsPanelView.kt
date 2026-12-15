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
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

/**
 * The tools panel (#24), shown in place of the keys by More on the tool row (or by the grid when the
 * tools are not grouped, #160): every tool as a tile.
 * A tap uses the tool; touch and hold pins it to the toolbar or takes it off. Pinned tiles have an
 * accent outline; a switch that is on (Incognito) is filled with the accent. ABC goes back to the keys.
 */
class ToolsPanelView(context: Context) : LinearLayout(context) {

    var onTool: (Tool) -> Unit = {}
    var onPin: (Tool) -> Unit = {}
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
        showNote(HOW_TO)
    }

    /**
     * Shows [tools] as tiles; the [pinned] ones are outlined, the [switchedOn] ones (Incognito) filled. The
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

    /** A short line under the tiles: how pinning works, or what just happened. */
    fun showNote(text: String) {
        note.text = text
    }

    fun applyTheme(theme: KeyboardTheme, keys: KeyboardStyle = KeyboardStyle(theme = theme)) {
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
        for (tool in tools) grid.addView(tile(tool))
    }

    private fun tile(tool: Tool) = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        val switched = tool in switchedOn
        val on = tool in pinned
        val hidden = on && tool in leftOut
        contentDescription = when {
            switched -> "${tool.label}, on"
            hidden -> "${tool.description(context)}$LEFT_OUT"
            else -> tool.description(context)
        }
        isFocusable = false
        // A switch that is on fills its tile with the accent, as the toolbar marks an open panel.
        val ink = if (switched) accentIcon else textColor
        background = InsetDrawable(
            GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(if (switched) accent else tileColor)
                val outline = dp(ToolsGrid.TILE_OUTLINE_DP)
                val color = if (switched) ink else accent
                // Dashed: pinned, but the bar has no room for it in this window (#463).
                if (hidden) setStroke(outline, color, dp(DASH_DP).toFloat(), dp(DASH_DP).toFloat())
                else if (on) setStroke(outline, color)
            },
            dp(ToolsGrid.TILE_MARGIN_DP),
        )
        // After the background, which would set the margin alone as the padding: the icon and label stay
        // inside the drawn shape and its outline, and the grid's smallest row counts this room (#267).
        val pad = dp(ToolsGrid.TILE_PADDING_DP)
        setPadding(pad, pad, pad, pad)
        addView(ImageView(context).apply {
            setImageResource(tool.icon)
            imageTintList = ColorStateList.valueOf(ink)
        }, LayoutParams(dp(28), dp(28)))
        addView(TextView(context).apply {
            text = tool.title(context)
            gravity = Gravity.CENTER
            // Two lines at most, broken between words: "Next language" on a narrow tile.
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(ink)
            // Room under the label too: it sits low, beside the shape's rounded corners.
            setPadding(0, dp(4), 0, dp(LABEL_BOTTOM_DP))
        }, LayoutParams(MATCH, WRAP))
        setOnClickListener { feedback(it); onTool(tool) }
        setOnLongClickListener { feedback(it); onPin(tool); true }
    }

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    companion object {
        const val HOW_TO = "Tap a tool to use it. Touch and hold to pin it to the bar or take it off."
        /** Said after a pinned tool's description when the bar has no room for it (#463). */
        const val LEFT_OUT = ", pinned; the window is too narrow to show it on the bar"
        /** The dashes of a pinned tile's outline when the bar has no room for it. */
        private const val DASH_DP = 4
        private const val BAR_DP = 44
        /** The room under a label, inside the tile's padding, that keeps its text clear of the rounded corners. */
        private const val LABEL_BOTTOM_DP = 2
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
