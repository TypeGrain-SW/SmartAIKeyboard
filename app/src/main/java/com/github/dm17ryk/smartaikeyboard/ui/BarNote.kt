package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity

/**
 * The short note in a panel's bottom bar, next to ABC (the clipboard, tools and editing panels).
 *
 * It shows up to [mostLines] lines, but only as many whole lines as the bar's height holds: at a
 * large font a second line that would be cut through its letters is left out, and the line before
 * it ends in an ellipsis instead (#462).
 */
@SuppressLint("AppCompatCustomView")
internal class BarNote(context: Context, private val mostLines: Int = MOST_LINES) : PanelText(context) {

    init {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP)
        maxLines = mostLines
        ellipsize = TextUtils.TruncateAt.END
        val side = (resources.displayMetrics.density * SIDE_DP).toInt()
        setPadding(side, 0, side, 0)
        gravity = Gravity.CENTER_VERTICAL
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val bounded = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED &&
            MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED
        if (bounded) {
            val width = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
            val room = MeasureSpec.getSize(heightMeasureSpec) - compoundPaddingTop - compoundPaddingBottom
            val lines = linesThatFit(width, room)
            if (lines != maxLines) maxLines = lines // depends only on the text and the room: settles at once
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** The most lines, up to [mostLines], that [room] px holds whole when the text is [width] px wide. */
    private fun linesThatFit(width: Int, room: Int): Int {
        if (width <= 0 || text.isNullOrEmpty()) return mostLines
        return (mostLines downTo 2).firstOrNull { layoutOf(width, it).height <= room } ?: 1
    }

    /**
     * The text laid out as this view lays it out, at most [lines] lines: the same paint, padding, spacing,
     * line breaking, hyphenation, direction and alignment, so it breaks into the same lines.
     */
    private fun layoutOf(width: Int, lines: Int): Layout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(layout?.alignment ?: Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(includeFontPadding)
            .setLineSpacing(lineSpacingExtra, lineSpacingMultiplier)
            .setBreakStrategy(breakStrategy)
            .setHyphenationFrequency(hyphenationFrequency)
            .setMaxLines(lines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setUseLineSpacingFromFallbacks(isFallbackLineSpacing)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) setTextDirection(textDirectionHeuristic)
            }
            .build()

    companion object {
        const val MOST_LINES = 2
        private const val TEXT_SP = 12f
        private const val SIDE_DP = 12
    }
}
