package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The comma and period keys beside the space bar can each be turned off (#119): on a letters page the
 * switch takes away only its own key and the space bar grows by exactly the room the key left, in every
 * layout the app ships (Hebrew too), with narrow keys and in one-handed mode. The 123 and symbols pages
 * keep both keys, so the comma, the period and everything on their long press stay one page away.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
class SpaceKeysTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** A bottom-row key as built: what it is and how wide its cell is, gap included. */
    private data class Cell(val name: String, val widthPx: Int)

    /** How the keys are set up besides the two switches: [configure] sets the one-handed share. */
    private data class Setup(val id: String, val style: KeyboardStyle, val configure: DynamicKeyboardView.(Int) -> Int)

    private val setups = listOf(
        Setup("default", KeyboardStyle()) { it },
        // Narrower keys (#138): the bottom row's fixed keys give up their extra room from the key itself.
        Setup("narrow keys", KeyboardStyle(widthPct = 70, gapDp = 8)) { it },
        // One-handed (#30): the keys get 80% of the screen and the fixed bottom keys shrink with them.
        Setup("one-handed", KeyboardStyle()) { screen ->
            val keys = screen * 4 / 5
            keysWidthPx = keys
            bottomKeyScale = 0.8f
            keys
        },
    )

    @Test
    fun `both keys are on by default and saved settings without them keep them`() {
        val d = KeyboardStyle()
        assertTrue("the comma key is on by default", d.commaKey)
        assertTrue("the period key is on by default", d.periodKey)
        val old = KeyboardStyle.fromMap(mapOf(KeyboardStyle.HAPTIC to "35"))
        assertTrue("settings saved before #119 keep the comma key", old.commaKey)
        assertTrue("settings saved before #119 keep the period key", old.periodKey)
        val off = KeyboardStyle(commaKey = false, periodKey = false)
        assertEquals(off, KeyboardStyle.fromMap(off.toMap()))
    }

    @Test
    fun `by default the bottom row is as before in every layout`() {
        for (language in KeyboardLanguage.all(context)) {
            val row = bottomRow(KeyboardLoader.load(context, language.resId), KeyboardStyle())
            assertEquals(language.label, listOf("123", "emoji", ",", "space", ".", "enter"), row.map { it.name })
        }
    }

    @Test
    fun `each switch takes away only its key and the space bar gets exactly its room`() {
        for (language in KeyboardLanguage.all(context)) for (setup in setups) {
            val spec = KeyboardLoader.load(context, language.resId)
            val what = "${language.label}, ${setup.id}"
            val both = bottomRow(spec, setup.style, setup = setup)
            val comma = both.single { it.name == "," }.widthPx
            val period = both.single { it.name == "." }.widthPx
            assertTrue("$what: the keys have room", comma > 0 && period > 0)

            val variants = listOf(
                Triple("no comma", setup.style.copy(commaKey = false), setOf(",")),
                Triple("no period", setup.style.copy(periodKey = false), setOf(".")),
                Triple("neither", setup.style.copy(commaKey = false, periodKey = false), setOf(",", ".")),
            )
            for ((name, style, gone) in variants) {
                val row = bottomRow(spec, style, setup = setup)
                val expected = both.filter { it.name !in gone }
                assertEquals("$what, $name: the keys left", expected.map { it.name }, row.map { it.name })
                val freed = both.filter { it.name in gone }.sumOf { it.widthPx }
                for (cell in row) {
                    val before = both.single { it.name == cell.name }.widthPx
                    val wanted = if (cell.name == "space") before + freed else before
                    assertEquals("$what, $name: the width of ${cell.name}", wanted, cell.widthPx)
                }
                assertEquals("$what, $name: the row still fills its width", both.sumOf { it.widthPx }, row.sumOf { it.widthPx })
            }
        }
    }

    @Test
    fun `the 123 and symbols pages keep both keys whatever the switches`() {
        val off = KeyboardStyle(commaKey = false, periodKey = false)
        for (page in listOf(R.xml.digits, R.xml.symbols)) {
            val spec = KeyboardLoader.load(context, page)
            val on = bottomRow(spec, KeyboardStyle(), symbolPage = true)
            val hidden = bottomRow(spec, off, symbolPage = true)
            assertEquals("ABC, emoji, comma, space, period, Enter", listOf("ABC", "emoji", ",", "space", ".", "enter"), hidden.map { it.name })
            assertEquals("the same widths as with the switches on", on, hidden)
        }
    }

    @Test
    fun `what the two keys type is also on the 123 page without them`() {
        // With the keys off on the letters, their characters are one tap away: the 123 page shows the
        // comma and period keys themselves, and every character of their long press is also a key or a
        // long press of the 123 page, so it is reachable even without the keys' own popups.
        val digits = KeyboardLoader.load(context, R.xml.digits)
        val onDigits = digits.rows.flatMap { row -> row.keys.flatMap { listOf(it.label) + it.options } }.toSet() +
            bottomRow(digits, KeyboardStyle(commaKey = false, periodKey = false), symbolPage = true).map { it.name }
        for (page in listOf(R.xml.special_comma, R.xml.special_dot)) {
            val key = KeyboardLoader.load(context, page).rows.single().keys.single()
            for (ch in listOf(key.label) + key.options) {
                // An emoji is in the emoji panel, the key beside 123 on every page.
                if (ch.codePointAt(0) >= EMOJI_START) continue
                assertTrue("\"$ch\" of the ${key.label} key is not on the 123 page", ch in onDigits)
            }
        }
    }

    /** The bottom row of [spec] built in [style], left to right as on screen. */
    private fun bottomRow(spec: KeyboardSpec, style: KeyboardStyle, symbolPage: Boolean = false, setup: Setup = setups.first()): List<Cell> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val screen = activity.resources.displayMetrics.widthPixels
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = style.copy(entrance = false)
        keyboard.symbolPage = symbolPage
        if (symbolPage) {
            // As the keyboard sets up its 123 page: ABC at the bottom, "{&=" in place of Shift.
            keyboard.bottomModeLabel = "ABC"
            keyboard.bottomModeToggle = DynamicKeyboardView.SpecialKey.MODE_ALPHA
            keyboard.leftEdgeLabel = "{&="
            keyboard.leftEdgeToggle = DynamicKeyboardView.SpecialKey.MODE_SYM
        }
        val width = keyboard.(setup.configure)(screen)
        keyboard.buildInto(container, spec)
        keyboard.pauseLights()
        idle()
        container.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        container.layout(0, 0, width, container.measuredHeight)
        val bottom = container.getChildAt(container.childCount - 1) as LinearLayout
        var icons = 0
        return (0 until bottom.childCount).map { i ->
            val cell = bottom.getChildAt(i)
            val key = (cell as ViewGroup).getChildAt(0)
            Cell(nameOf(key) { if (icons++ == 0) "emoji" else "enter" }, cell.width)
        }
    }

    private fun nameOf(key: View, icon: () -> String): String = when (key) {
        is SpaceBarView -> "space"
        is ImageButton -> icon()
        is Button -> key.text.toString()
        is FrameLayout -> (0 until key.childCount).map { key.getChildAt(it) }.filterIsInstance<TextView>().first().text.toString()
        else -> key.javaClass.simpleName
    }

    private companion object {
        /** Where emoji start: the long press of the comma ends with one. */
        const val EMOJI_START = 0x1F000
    }
}
