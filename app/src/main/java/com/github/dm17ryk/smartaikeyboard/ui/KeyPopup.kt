package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.LocaleList
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import kotlin.math.ceil

/**
 * The bubbles above a key: the preview of a tapped key, and the grid of alternatives shown on a
 * long press. The grid grows upwards from the key, its first row right above it, with the first
 * option over the key itself; sliding the finger in any direction picks an option.
 */
class KeyPopup(private val context: Context) {

    private fun dp(v: Int) = (context.resources.displayMetrics.density * v).toInt()

    private var background = 0xFF333333.toInt()
    private var textColor = 0xFFFFFFFF.toInt()
    private var selectedColor = SELECTED_COLOR

    /**
     * How much larger than at 100% the preview and the options are drawn: the keys' legends' growth with
     * their height ([KeyboardSize.legendScale], #386). The bubbles follow the key's size already.
     */
    var textScale: Float = 1f

    /** Colors of the bubble, its text and the picked option (from the keyboard theme). */
    fun setColors(background: Int, text: Int, selected: Int = selectedColor) {
        this.background = background
        textColor = text
        selectedColor = selected
    }

    private fun rounded(color: Int, radiusDp: Int) = popupTile(color, dp(radiusDp))

    // ---- state ----
    /** The previews, in turns: the last key's may still be fading out as the next one's comes (#894). */
    private val previews = List(2) { PreviewBubble(context) }
    private var previewAt = 0
    /** The letters of each of them, kept from tap to tap (#1120, #1143). */
    private val previewTiles = List(previews.size) { PreviewTiles() }
    private val stage = PreviewStage()
    /** The window of the long-press grid. */
    private var popup: PopupWindow? = null
    private var grid: LinearLayout? = null
    /** The key that [grid] belongs to. */
    private var gridKey: View? = null
    /** Option views by grid position: rows[0] is the row right above the key. */
    private var rows: List<List<TextView>> = emptyList()
    /** Option views in the order the options were given. */
    private var cells: List<TextView> = emptyList()
    private var selectedIndex = 0

    /** Preview of a tapped key: one tile above it. */
    fun showSingle(anchor: View, text: String) {
        hideAll()
        previewAt = (previewAt + 1) % previews.size
        val tiles = previewTiles[previewAt]
        val tile = tiles.of(text)
        val bubble = previews[previewAt]
        val (wantW, wantH) = bubble.fill(tile, tiles.ground(), dp(4))
        val w = maxOf(wantW, anchor.width)
        val h = maxOf(wantH, previewHeight(anchor.height))
        val screen = Rect().also { anchor.getWindowVisibleDisplayFrame(it) }
        val loc = IntArray(2).also { anchor.getLocationOnScreen(it) }
        val left = if (screen.isEmpty) loc[0] + (anchor.width - w) / 2 else bubbleLeft(loc[0], anchor.width, w, screen.left, screen.right)
        // The bubble stands on the key's top edge, in the coordinates of the keyboard's window.
        val at = IntArray(2).also { anchor.getLocationInWindow(it) }
        stage.hold(bubble.box, anchor)
        bubble.show(x = at[0] + left - loc[0], y = at[1] - h, w, h, elevation = dp(4).toFloat())
    }

    /**
     * The letters one bubble has shown, each laid out once (#1143): laying one out was half of the work of a tap.
     * They are made anew when their look changes.
     */
    private inner class PreviewTiles {
        private var look: PreviewLook? = null
        private val kept = object : LinkedHashMap<String, TextView>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TextView>) = size > KEPT_TILES
        }
        private var ground: Drawable? = null
        private var groundColor = 0
        private var groundRadius = 0

        fun of(text: String): TextView {
            val res = context.resources
            val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, PREVIEW_SP * textScale, res.displayMetrics)
            val now = PreviewLook(textColor, px, res.configuration.locales)
            if (now != look) { look = now; kept.clear() }
            return kept.getOrPut(text) { TextView(context).apply { asOption(text, PREVIEW_SP) } }
        }

        /** The bubble's background in the color set now. */
        fun ground(): Drawable {
            val radius = dp(PREVIEW_RADIUS_DP)
            ground?.let { if (groundColor == background && groundRadius == radius) return it }
            groundColor = background
            groundRadius = radius
            return popupTile(background, radius).also { ground = it }
        }
    }

    /** What a preview's letter is laid out with, besides its text. */
    private data class PreviewLook(val color: Int, val sizePx: Float, val locales: LocaleList)

    private fun previewHeight(keyHeight: Int) = (keyHeight * 1.3f).toInt()

    /**
     * How far the previews of the [labels] reach, with their shadow, above keys [keyHeight] pixels tall at the scale
     * set now: a line of them all is as tall as the tallest, whatever fonts they need.
     */
    fun previewReach(keyHeight: Int, labels: List<String>): Int {
        val line = TextView(context).apply { asOption(labels.joinToString(""), PREVIEW_SP) }
        line.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        return maxOf(line.measuredHeight + 2 * dp(4), previewHeight(keyHeight)) + dp(SHADOW_DP)
    }

    internal val bubblesForTests: List<View> get() = previews.map { it.box }

    internal val previewForTests: View? get() = previews.firstOrNull { it.shown }?.box

    /**
     * Long press: the [options] in a grid of up to [maxColumns] per row ([popupColumns]). Option 0 starts picked
     * and sits over the key, so releasing without moving types it. With an [icon], option 0 is drawn as it (#948).
     */
    fun showMulti(anchor: View, options: List<String>, maxColumns: Int = popupColumns(options.size), icon: Int? = null) {
        hideAll()
        val opts = options.ifEmpty { listOf("") }
        val columns = minOf(maxColumns, opts.size)
        val rowCount = ceil(opts.size / columns.toDouble()).toInt()
        // Option 0 goes in the column nearest the key, with the grid kept on screen.
        val screen = Rect().also { anchor.getWindowVisibleDisplayFrame(it) }
        val loc = IntArray(2).also { anchor.getLocationOnScreen(it) }
        val keyCenter = loc[0] + anchor.width / 2
        val pad = dp(PAD_DP)
        // The grid grows up from the key and does not scroll: its rows, as tall as the key, shrink to fit the
        // room above it, which a phone turned sideways at a tall keyboard (#386) does not always have.
        val roomAbove = if (screen.isEmpty) Int.MAX_VALUE else loc[1] - screen.top - dp(4) - 2 * pad
        val cellH = popupCellWidth(maxOf(dp(MIN_CELL_DP), (anchor.height * 0.95f).toInt()), 0, roomAbove, rowCount)
        val cellW = popupCellWidth(anchor.width, dp(MIN_CELL_DP), screen.width() - 2 * dp(4) - 2 * pad, columns)
        val gridW = columns * cellW + 2 * pad
        val minLeft = screen.left + dp(4)
        val left = (keyCenter - cellW / 2 - pad).coerceIn(minLeft, maxOf(minLeft, screen.right - dp(4) - gridW))
        val firstColumn = ((keyCenter - left - pad) / cellW).coerceIn(0, columns - 1)

        selectedIndex = 0
        val built = ArrayList<List<TextView>>()
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // Columns are counted from the screen's left edge, so the rows must not be mirrored in RTL.
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(pad, pad, pad, pad)
            background = rounded(this@KeyPopup.background, 14)
        }
        for (r in 0 until rowCount) {
            val rowOptions = opts.subList(r * columns, minOf(opts.size, (r + 1) * columns))
            val rowView = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            val views = ArrayList<TextView>()
            // Each row starts at the key's column and wraps around, so option 0 is over the key.
            for (position in 0 until columns) {
                val text = rowOptions.getOrNull((position - firstColumn).mod(columns))
                val v = optionView(text.orEmpty(), selected = false)
                if (text == null) v.visibility = View.INVISIBLE else fitCell(v, cellW - 2 * dp(OPTION_INSET_DP), cellH)
                rowView.addView(v, LinearLayout.LayoutParams(cellW, cellH))
                views += v
            }
            built += views
            layout.addView(rowView, 0) // later rows go above the earlier ones
        }
        cells = opts.indices.map { i -> built[i / columns][(i % columns + firstColumn) % columns] }
        if (icon != null) cells.firstOrNull()?.let { drawIcon(it, icon, cellW, cellH) }
        rows = built
        grid = layout
        gridKey = anchor
        show(layout, anchor, gridW, rowCount * cellH + 2 * pad, xOff = left - loc[0])
        cells.firstOrNull()?.let(::highlight)
    }

    /** Called on every move during a long press: picks the option under the finger (clamped to the grid). */
    fun selectByTouch(rawX: Float, rawY: Float): Int {
        val g = grid ?: return selectedIndex
        val loc = IntArray(2).also { g.getLocationOnScreen(it) }
        val x = rawX - loc[0]
        val y = rawY - loc[1]
        // The finger usually starts below the grid, on the key: that is the first row.
        val rowIndex = rows.indices.minByOrNull { r -> distance(y, rowSpan(r)) } ?: return selectedIndex
        val best = rows[rowIndex].filter { it.visibility == View.VISIBLE }
            .minByOrNull { v -> kotlin.math.abs(x - ((v.parent as View).left + v.left + v.width / 2f)) }
            ?: return selectedIndex
        val index = cells.indexOf(best)
        if (index >= 0 && index != selectedIndex) {
            selectedIndex = index
            highlight(best)
        }
        return selectedIndex
    }

    fun getSelected(): String? = cells.getOrNull(selectedIndex)?.text?.toString()

    /** Which of the options given to [showMulti] is picked now; -1 while no grid is shown. */
    fun pickedIndex(): Int = if (cells.isEmpty()) -1 else selectedIndex

    /** Whether the grid shown is that of [anchor]: all keys share this popup, and another finger's key closes it or opens its own. */
    fun isOpenFor(anchor: View): Boolean = gridKey === anchor

    fun hideAll() {
        popup?.dismiss(); popup = null
        grid = null; gridKey = null; rows = emptyList(); cells = emptyList()
        previews.forEach { it.hide() }
    }

    /** The keyboard goes away: every bubble goes at once. */
    fun release() {
        hideAll()
        previews.forEach { it.drop() }
        stage.clear()
    }

    // ---- helpers ----

    private fun rowSpan(r: Int): ClosedFloatingPointRange<Float> {
        val rowView = rows[r].first().parent as View
        return rowView.top.toFloat()..rowView.bottom.toFloat()
    }

    private fun distance(y: Float, span: ClosedFloatingPointRange<Float>): Float = when {
        y < span.start -> span.start - y
        y > span.endInclusive -> y - span.endInclusive
        else -> 0f
    }

    private fun highlight(selected: TextView) {
        cells.forEach { v -> v.background = if (v === selected) rounded(selectedColor, 10) else null }
    }

    private fun optionView(text: String, selected: Boolean) = TextView(context).apply {
        asOption(text, OPTION_SP)
        if (selected) background = rounded(selectedColor, 10)
    }

    /** Shows [text] at [sp], in the colors and at the scale set now. */
    private fun TextView.asOption(text: String, sp: Float) {
        this.text = text
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * textScale)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(textColor)
        includeFontPadding = false
        maxLines = 1
    }

    /**
     * Shrinks an option that does not fit its cell to [width] by [height] pixels: one wider than it, such as
     * ".com", or any in rows shrunk to fit above the key; a single letter otherwise keeps its full size.
     * The options grow with the keys' height (#386), the cells do not always.
     */
    private fun fitCell(v: TextView, width: Int, height: Int) {
        val line = v.paint.fontMetrics.let { it.descent - it.ascent }
        val share = KeyFit.boxShare(width.toFloat(), height.toFloat(), listOf(v.paint.measureText(v.text.toString()) to line))
        if (share < 1f) v.setTextSize(TypedValue.COMPLEX_UNIT_PX, v.textSize * share)
    }

    /** Draws [icon] in the middle of the option [v], as large as the options' letters. */
    private fun drawIcon(v: TextView, icon: Int, cellW: Int, cellH: Int) {
        val size = minOf((dp(ICON_DP) * textScale).toInt(), cellW, cellH)
        val drawing = context.getDrawable(icon)?.mutate() ?: return
        drawing.setTint(textColor)
        drawing.setBounds(0, 0, size, size)
        v.setCompoundDrawablesRelative(drawing, null, null, null)
        v.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        v.setPaddingRelative((cellW - size) / 2, 0, 0, 0)
    }

    private fun show(content: View, anchor: View, w: Int, h: Int, xOff: Int) {
        val pw = PopupWindow(content, w, h, false).apply {
            isClippingEnabled = false
            isOutsideTouchable = false
            isTouchable = false
            elevation = dp(4).toFloat()
        }
        popup = pw
        pw.showAsDropDown(anchor, xOff, -(anchor.height + h))
    }

    companion object {
        private const val MIN_CELL_DP = 36
        private const val PAD_DP = 6
        private const val ICON_DP = 24
        /** An option shrunk to fit keeps this much room at each side of its cell. */
        private const val OPTION_INSET_DP = 2
        /** The tapped key's preview and the long-press options, at 100% (#386: [textScale] grows them). */
        private const val PREVIEW_SP = 26f
        private const val PREVIEW_RADIUS_DP = 10
        /** How many letters a bubble keeps: more than a page of keys has. */
        private const val KEPT_TILES = 48
        /** The room the preview's shadow has above it. */
        private const val SHADOW_DP = 8
        const val OPTION_SP = 22f
        /** The picked option's color, also in lens mode's extra characters (#401). */
        const val SELECTED_COLOR = 0xFF3D7BFF.toInt()
    }
}

/** The bubble and its rounded selection, shared by key variants and the suggestion list. */
internal fun popupTile(color: Int, radiusPx: Int) = GradientDrawable().apply {
    cornerRadius = radiusPx.toFloat()
    setColor(color)
}

/**
 * Where a bubble [width] pixels wide goes over a key: centred on it, but kept between [screenLeft] and
 * [screenRight]. The preview of a key at the screen's edge is wider than the key once the legends grow
 * with the keys' height (#386), and would otherwise hang off the screen.
 */
internal fun bubbleLeft(keyLeft: Int, keyWidth: Int, width: Int, screenLeft: Int, screenRight: Int): Int =
    (keyLeft + (keyWidth - width) / 2).coerceIn(screenLeft, maxOf(screenLeft, screenRight - width))

/**
 * How many of [count] options go in a row of the long-press grid, and of the lens's (#401): five, and more only
 * when three rows of five do not hold them, as on a page of several languages (#981), so that the grid stays low
 * enough for the room above the key. Ten at most: a phone 360 dp wide has a finger's width for each.
 */
internal fun popupColumns(count: Int): Int = minOf(count, ((count + 2) / 3).coerceIn(5, 10))

/** Fit the requested number of cells in the room available, even on a short landscape screen. */
internal fun popupCellWidth(keyWidth: Int, minCell: Int, available: Int, columns: Int): Int =
    minOf(maxOf(minCell, keyWidth), maxOf(1, available / maxOf(1, columns)))
