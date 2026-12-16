package com.github.dm17ryk.smartaikeyboard.ui.letters

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ui.KeyLegend
import com.github.dm17ryk.smartaikeyboard.ui.LegendFit
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A styled key letter (#487) is fitted by its own ink, not by the legend font: the style keeps its
 * proportions whatever the font is, so a condensed font says a W is narrower than the W drawn. And its
 * glow, a shadow on a path, stays below Android 9, where a hardware canvas does not draw one.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real font widths and path bounds
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
class StyledLegendFitTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val condensed: Typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)

    @Test
    fun `a styled W on a narrow key at a large size with a condensed font fits its key and clears its hint`() {
        val label = StyledLegendView(context, LetterStyle.BLOCK)
        val key = key(label)
        val w = key.legend.main
        val ink = inkOf(label, w)
        val hint = inkOf(key.hint)
        // Inside the key, give or take the pixel of slack every label's fit has for the views' rounding.
        val box = RectF(-SLACK, -SLACK, KEY_W + SLACK, KEY_H + SLACK)
        assertTrue("the W $ink inside the key $box", box.contains(ink))
        assertFalse("the W $ink clear of the hint $hint", RectF.intersects(ink, hint))
    }

    @Test
    fun `the condensed font says the W is narrower than its style draws it, so the font would not fit it`() {
        val styled = key(StyledLegendView(context, LetterStyle.BLOCK)).share
        val font = key(TextView(context)).share
        val drawn = LetterPaths.of(context, "W", LetterStyle.BLOCK, FULL_PX)!!.bounds.width()
        val measured = TextView(context).apply { typeface = condensed }.paint.apply { textSize = FULL_PX }.measureText("W")
        assertTrue("the style draws W $drawn px wide, the font measures $measured px", drawn > measured)
        assertTrue("fitted by its ink ($styled), the W is drawn smaller than the font allows ($font)", styled < font)
    }

    @Test
    fun `a letter the style does not draw is still fitted by the font`() {
        val label = StyledLegendView(context, LetterStyle.BLOCK)
        val plain = TextView(context)
        assertEquals(key(plain, form = ",").share, key(label, form = ",").share, 0.0001f)
    }

    @Test
    @Config(sdk = [27])
    fun `below Android 9 a glowing styled letter draws in a software layer, and back without the glow`() {
        val view = StyledLegendView(context, LetterStyle.DIAL)
        assertEquals(View.LAYER_TYPE_NONE, view.layerType)
        view.setShadowLayer(12f, 0f, 0f, Color.WHITE)
        assertEquals(View.LAYER_TYPE_SOFTWARE, view.layerType)
        view.setShadowLayer(0f, 0f, 0f, 0)
        assertEquals(View.LAYER_TYPE_NONE, view.layerType)
    }

    @Test
    fun `from Android 9 the glow is drawn on the hardware canvas, without a layer`() {
        val view = StyledLegendView(context, LetterStyle.DIAL)
        view.setShadowLayer(12f, 0f, 0f, Color.WHITE)
        assertEquals(View.LAYER_TYPE_NONE, view.layerType)
    }

    private class Key(val legend: KeyLegend, val hint: TextView, val share: Float)

    /** A narrow key with [label] showing [form] at a large size in the condensed font, a hint in its corner, fitted and laid out. */
    private fun key(label: TextView, form: String = "W"): Key {
        val cell = FrameLayout(context)
        label.apply {
            typeface = condensed; gravity = Gravity.CENTER; includeFontPadding = false
            setTextSize(TypedValue.COMPLEX_UNIT_PX, FULL_PX); text = form
        }
        val hint = TextView(context).apply {
            typeface = condensed; includeFontPadding = false
            setTextSize(TypedValue.COMPLEX_UNIT_PX, HINT_PX); text = "@"
        }
        cell.addView(label, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        cell.addView(hint, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            topMargin = MARGIN; rightMargin = MARGIN
        })
        val legend = KeyLegend(label, hint, listOf(form), listOf("@"), FULL_PX, HINT_PX)
        legend.measure(KEY_W, KEY_H, 0f, GAP, isCapital = { false })
        val share = LegendFit.pageShare(listOf(legend.fit!!), floor = 1f)
        legend.apply(share)
        cell.measure(MeasureSpec.makeMeasureSpec(KEY_W, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(KEY_H, MeasureSpec.EXACTLY))
        cell.layout(0, 0, KEY_W, KEY_H)
        return Key(legend, hint, share)
    }

    /** Where [label]'s styled letter is drawn in the key: its ink, centred across the view on its baseline. */
    private fun inkOf(label: StyledLegendView, view: TextView): RectF {
        val ink = RectF(label.shownPaths()!!.bounds)
        ink.offset(view.left + view.paddingLeft + (view.width - view.paddingLeft - view.paddingRight) / 2f, (view.top + view.baseline).toFloat())
        return ink
    }

    /** Where [hint]'s text is drawn in the key: its ink, from its left edge on its baseline. */
    private fun inkOf(hint: TextView): RectF {
        val r = Rect()
        hint.paint.getTextBounds(hint.text.toString(), 0, hint.text.length, r)
        return RectF(r).apply { offset((hint.left + hint.paddingLeft).toFloat(), (hint.top + hint.baseline).toFloat()) }
    }

    private companion object {
        const val KEY_W = 70
        const val KEY_H = 160
        const val FULL_PX = 110f
        const val HINT_PX = 40f
        const val MARGIN = 4
        const val GAP = 2f
        const val SLACK = 1f
    }
}
