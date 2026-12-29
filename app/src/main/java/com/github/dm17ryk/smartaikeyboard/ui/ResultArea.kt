package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.text.Layout
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import kotlin.math.abs
import kotlin.math.ceil

/**
 * A tool's [result] over its one-line [status], shared by the AI panels, with a small Report at the end of
 * the status line while there is an AI result to report (#676). The line is too low for a finger, so a tap
 * just above it, on the result's last corner, counts too; a finger that moves there scrolls the result.
 * A translation by Google has Google's badge in the same place ([setGoogle], #917).
 */
@SuppressLint("ViewConstructor") // built in code only
internal class ResultArea(context: Context, result: View, private val status: TextView) : FrameLayout(context) {

    var onReport: () -> Unit = {}
    var feedback: (View) -> Unit = {}

    /** Takes touches on the status line only; the part over the result is left to it, see [dispatchTouchEvent]. */
    private val report: TextView = @SuppressLint("AppCompatCustomView") object : TextView(context) {
        @SuppressLint("ClickableViewAccessibility") // performClick is called as usual, by super or by a tap above
        override fun onTouchEvent(event: MotionEvent): Boolean =
            if (event.actionMasked == MotionEvent.ACTION_DOWN && event.y < height - dp(STATUS_DP)) false else super.onTouchEvent(event)
    }.apply {
        text = "⚑ ${context.getString(R.string.ai_report_button)}"
        contentDescription = context.getString(R.string.ai_report_action)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        maxLines = 1
        gravity = Gravity.CENTER
        // Its text sits on the status line, the lowest part of its touch area.
        setPaddingRelative(dp(SIDE_DP), dp(TOUCH_DP - STATUS_DP), dp(SIDE_DP), 0)
        minWidth = dp(TOUCH_DP)
        // Unlike the bar's buttons: a D-pad and a switch must reach it.
        isFocusable = true
        visibility = GONE
        setOnClickListener { feedback(it); onReport() }
    }

    /** Google's own picture, never changed: its rules ask for it next to every translation it made (#917). */
    private val badge = ImageView(context).apply {
        setImageResource(R.drawable.google_translate_white)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = context.getString(R.string.translate_google_badge)
        visibility = GONE
    }

    init {
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(result, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(status, LinearLayout.LayoutParams(MATCH, dp(STATUS_DP)))
        }, LayoutParams(MATCH, MATCH))
        addView(report, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(TOUCH_DP), Gravity.BOTTOM or Gravity.END))
        addView(badge, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(STATUS_DP), Gravity.BOTTOM or Gravity.END).apply { marginEnd = dp(SIDE_DP) })
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    /** A finger went down over the result, in Report's reach, and has not moved: lifting it is a tap on Report. */
    private var tapAbove = false
    private var downX = 0f
    private var downY = 0f

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val taken = super.dispatchTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                tapAbove = report.visibility == VISIBLE && event.x >= report.left && event.x < report.right &&
                    event.y >= report.top && event.y < report.bottom - dp(STATUS_DP)
                // Nothing under the finger scrolls: the lift must still come here.
                return taken || tapAbove
            }
            MotionEvent.ACTION_MOVE -> if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) tapAbove = false
            MotionEvent.ACTION_UP -> if (tapAbove) {
                tapAbove = false
                report.performClick()
            }
            else -> tapAbove = false
        }
        return taken
    }

    /**
     * Shows [text] in the status line. [whole]: a problem that says what to do next takes the lines it needs,
     * up to [WHOLE_LINES], from the result above; anything else keeps to one line.
     */
    fun setStatus(text: String, whole: Boolean = false) {
        status.text = text
        status.maxLines = if (whole) WHOLE_LINES else 1
        val height = if (whole) ViewGroup.LayoutParams.WRAP_CONTENT else dp(STATUS_DP)
        status.minHeight = dp(STATUS_DP)
        if (status.layoutParams.height != height) status.layoutParams = status.layoutParams.apply { this.height = height }
    }

    /** Shows or hides Report; the status line ends before it. */
    fun setReportable(on: Boolean) {
        report.visibility = if (on) VISIBLE else GONE
        endStatus()
    }

    /** Shows or hides Google's badge, for a translation that Google Translate made; the status line ends before it. */
    fun setGoogle(on: Boolean) {
        badge.visibility = if (on) VISIBLE else GONE
        endStatus()
    }

    /** The badge that reads best on the panel's [deck]. */
    fun setDeck(deck: Int) = badge.setImageResource(googleBadge(deck))

    /** Ends the status line before what stands at its end: Report (an AI result) or the badge (Google's), never both. */
    private fun endStatus() {
        val end = when {
            // Its width from its text, not from measure(): measured outside a layout pass, a view already laid
            // out draws its text in the wrong place.
            report.visibility == VISIBLE ->
                maxOf(ceil(Layout.getDesiredWidth(report.text, report.paint)).toInt() + 2 * dp(SIDE_DP), dp(TOUCH_DP))
            badge.visibility == VISIBLE -> badge.drawable.intrinsicWidth + 2 * dp(SIDE_DP)
            else -> dp(SIDE_DP)
        }
        status.setPaddingRelative(dp(SIDE_DP), 0, end, 0)
    }

    fun setTextColor(color: Int) = report.setTextColor(color)

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    companion object {
        private const val STATUS_DP = 20
        private const val WHOLE_LINES = 4
        private const val TOUCH_DP = PanelControl.TOUCH_DP
        private const val SIDE_DP = 12
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WHITE = 0xFFFFFFFF.toInt()
        /** The gray of the words on Google's color and grayscale badges. */
        private const val BADGE_GRAY = 0xFF757575.toInt()
        /** A deck with more color than this would swallow one of the logo's colors. */
        private const val NEUTRAL_SPREAD = 40

        /** Google's three badges (#917): white on a dark [deck], color (the one it prefers) on a light neutral one, gray on a light colored one. */
        fun googleBadge(deck: Int): Int {
            if (ThemeColors.contrast(WHITE, deck) >= ThemeColors.contrast(BADGE_GRAY, deck)) return R.drawable.google_translate_white
            val channels = listOf(deck shr 16 and 0xFF, deck shr 8 and 0xFF, deck and 0xFF)
            return if (channels.max() - channels.min() > NEUTRAL_SPREAD) R.drawable.google_translate_gray else R.drawable.google_translate_color
        }
    }
}
