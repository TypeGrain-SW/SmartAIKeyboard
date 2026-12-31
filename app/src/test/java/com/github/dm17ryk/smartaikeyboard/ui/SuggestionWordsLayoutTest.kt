package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.SuggestionSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** New words in the strip lay out only their slots (#1143), and look as they would after a layout of the whole bar. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text widths and pixels
class SuggestionWordsLayoutTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    private val words = listOf(
        listOf("the", "internationalization", "a"),
        listOf("שלום", "וכשלהתאקלמויותיכם", "של"),
        listOf("how was your day?", "see you tomorrow morning", ""),
        listOf("I", "of", "to"),
    )

    private fun slots(k: KeyboardHarness): List<TextView> = (k.strip as ViewGroup).let { s -> (0 until s.childCount).map(s::getChildAt) }.filterIsInstance<TextView>().take(3)

    private fun pixels(v: View): Bitmap = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }

    @Test
    fun `new words ask nothing of the bar and look as after a whole layout`() {
        for (size in SuggestionSize.entries) for (device in listOf(Device.PHONE, Device.TABLET8_LAND)) {
            applyScreen(device, Look.LIGHT)
            StylePrefs.save(app, KeyboardStyle(entrance = false, suggestionSize = size))
            KeyboardHarness(Look.LIGHT).use { k ->
                k.start("en", com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode.OFF)
                val strip = k.strip as SuggestionStripView
                // The new field's own suggestions come from another thread: arriving late, they take the strip off the bar again.
                var tries = 0
                do k.showTyping() while (strip.parent == null && ++tries < 5)
                val bar = strip.parent as View
                assertTrue("$size ${device.id}: the strip is laid out", strip.width > 0 && !bar.isLayoutRequested)
                // The main thread is not let run: the keyboard's own late suggestions would take these words' place.
                for ((round, list) in (words + words).withIndex()) {
                    val what = "$size ${device.id} round $round $list"
                    strip.show(list.mapIndexed { i, w -> SuggestionStripView.Item(w, highlighted = i == round % 3) })
                    assertFalse("$what: the strip asks for a layout", strip.isLayoutRequested)
                    assertFalse("$what: the bar asks for a layout", bar.isLayoutRequested)
                    slots(k).forEachIndexed { i, tv ->
                        assertFalse("$what: slot $i waits for a layout", tv.isLayoutRequested)
                        assertEquals(what, list[i], tv.text.toString())
                        // What is drawn is that word, or its beginning with "…" (the characters behind it are blanked).
                        val drawn = tv.layout?.text?.toString() ?: error("$what: slot $i is not laid out")
                        assertEquals("$what: slot $i draws $drawn", list[i].length, drawn.length)
                        val cut = drawn.indexOf('…')
                        assertEquals(what, if (cut < 0) list[i] else list[i].take(cut), if (cut < 0) drawn else drawn.take(cut))
                    }
                    val alone = pixels(strip)
                    slots(k).forEach { it.forceLayout() }
                    strip.forceLayout()
                    strip.measure(View.MeasureSpec.makeMeasureSpec(strip.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(strip.height, View.MeasureSpec.EXACTLY))
                    strip.layout(strip.left, strip.top, strip.right, strip.bottom)
                    assertTrue("$what: looks another way than after a whole layout", alone.sameAs(pixels(strip)))
                }
            }
        }
    }
}
