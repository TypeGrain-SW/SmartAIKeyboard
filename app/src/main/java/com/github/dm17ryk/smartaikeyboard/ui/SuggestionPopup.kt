package com.github.dm17ryk.smartaikeyboard.ui

import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.Typeface
import android.text.Layout
import android.text.TextDirectionHeuristics
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView.Item
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import kotlin.math.ceil

/** A key-style bubble that can also take taps after the original finger has gone up (#511). */
internal class SuggestionPopup(private val strip: SuggestionStripView) {
    private val context get() = strip.context
    private fun dp(value: Int) = (value * strip.resources.displayMetrics.density).toInt()
    private var window: PopupWindow? = null
    private var hovered: TextView? = null
    val showing get() = window?.isShowing == true

    fun show(items: List<Item>, theme: KeyboardTheme, scale: Float): Boolean {
        if (items.isEmpty() || !strip.isShown || strip.windowToken == null) return false
        if (showing) return true
        val keyboard = strip.rootView.findViewById<View>(R.id.keyboard_body) ?: strip.rootView
        val screen = Rect().also { strip.getWindowVisibleDisplayFrame(it) }
        val anchor = IntArray(2).also { strip.getLocationOnScreen(it) }
        val body = IntArray(2).also { keyboard.getLocationOnScreen(it) }
        val pad = dp(6)
        val inset = dp(12)
        val room = anchor[1] - screen.top - 2 * pad - dp(4)
        val limit = keyboard.width - 2 * pad
        if (room < items.size || limit <= 2 * inset) return false
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            background = popupTile(theme.popup, dp(14))
        }
        val rows = items.map { item ->
            TextView(context).apply {
                text = item.label
                contentDescription = item.label
                typeface = if (item.highlighted) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (item.highlighted) theme.accent.legend else theme.popupText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f * scale)
                setPadding(inset, 0, inset, 0)
                maxLines = 1
                // The keyboard language can differ from the phone's. Look through the quotes.
                val rtl = TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(text, 0, text.length)
                layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                val normal = if (item.highlighted) theme.accent.top else theme.popup
                background = popupTile(normal, dp(10)).apply {
                    // Outline the slide target even when it is already the Space pick.
                    setStroke(dp(2), ColorStateList(
                        arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf(android.R.attr.state_pressed), intArrayOf()),
                        intArrayOf(currentTextColor, currentTextColor, normal),
                    ))
                }
                isFocusable = true
                setOnClickListener {
                    if (showing) {
                        dismiss()
                        strip.onPick(item)
                    }
                }
            }
        }
        val width = minOf(limit, rows.maxOf { ceil(Layout.getDesiredWidth(it.text, it.paint)).toInt() } + 2 * inset + dp(2))
        val height = popupCellWidth(rows.maxOf { it.lineHeight } + dp(12), dp(48), room, rows.size)
        rows.forEach { row ->
            fit(row, width - 2 * inset, height)
            box.addView(row, LinearLayout.LayoutParams(width, height))
        }
        val w = width + 2 * pad
        val h = rows.size * height + 2 * pad
        val left = bubbleLeft(anchor[0], strip.width, w, body[0], body[0] + keyboard.width)
        // Focusable and touch-modal: Back and an outside tap dismiss without typing the key below.
        window = PopupWindow(box, w, h, true).apply {
            isClippingEnabled = false
            isOutsideTouchable = true
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            elevation = dp(4).toFloat()
            setOnDismissListener {
                hovered = null
                window = null
                Log.d(TAG, "Dismissed")
            }
            showAsDropDown(strip, left - anchor[0], -(strip.height + h), Gravity.LEFT)
        }
        Log.d(TAG, "Opened rows=${rows.size} width=$w height=$h")
        return true
    }

    /** Font hinting rounds individual glyphs. Re-measure after shrinking a long word. */
    private fun fit(row: TextView, width: Int, height: Int) {
        while (row.textSize > 1f) {
            val line = Layout.getDesiredWidth(row.text, row.paint)
            val share = minOf(width / line, height.toFloat() / row.lineHeight)
            if (share >= 1f) return
            row.setTextSize(TypedValue.COMPLEX_UNIT_PX, row.textSize * share * 0.98f)
        }
    }

    /** Unlike a key variant, a row must actually be under the finger, including at release. */
    fun slide(rawX: Float, rawY: Float, release: Boolean) {
        val box = window?.contentView as? LinearLayout ?: return
        val loc = IntArray(2).also { box.getLocationOnScreen(it) }
        val x = rawX - loc[0]
        val y = rawY - loc[1]
        val index = (0 until box.childCount).indexOfFirst {
            val row = box.getChildAt(it)
            x >= row.left && x < row.right && y >= row.top && y < row.bottom
        }
        val target = box.getChildAt(index) as? TextView
        if (target !== hovered) {
            hovered?.isSelected = false
            hovered = target
            target?.isSelected = true
            Log.d(TAG, "Slide row=$index")
        }
        if (release) {
            Log.d(TAG, "Release row=$index")
            target?.performClick()
        }
    }

    fun dismiss() { window?.dismiss() }

    private companion object {
        const val TAG = "SuggestionPopup"
    }
}
