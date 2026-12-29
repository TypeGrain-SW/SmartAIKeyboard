package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.StaticLayout
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.emoji.Emoji
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiGroup
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiPrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.LegendGlow

/**
 * The emoji panel shown in place of the keys: a grid of one category at a time, and a bottom bar
 * with ABC, the category tabs (recently used first) and Backspace. A long press on an emoji with
 * skin tones offers them; the chosen tone is remembered for that emoji.
 */
@SuppressLint("ViewConstructor")
class EmojiPanelView(context: Context, private val prefs: EmojiPrefs) : LinearLayout(context) {

    var onEmoji: (String) -> Unit = {}
    var onBackspace: () -> Unit = {}
    var onAbc: () -> Unit = {}
    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    private class Cell(val text: String, val emoji: Emoji?)

    private var groups: List<EmojiGroup> = emptyList()
    private var cells: List<Cell> = emptyList()
    private var selected = RECENT

    private var textColor = 0xFFE0E0E0.toInt()
    /** Round the text and icons on the deck, where the deck needs it ([DeckPanelColors.glow]). */
    private var glow: LegendGlow? = null
    private var accent = 0xFF4FC3F7.toInt()
    private var accentText = 0xFF000000.toInt()
    private var popupColor = 0xFF2A2A2A.toInt()
    private var popupText = 0xFFFFFFFF.toInt()

    /** [fitGlyph]'s measurements: a grid scrolled back and forth binds the same cells again. */
    private val fits = HashMap<GlyphFit, Float>()

    /**
     * How much larger than at 100% the emoji in the grid are, and their cells: the keys' legends' growth
     * with their height ([KeyboardSize.legendScale], #386). The grid fits as many columns as it has room for.
     */
    var scale: Float = 1f
        set(value) {
            if (field == value) return
            field = value
            grid.columnWidth = cellPx()
            adapter.notifyDataSetChanged()
        }

    /** A grid cell's width at [scale]. */
    private fun cellPx() = (resources.displayMetrics.density * CELL_DP * scale).toInt()

    /** A grid cell's height at [scale]: a little taller than it is wide. */
    private fun cellHeightPx() = (resources.displayMetrics.density * (CELL_DP * scale + CELL_ROOM_DP)).toInt()

    private val adapter = CellAdapter()
    private val grid = GridView(context).apply {
        numColumns = GridView.AUTO_FIT
        columnWidth = cellPx()
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
        selector = ColorDrawable(Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isFocusable = false
        adapter = this@EmojiPanelView.adapter
        setOnItemClickListener { _, view, position, _ -> pick(view, cells[position].text) }
        setOnItemLongClickListener { _, view, position, _ ->
            val emoji = cells[position].emoji
            if (emoji == null || emoji.variants.isEmpty()) false else { showTones(view, emoji); true }
        }
    }
    private val empty = PanelText(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        text = context.getString(R.string.emoji_none_yet)
        visibility = GONE
    }

    private val tabRow = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val tabs = ArrayList<View>()
    private val abc = AbcButton(context) { feedback(it); onAbc() }
    private val backspace = ImageView(context).apply {
        setImageResource(R.drawable.ic_key_backspace)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = context.getString(R.string.key_name_delete)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val repeat = object : Runnable {
        override fun run() { onBackspace(); handler.postDelayed(this, REPEAT_MS) }
    }
    private var tonePopup: PopupWindow? = null

    init {
        orientation = VERTICAL
        val gridBox = android.widget.FrameLayout(context).apply {
            addView(grid, android.widget.FrameLayout.LayoutParams(MATCH, MATCH))
            addView(empty, android.widget.FrameLayout.LayoutParams(MATCH, MATCH))
        }
        addView(gridBox, LayoutParams(MATCH, 0, 1f))
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(abc, LayoutParams(WRAP, MATCH))
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(tabRow, ViewGroup.LayoutParams(WRAP, MATCH))
            }, LayoutParams(0, MATCH, 1f))
            addView(backspace, LayoutParams(dp(56), MATCH))
        }
        addView(bar, LayoutParams(MATCH, dp(BAR_DP)))
        setupBackspace()
    }

    /** The categories to show (loaded off the main thread by the keyboard service). */
    fun setGroups(list: List<EmojiGroup>) {
        groups = list
        tabRow.removeAllViews()
        tabs.clear()
        tabs += ImageView(context).apply {
            setImageResource(R.drawable.ic_tb_recent)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.emoji_recent_desc)
        }
        list.forEach { g ->
            tabs += TextView(context).apply {
                text = TAB_ICONS[g.name] ?: g.emoji.first().base
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                contentDescription = TAB_NAMES[g.name]?.let(context::getString) ?: g.name
                // Inside the selected tab's highlight, so a large font's emoji never hides it.
                fitGlyph(this, dp(TAB_DP - 2 * TAB_INSET_X_DP), dp(BAR_DP - 2 * TAB_INSET_Y_DP))
            }
        }
        tabs.forEachIndexed { i, tab ->
            tab.isFocusable = false
            tab.setOnClickListener { feedback(it); select(i - 1) }
            tabRow.addView(tab, LayoutParams(dp(TAB_DP), dp(BAR_DP)))
        }
        select(selected.coerceAtMost(groups.size - 1))
    }

    /** Opens on the recently used emoji, or on the first category when there are none yet. */
    fun open() = select(if (prefs.recent.isNotEmpty() || groups.isEmpty()) RECENT else 0)

    fun applyTheme(theme: KeyboardTheme, keys: KeyboardStyle) {
        val colors = DeckPanelColors(theme, keys, resources.displayMetrics.density)
        // On the skin's deck, drawn by the keys' area behind the panel, as on the letters page (#593).
        if (colors.onDeck) background = null else setBackgroundColor(theme.deck)
        textColor = colors.text
        glow = colors.glow
        accent = theme.accent.top
        accentText = theme.accent.legend
        popupColor = theme.popup
        popupText = theme.popupText
        abc.applyTheme(theme, keys)
        empty.setTextColor(colors.hint)
        empty.panelGlow(glow)
        backspace.setImageDrawable(icon(R.drawable.ic_key_backspace, glow))
        backspace.imageTintList = ColorStateList.valueOf(textColor)
        refreshTabs()
        adapter.notifyDataSetChanged()
    }

    /** Closes the skin-tone popup and stops a held Backspace (when the panel goes away). */
    fun dismiss() {
        tonePopup?.dismiss()
        handler.removeCallbacks(repeat)
    }

    private fun select(index: Int) {
        selected = index
        cells = if (index == RECENT) {
            prefs.recent.map { Cell(it, null) }
        } else {
            groups.getOrNull(index)?.emoji?.map { Cell(prefs.toned(it), it) }.orEmpty()
        }
        empty.visibility = if (cells.isEmpty() && index == RECENT) VISIBLE else GONE
        adapter.notifyDataSetChanged()
        grid.setSelection(0)
        refreshTabs()
    }

    private fun refreshTabs() {
        tabs.forEachIndexed { i, tab ->
            val on = i - 1 == selected
            tab.background = if (on) InsetDrawable(
                GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(accent) },
                dp(TAB_INSET_X_DP), dp(TAB_INSET_Y_DP), dp(TAB_INSET_X_DP), dp(TAB_INSET_Y_DP),
            ) else null
            tab.setPadding(0, 0, 0, 0) // the highlight's insets are not padding: the emoji keeps the whole tab
            if (tab is ImageView) {
                // On the deck it may need the glow; on the selected tab's highlight it reads without.
                tab.setImageDrawable(icon(R.drawable.ic_tb_recent, if (on) null else glow))
                tab.imageTintList = ColorStateList.valueOf(if (on) accentText else textColor)
            }
        }
    }

    /** The icon [res], with [glow] round it if any. */
    private fun icon(res: Int, glow: LegendGlow?): Drawable {
        val d = checkNotNull(context.getDrawable(res)).mutate()
        return glow?.let { GlowDrawable(d, it, resources.displayMetrics.density) } ?: d
    }

    private fun pick(view: View, text: String) {
        feedback(view)
        prefs.use(text)
        onEmoji(text)
    }

    private fun showTones(anchor: View, emoji: Emoji) {
        tonePopup?.dismiss()
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(popupColor) }
        }
        val popup = PopupWindow(box, WRAP, WRAP, false)
        // One row for a single tone (plain + 5); two-person emoji get the plain one on top and a 5x5 grid.
        val rows = if (emoji.variants.size <= TONES) listOf(listOf(emoji.base) + emoji.variants)
            else listOf(listOf(emoji.base)) + emoji.variants.chunked(TONES)
        // The cells grow with the keys (#386), but the popup does not scroll: on a narrow phone they shrink
        // to fit the screen's width, and on one turned sideways the two-person grid's six rows to fit its
        // height; the emoji shrink with the cells.
        val screen = Rect().also { anchor.getWindowVisibleDisplayFrame(it) }
        val screenWidth = screen.width().takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val screenHeight = screen.height().takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val widthRoom = screenWidth - 2 * dp(TONE_MARGIN_DP) - box.paddingLeft - box.paddingRight
        val heightRoom = screenHeight - 2 * dp(TONE_MARGIN_DP) - box.paddingTop - box.paddingBottom
        val full = cellPx()
        val cell = minOf(popupCellWidth(full, full, widthRoom, rows.maxOf { it.size }), popupCellWidth(full, full, heightRoom, rows.size))
        val emojiSp = EMOJI_SP * scale * cell / full
        for (items in rows) {
            val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
            box.addView(row, LayoutParams(MATCH, WRAP))
            for (variant in items) row.addView(TextView(context).apply {
                text = variant
                gravity = Gravity.CENTER
                setTextColor(popupText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, emojiSp)
                setOnClickListener {
                    prefs.chooseTone(emoji.base, variant)
                    popup.dismiss()
                    pick(it, variant)
                    if (selected != RECENT) select(selected)
                }
            }, LayoutParams(cell, cell))
        }
        box.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        val x = ((anchor.width - box.measuredWidth) / 2)
        popup.isOutsideTouchable = true
        popup.showAsDropDown(anchor, x, -(anchor.height + box.measuredHeight))
        tonePopup = popup
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupBackspace() {
        backspace.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    feedback(v)
                    onBackspace()
                    handler.postDelayed(repeat, FIRST_REPEAT_MS)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(repeat)
            }
            true
        }
    }

    private inner class CellAdapter : BaseAdapter() {
        override fun getCount() = cells.size
        override fun getItem(position: Int) = cells[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val tv = convertView as? PanelText ?: PanelText(context).apply { gravity = Gravity.CENTER }
            // Set on every cell, also a reused one: the scale may have changed since it was made.
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, EMOJI_SP * scale)
            tv.layoutParams = AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, cellHeightPx())
            tv.text = cells[position].text
            fitGlyph(tv, cellPx(), cellHeightPx())
            tv.setTextColor(textColor) // only text-style symbols take it; color emoji keep their own colors
            tv.panelGlow(glow)
            return tv
        }
    }

    /**
     * Makes [v]'s emoji smaller when it would not fit [width] x [height] px (#462): the cells and the tabs
     * keep their size at a large font, and the largest font's emoji outgrow them. One that fits keeps its size.
     */
    private fun fitGlyph(v: TextView, width: Int, height: Int) {
        val key = GlyphFit(v.text.toString(), v.textSize, width, height)
        if (fits.size > MAX_FITS) fits.clear()
        val share = fits.getOrPut(key) { measureShare(v, width, height) }
        if (share < 1f) v.setTextSize(TypedValue.COMPLEX_UNIT_PX, v.textSize * share * FIT_MARGIN)
    }

    /** The share of its size [v]'s emoji may keep in [width] x [height] px ([KeyFit.boxShare]). */
    private fun measureShare(v: TextView, width: Int, height: Int): Float {
        // Laid out as the view lays it out: an emoji's own font is taller than the paint's metrics say.
        val text = v.text
        val builder = StaticLayout.Builder.obtain(text, 0, text.length, v.paint, Int.MAX_VALUE / 2)
            .setIncludePad(v.includeFontPadding)
        // The view makes room for the emoji font's own height (Android 9 and later).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) builder.setUseLineSpacingFromFallbacks(v.isFallbackLineSpacing)
        val line = builder.build()
        return KeyFit.boxShare(width.toFloat(), height.toFloat(), listOf(line.getLineMax(0) to line.height.toFloat()))
    }

    /** An emoji at a size (the font scale and the panel's scale are in it) in a box: what [fitGlyph] measured. */
    private data class GlyphFit(val text: String, val sizePx: Float, val width: Int, val height: Int)

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    private companion object {
        /** A category tab's width. */
        const val TAB_DP = 44
        /** The selected tab's highlight, this far inside the tab. */
        const val TAB_INSET_X_DP = 2
        const val TAB_INSET_Y_DP = 6
        /** A shrunk emoji is this much smaller again: its size and its height do not change in step to the pixel. */
        const val FIT_MARGIN = 0.97f
        /** About every emoji at one size: past it the measurements start again (the font or the scale changed). */
        const val MAX_FITS = 4096
        const val RECENT = -1
        /** Skin tones per row in the tone popup. */
        const val TONES = 5
        /** The tone popup keeps this far from the screen's edges. */
        const val TONE_MARGIN_DP = 4
        const val CELL_DP = 44
        /** A grid cell is this much taller than it is wide. */
        const val CELL_ROOM_DP = 4
        const val BAR_DP = 44
        const val EMOJI_SP = 26f
        const val FIRST_REPEAT_MS = 400L
        const val REPEAT_MS = 60L
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

        /** Tab icons by Unicode group name; an unknown group uses its first emoji. */
        val TAB_ICONS = mapOf(
            "Smileys & Emotion" to "😀",
            "People & Body" to "👋",
            "Animals & Nature" to "🐻",
            "Food & Drink" to "🍔",
            "Travel & Places" to "✈️",
            "Activities" to "⚽",
            "Objects" to "💡",
            "Symbols" to "❤️",
            "Flags" to "🏁",
        )

        /** What a screen reader says for a tab, by Unicode group name; an unknown group has its English name. */
        val TAB_NAMES = mapOf(
            "Smileys & Emotion" to R.string.emoji_group_smileys,
            "People & Body" to R.string.emoji_group_people,
            "Animals & Nature" to R.string.emoji_group_animals,
            "Food & Drink" to R.string.emoji_group_food,
            "Travel & Places" to R.string.emoji_group_travel,
            "Activities" to R.string.emoji_group_activities,
            "Objects" to R.string.emoji_group_objects,
            "Symbols" to R.string.emoji_group_symbols,
            "Flags" to R.string.emoji_group_flags,
        )
    }
}
