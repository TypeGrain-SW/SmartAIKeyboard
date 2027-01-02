package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The comma key's small microphone (#1281): there while the key's long press offers voice typing, in every layout the
 * app ships and every key shape that has room for a mark, and gone with the other small marks. The key still types a
 * comma and keeps its long press.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
class CommaKeyMarkTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val styles = listOf(
        "flat" to KeyboardStyle(),
        "mechanical" to KeyboardStyle(mechanical = true),
    )

    private fun View.mark(): View? = all().singleOrNull { it is ImageView }
    private fun View.marked() = mark()?.visibility == View.VISIBLE

    @Test
    fun `the comma key has the mark in every layout, and none without voice typing`() {
        for (language in KeyboardLanguage.all(context)) for ((name, style) in styles) {
            val spec = KeyboardLoader.load(context, language.resId)
            assertTrue("${language.label}, $name", commaCell(spec, style, symbolPage = false).marked())
            assertFalse("${language.label}, $name, a password", commaCell(spec, style, symbolPage = false, voice = false).marked())
        }
    }

    @Test
    fun `the comma key has the mark on the 123 and symbols pages`() {
        for (page in listOf(R.xml.digits, R.xml.symbols)) for ((name, style) in styles) {
            assertTrue("page $page, $name", commaCell(KeyboardLoader.load(context, page), style, symbolPage = true).marked())
        }
    }

    @Test
    fun `in every key shape the mark is whole inside the key, and goes with the other marks`() {
        val spec = KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId)
        for (shape in KeyShape.entries) {
            val style = KeyboardStyle(shape = shape)
            val cell = commaCell(spec, style, symbolPage = false)
            assertEquals("$shape: as the other marks", style.cornerHints, cell.marked())
            cell.mark()?.let { m ->
                assertTrue("$shape: cut off", m.width > 0 && m.left + m.translationX >= 0 && m.right + m.translationX <= cell.width)
                assertTrue("$shape: cut off", m.top + m.translationY >= 0 && m.bottom + m.translationY <= cell.height)
            }
            assertFalse("$shape: marks are off", commaCell(spec, style.copy(showHints = false), symbolPage = false).marked())
        }
    }

    @Test
    fun `the mark comes and goes with voice typing without new keys`() {
        val spec = KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId)
        val cell = commaCell(spec, KeyboardStyle(), symbolPage = false)
        keyboard.onVoice = null
        assertFalse(cell.marked())
        keyboard.onVoice = { }
        assertTrue(cell.marked())
    }

    @Test
    fun `the comma key still shows and types a comma and keeps its long press`() {
        val comma = commaCell(KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId), KeyboardStyle(), symbolPage = false)
        assertEquals(",", comma.all().filterIsInstance<TextView>().first().text.toString())
        val key = KeyboardLoader.load(context, R.xml.special_comma).rows.single().keys.single()
        assertEquals(",", key.label)
        assertTrue("the punctuation of the long press stays", key.options.containsAll(listOf("?", "!", ";", ":")))
    }

    private lateinit var keyboard: DynamicKeyboardView

    /** Every view under this one, itself included. */
    private fun View.all(): List<View> = listOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).all() } } ?: emptyList())

    /** The cell of the comma key, in the bottom row of [spec] built in [style]. */
    private fun commaCell(spec: KeyboardSpec, style: KeyboardStyle, symbolPage: Boolean, voice: Boolean = true): View {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        keyboard = DynamicKeyboardView(activity) { }
        if (voice) keyboard.onVoice = { }
        keyboard.style = style.copy(entrance = false)
        keyboard.symbolPage = symbolPage
        keyboard.buildInto(container, spec)
        keyboard.pauseLights()
        idle()
        val width = activity.resources.displayMetrics.widthPixels
        container.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        container.layout(0, 0, width, container.measuredHeight)
        val bottom = container.getChildAt(container.childCount - 1) as LinearLayout
        return (0 until bottom.childCount).map { bottom.getChildAt(it) }
            .single { cell -> cell.all().filterIsInstance<TextView>().any { it.text.toString() == "," } }
    }
}
