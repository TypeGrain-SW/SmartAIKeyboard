package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The language's name on the space bar of a small phone, 480x800 at 240 dpi (#1267): never cut, clear of the arrows. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w320dp-h533dp-port-hdpi")
class SpaceBarFitTest {

    @After
    fun tearDown() = RuntimeEnvironment.setFontScale(1f)

    private fun SpaceBarView.texts() = (0 until childCount).map { getChildAt(it) as TextView }
    private val SpaceBarView.name get() = texts()[2]

    private fun assertWhole(bar: SpaceBarView, at: String) {
        val (left, right, name) = bar.texts()
        val layout = name.layout
        assertEquals("$at: cut", 0, layout.getEllipsisCount(0))
        assertEquals("$at: cut", name.text.length, layout.getLineEnd(0))
        val half = layout.getLineWidth(0) / 2
        val middle = name.left + name.width / 2f
        assertTrue("$at: \"${name.text}\" runs into an arrow", middle - half >= left.right - 1 && middle + half <= right.left + 1)
    }

    private fun shownIn(language: String, fontScale: Float): SpaceBarView {
        RuntimeEnvironment.setFontScale(fontScale)
        return KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start(language)
            val bar = descendants(keyboard.keysContainer).filterIsInstance<SpaceBarView>().single()
            assertWhole(bar, "$language at $fontScale")
            bar
        }
    }

    @Test
    fun `a small phone shows the whole name`() {
        for ((language, name) in NAMES) for (scale in listOf(1f, 2f)) {
            assertEquals("at $scale", name, shownIn(language, scale).name.text.toString())
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun `where the name has the room it is as large as ever`() {
        for ((language, name) in NAMES) {
            val shown = shownIn(language, 1f).name
            assertEquals(name, shown.text.toString())
            val dm = shown.resources.displayMetrics
            val full = 14f * KeyboardStyle().legendPct / 100f * dm.density
            assertEquals(language, full, shown.textSize, 0.5f)
            assertEquals(language, 18f * dm.density, shown.left.toFloat(), 1f)
        }
    }

    @Test
    fun `a narrower bar makes the name smaller, and then shows the code`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bar = SpaceBarView(context).apply { setLanguageName("English", "En") }
        val full = bar.name.textSize
        fun at(dp: Int): TextView {
            val px = (dp * context.resources.displayMetrics.density).toInt()
            bar.measure(MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(60, MeasureSpec.EXACTLY))
            bar.layout(0, 0, px, 60)
            assertWhole(bar, "$dp dp")
            return bar.name
        }
        val widths = (200 downTo 50).toList()
        val sizes = widths.map { at(it).let { name -> name.text.toString() to name.textSize } }
        assertEquals("English" to full, sizes.first())
        assertEquals("En", sizes.last().first)
        assertTrue("no smaller name in between", sizes.any { it.first == "English" && it.second < full })
        assertTrue("the name got too small", sizes.filter { it.first == "English" }.all { it.second >= full * 0.75f })
        val code = sizes.indexOfFirst { it.first == "En" }
        assertTrue("the name came back on a narrower bar", sizes.drop(code).all { it.first == "En" })
        assertEquals("the whole name is read out", context.getString(R.string.key_name_space_language, "English"), bar.contentDescription)
        // Turned sideways the bar is wide again.
        assertEquals("English" to full, at(200).let { it.text.toString() to it.textSize })
    }

    private companion object {
        val NAMES = mapOf("en" to "English", "ru" to "Русский", "he" to "עברית")
    }
}
