package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.app.Activity
import android.graphics.Rect
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.annotation.XmlRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.GapFrame
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The fitted blocks draw into the seams. The hit rectangles must still be the original cells. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
class Skins516LayoutTest {
    @Test
    fun `large letters on Hebrew digits and symbols keep their touch cells`() {
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val large = KeyboardStyle(entrance = false, heightPct = 140, legendPct = 150)
            for (page in listOf(R.xml.layout_he_hebrew, R.xml.digits, R.xml.symbols)) {
                val original = cells(activity, large, page)
                assertTrue(original.isNotEmpty())
                for (skin in Skins516.ALL) {
                    val style = large.withSkin(skin)
                    assertEquals(150, style.legendPct)
                    assertEquals(140, style.heightPct)
                    assertEquals(style.shown(false), style.shown(true))
                    assertEquals("${skin.id} page $page", original, cells(activity, style, page))
                }
            }
        }
    }

    private fun cells(activity: Activity, style: KeyboardStyle, @XmlRes page: Int): List<Rect> {
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            if (page == R.xml.layout_he_hebrew) layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = style
        if (page != R.xml.layout_he_hebrew) {
            keyboard.symbolPage = true
            keyboard.bottomModeToggle = DynamicKeyboardView.SpecialKey.MODE_ALPHA
            keyboard.leftEdgeToggle = DynamicKeyboardView.SpecialKey.MODE_SYM
            keyboard.leftEdgeLabel = "{&="
        }
        keyboard.buildInto(container, KeyboardLoader.load(activity, page))
        keyboard.pauseLights()
        val width = activity.resources.displayMetrics.widthPixels
        container.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        container.layout(0, 0, width, container.measuredHeight)
        // The room under the last row (#624) is a skin's own: a stone's lowest line needs more. It is no part of the cells.
        val last = (0 until container.childCount).last { container.getChildAt(it) is ViewGroup }
        val room = KeyboardSize.bottomMarginPx(style, activity.resources.displayMetrics.density)
        return buildList {
            for (i in 0 until container.childCount) {
                val row = container.getChildAt(i) as? ViewGroup ?: continue
                for (j in 0 until row.childCount) {
                    val frame = row.getChildAt(j) as? GapFrame ?: continue
                    add(Rect(frame.left, row.top + frame.top, frame.right, row.top + frame.bottom - if (i == last) room else 0))
                }
            }
        }
    }
}
