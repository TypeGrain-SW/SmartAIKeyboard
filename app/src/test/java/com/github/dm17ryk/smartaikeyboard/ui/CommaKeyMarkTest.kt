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
 * The comma key shows no microphone (#692): voice input does not exist yet (#53), so the key must not
 * promise it. Checked in every layout the app ships, flat and mechanical, with and without the second
 * line of hints, on the letters pages and on the 123 and symbols pages. The key still types a comma and
 * keeps its long press without anything that leads to voice input.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
class CommaKeyMarkTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val styles = listOf(
        "flat" to KeyboardStyle(),
        "mechanical" to KeyboardStyle(mechanical = true),
    )

    @Test
    fun `the comma key has no icon in any layout, flat or mechanical`() {
        for (language in KeyboardLanguage.all(context)) for ((name, style) in styles) {
            val comma = commaCell(KeyboardLoader.load(context, language.resId), style, symbolPage = false)
            assertFalse("${language.label}, $name: a mark on the comma key", comma.all().any { it is ImageView })
        }
    }

    @Test
    fun `the comma key has no icon on the 123 and symbols pages`() {
        for (page in listOf(R.xml.digits, R.xml.symbols)) for ((name, style) in styles) {
            val comma = commaCell(KeyboardLoader.load(context, page), style, symbolPage = true)
            assertFalse("page $page, $name: a mark on the comma key", comma.all().any { it is ImageView })
        }
    }

    @Test
    fun `the comma key still shows and types a comma and keeps its long press`() {
        val comma = commaCell(KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId), KeyboardStyle(), symbolPage = false)
        assertEquals(",", comma.all().filterIsInstance<TextView>().first().text.toString())
        val key = KeyboardLoader.load(context, R.xml.special_comma).rows.single().keys.single()
        assertEquals(",", key.label)
        assertTrue("the punctuation of the long press stays", key.options.containsAll(listOf("?", "!", ";", ":")))
    }

    /** Every view under this one, itself included. */
    private fun View.all(): List<View> = listOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).all() } } ?: emptyList())

    /** The cell of the comma key, in the bottom row of [spec] built in [style]. */
    private fun commaCell(spec: KeyboardSpec, style: KeyboardStyle, symbolPage: Boolean): View {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val keyboard = DynamicKeyboardView(activity) { }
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
