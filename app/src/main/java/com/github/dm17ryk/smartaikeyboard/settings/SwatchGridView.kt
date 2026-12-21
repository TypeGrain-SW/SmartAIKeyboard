package com.github.dm17ryk.smartaikeyboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.github.dm17ryk.smartaikeyboard.R
import kotlin.math.min

/**
 * A grid of round color swatches ([colors], [COLUMNS] per row); tapping one calls [onPick] with its index.
 * The [chosen] one wears a ring; -1 marks none (the color comes from somewhere else). Each swatch is its own
 * item for TalkBack and the keyboard, read by its name in [names], and selecting one there picks it too.
 */
@SuppressLint("ViewConstructor")
class SwatchGridView(
    context: Context,
    private val colors: List<Int>,
    private val names: List<String>,
    private val onPick: (Int) -> Unit,
) : View(context) {

    var chosen = -1
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            access.invalidateRoot()
        }

    /** Ring color of the chosen swatch (the theme's accent reads well on the settings page). */
    var ringColor = 0xFF888888.toInt()
        set(value) { field = value; invalidate() }

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rows get() = (colors.size + COLUMNS - 1) / COLUMNS
    private val access = Access()

    init {
        isClickable = true
        isFocusable = true
        // The grid's own name; TalkBack reads each swatch as a child of it.
        contentDescription = context.getString(R.string.lights_pressed_colors)
        ViewCompat.setAccessibilityDelegate(this, access)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val cell = w / COLUMNS
        setMeasuredDimension(w, cell * rows)
    }

    override fun onDraw(canvas: Canvas) {
        val cell = width / COLUMNS.toFloat()
        val r = min(cell / 2f - 5 * density, MAX_RADIUS_DP * density)
        val focused = if (isFocused) access.keyboardFocusedVirtualViewId else ExploreByTouchHelper.INVALID_ID
        colors.forEachIndexed { i, c ->
            val cx = (i % COLUMNS + 0.5f) * cell
            val cy = (i / COLUMNS + 0.5f) * cell
            fill.color = c
            canvas.drawCircle(cx, cy, r, fill)
            // A faint outline so white and cream stand out on a light page.
            ring.color = OUTLINE
            ring.strokeWidth = density
            canvas.drawCircle(cx, cy, r, ring)
            if (i == chosen && isEnabled) {
                ring.color = ringColor
                ring.strokeWidth = 2.5f * density
                canvas.drawCircle(cx, cy, r + 3.5f * density, ring)
            }
            if (i == focused) {
                // The keyboard focus: a thin ring outside the chosen one.
                ring.color = ringColor
                ring.strokeWidth = density
                canvas.drawCircle(cx, cy, r + 6f * density, ring)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        if (event.actionMasked == MotionEvent.ACTION_UP) indexAt(event.x, event.y)?.let { pick(it) }
        return true
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        invalidate()
        access.invalidateRoot()
    }

    // TalkBack's explore-by-touch and the keyboard (arrows to move, Enter to pick) go through the helper.
    override fun dispatchHoverEvent(event: MotionEvent): Boolean = access.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = access.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        access.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    /** Selects swatch [i] the way a tap does, from a touch, TalkBack or the keyboard. */
    private fun pick(i: Int) {
        if (!isEnabled || i !in colors.indices) return
        chosen = i
        onPick(i)
        access.sendEventForVirtualView(i, AccessibilityEvent.TYPE_VIEW_CLICKED)
    }

    /**
     * The swatch under [x], [y], or null off the grid (a finger lifted after sliding off it picks nothing)
     * and between the last swatch and the end of its row.
     */
    private fun indexAt(x: Float, y: Float): Int? {
        if (width == 0 || x < 0f || y < 0f || x >= width || y >= height) return null
        val cell = width / COLUMNS.toFloat()
        val col = (x / cell).toInt().coerceIn(0, COLUMNS - 1)
        val row = (y / cell).toInt().coerceIn(0, rows - 1)
        val i = row * COLUMNS + col
        return if (i < colors.size) i else null
    }

    /** One virtual view per swatch: its name, its cell and whether it is the chosen one. */
    private inner class Access : ExploreByTouchHelper(this) {
        override fun getVirtualViewAt(x: Float, y: Float): Int = indexAt(x, y) ?: INVALID_ID

        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            ids.addAll(colors.indices)
        }

        @Suppress("DEPRECATION") // ExploreByTouchHelper requires the bounds in the parent
        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            node.contentDescription = names.getOrElse(id) { hex(colors[id]) }
            val cell = width / COLUMNS
            val left = id % COLUMNS * cell
            val top = id / COLUMNS * cell
            node.setBoundsInParent(Rect(left, top, left + cell, top + cell))
            node.isCheckable = true
            node.isChecked = id == chosen
            node.isEnabled = isEnabled
            node.isFocusable = isEnabled
            if (isEnabled) node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK || !isEnabled) return false
            pick(id)
            return true
        }

        override fun onVirtualViewKeyboardFocusChanged(id: Int, hasFocus: Boolean) = invalidate()
    }

    private companion object {
        const val COLUMNS = 8
        const val MAX_RADIUS_DP = 16f

        fun hex(c: Int) = "#%06X".format(c and 0xFFFFFF)
    }
}
