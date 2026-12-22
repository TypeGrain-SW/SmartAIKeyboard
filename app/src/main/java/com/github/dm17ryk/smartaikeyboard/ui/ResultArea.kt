package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.text.Layout
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import kotlin.math.ceil

/**
 * A tool's [result] over its one-line [status], shared by the AI panels, with a small Report at the end of
 * the status line while there is an AI result to report (#676). The line is too low for a finger, so the
 * button reaches up over the result's last corner, where nothing else takes taps.
 */
@SuppressLint("ViewConstructor") // built in code only
internal class ResultArea(context: Context, result: View, private val status: TextView) : FrameLayout(context) {

    var onReport: () -> Unit = {}
    var feedback: (View) -> Unit = {}

    private val report = TextView(context).apply {
        text = "⚑ ${context.getString(R.string.ai_report_button)}"
        contentDescription = context.getString(R.string.ai_report_action)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        maxLines = 1
        gravity = Gravity.CENTER
        // Its text sits on the status line, the lowest part of its touch area.
        setPaddingRelative(dp(SIDE_DP), dp(TOUCH_DP - STATUS_DP), dp(SIDE_DP), 0)
        minWidth = dp(TOUCH_DP)
        isFocusable = false
        visibility = GONE
        setOnClickListener { feedback(it); onReport() }
    }

    init {
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(result, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(status, LinearLayout.LayoutParams(MATCH, dp(STATUS_DP)))
        }, LayoutParams(MATCH, MATCH))
        addView(report, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(TOUCH_DP), Gravity.BOTTOM or Gravity.END))
    }

    /** Shows or hides Report; the status line ends before it. */
    fun setReportable(on: Boolean) {
        report.visibility = if (on) VISIBLE else GONE
        // Its width from its text, not from measure(): measured outside a layout pass, a view already laid
        // out draws its text in the wrong place.
        val width = ceil(Layout.getDesiredWidth(report.text, report.paint)).toInt() + 2 * dp(SIDE_DP)
        status.setPaddingRelative(dp(SIDE_DP), 0, if (on) maxOf(width, dp(TOUCH_DP)) else dp(SIDE_DP), 0)
    }

    fun setTextColor(color: Int) = report.setTextColor(color)

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    private companion object {
        const val STATUS_DP = 20
        const val TOUCH_DP = PanelControl.TOUCH_DP
        const val SIDE_DP = 12
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    }
}
