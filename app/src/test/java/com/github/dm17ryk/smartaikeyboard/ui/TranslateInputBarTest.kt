package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The line the text to translate is typed on: its button names Google when Google translates it (#917). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TranslateInputBarTest {

    private val bar = TranslateInputBar(ApplicationProvider.getApplicationContext<Context>()).apply { applyTheme(Themes.GRAPHITE) }
    private val button get() = bar.getChildAt(bar.childCount - 1) as TextView

    @Test
    fun `the button names Google only when its packs translate the text`() {
        bar.show("hello", "EN → RU", byGoogle = true)
        assertEquals("Translate\nwith Google", button.text.toString())
        assertEquals("Translate with Google", button.contentDescription)

        bar.show("hello", "EN → RU", byGoogle = false)
        assertEquals("Translate", button.text.toString())
    }

    @Test
    fun `the button's label is whole and stays inside its face`() {
        bar.show("hello", "EN → RU", byGoogle = true)
        val height = (40 * bar.resources.displayMetrics.density).toInt()
        bar.measure(MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        bar.layout(0, 0, bar.measuredWidth, bar.measuredHeight)

        assertEquals(View.VISIBLE, button.visibility)
        assertEquals(2, button.lineCount)
        assertTrue("two lines fit the button", button.layout.height <= button.height)
        val insets = Rect().also { button.background.getPadding(it) }
        assertTrue("room on the left", button.paddingLeft > insets.left)
        assertTrue("room on the right", button.paddingRight > insets.right)
    }
}
