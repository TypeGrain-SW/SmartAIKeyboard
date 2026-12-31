package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/**
 * The room between the halves of the split keyboard (#1123) in one row. No key, but a press within [reachPx] of a
 * half goes to the key at that half's inner edge: a thumb that lands just past it meant that key, and on the
 * standard keyboard there would be a key under it. The middle of a wider gap types nothing.
 */
@SuppressLint("ViewConstructor")
internal class SplitGap(context: Context, reachPx: Int) : FrameLayout(context) {

    init {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        // Two views, so that both thumbs can be on the two sides of one gap at the same time.
        for (left in listOf(true, false)) {
            addView(Edge(context, left), LayoutParams(reachPx, ViewGroup.LayoutParams.MATCH_PARENT, if (left) Gravity.LEFT else Gravity.RIGHT))
        }
    }

    /** The strip beside one half: hands its touches to the cell that ends ([atLeft]) or starts where the gap does. */
    private inner class Edge(context: Context, private val atLeft: Boolean) : View(context) {
        private var target: View? = null

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            val gap = this@SplitGap
            val action = ev.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                val row = gap.parent as? ViewGroup ?: return false
                target = (0 until row.childCount).map(row::getChildAt)
                    .firstOrNull { it !== gap && if (atLeft) it.right == gap.left else it.left == gap.right }
            }
            val cell = target ?: return false
            val copy = MotionEvent.obtain(ev)
            copy.offsetLocation((gap.left + left - cell.left).toFloat(), 0f)
            val handled = cell.dispatchTouchEvent(copy)
            copy.recycle()
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) target = null
            return handled
        }

    }
}
