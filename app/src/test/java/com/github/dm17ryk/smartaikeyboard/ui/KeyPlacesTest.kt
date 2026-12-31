package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.ime.CorrectorRepository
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
 * The corrector's letter places ([com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry]) are those of the keys
 * the keyboard draws (#1026): measured on the built view, in every language and layout, so the two cannot part.
 */
@RunWith(RobolectricTestRunner::class)
class KeyPlacesTest {

    /** The centre of each letter's key in the view, in px from the left end of the rows and from the first row's top. */
    private class Drawn(val centres: Map<Char, Pair<Double, Double>>, val widthPx: Int)

    @Test
    @Config(qualifiers = "w360dp-h800dp-port-xxhdpi")
    fun `the letters are where the corrector has them on a narrow phone`() = compareAll(upright = true)

    @Test
    @Config(qualifiers = "w480dp-h960dp-port-xxhdpi")
    fun `the letters are where the corrector has them on a wide phone`() = compareAll(upright = true)

    /** Mostly too wide for the large keys layout: the standard page is drawn, and measured, instead. */
    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun `the letters are where the corrector has them on a phone turned sideways`() = compareAll(upright = false)

    private fun compareAll(upright: Boolean) {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val languages = KeyboardLanguage.all(activity)
        assertEquals(setOf("en", "ru", "he"), languages.map { it.id }.toSet())
        for (language in languages) for (large in listOf(false, true)) {
            // How far apart the rows are drawn: with the digit row first, the page the others are measured against.
            val rowPx = HashMap<Boolean, Double>()
            val stretch = HashMap<Boolean, Double>()
            var standardOnly = true
            for (digits in listOf(true, false)) {
                val what = "${language.id}, large $large, digit row $digits"
                val style = KeyboardStyle().let { if (large) it.withLargeKeys() else it }
                    // Both layouts' settings: turned sideways, the standard page with its own stands in for the large keys.
                    .copy(numberRow = digits, largeNumberRow = digits, entrance = false)
                val keyboard = DynamicKeyboardView(activity) { }.also { it.style = style }
                val standard = KeyboardLoader.load(activity, language.resId)
                val page = keyboard.letterPage(standard)
                // Upright the large keys always fit; sideways only some languages' do.
                if (upright || !large) assertEquals(what, large, page.largeKeys)
                if (page.largeKeys) standardOnly = false
                val geometry = keysOf(standard, page, keyboard).geometry()
                val drawn = draw(activity, keyboard, page)
                val letters = page.letterRows.flatMap { row -> row.keys.map { it.label } }.filter { it.length == 1 }.map { it[0].lowercaseChar() }
                assertEquals("$what: every key is found", letters.toSet(), drawn.centres.keys)
                // The geometry counts in keys of the standard page's widest row.
                val keyPx = drawn.widthPx.toDouble() / standard.letterRows.maxOf { it.keys.size }
                for (ch in letters) {
                    val x = geometry.center(ch)!!.first
                    assertEquals("$what: '$ch' across, in keys", drawn.centres.getValue(ch).first / keyPx, x, TOLERANCE)
                }
                val rows = page.letterRows.map { row -> row.keys.first().label[0].lowercaseChar() }
                val perRow = rows.zipWithNext { a, b -> drawn.centres.getValue(b).second - drawn.centres.getValue(a).second }
                val counted = rows.zipWithNext { a, b -> geometry.center(b)!!.second - geometry.center(a)!!.second }
                // A key's cell takes half of the gaps around it, and the page's first row has none above: the first
                // step of a page without the digit row is a quarter of a gap shorter, which the geometry leaves out.
                for (i in perRow.indices) {
                    assertEquals("$what: the rows are evenly apart", perRow.last(), perRow[i], ROW_TOLERANCE * perRow.last())
                    assertEquals("$what: and so in the geometry", counted.last(), counted[i], 1e-9)
                }
                rowPx[digits] = perRow.last()
                stretch[digits] = counted.last()
            }
            assertEquals("${language.id}, large $large: as much farther apart without the digit row",
                rowPx.getValue(false) / rowPx.getValue(true), stretch.getValue(false) / stretch.getValue(true), 0.02)
            // Only there: the large keys layout has as many rows of letters as the standard page has with its digits.
            if (standardOnly) assertTrue("${language.id}: $rowPx", rowPx.getValue(false) > rowPx.getValue(true))
        }
    }

    /** As the keyboard tells the corrector (LlmKeyboardService.letterKeys). */
    private fun keysOf(standard: KeyboardSpec, shown: KeyboardSpec, keyboard: DynamicKeyboardView) = CorrectorRepository.Keys(
        shown.letterRows.map { row -> row.keys.map { it.label } }, shown.cased,
        if (shown.largeKeys) standard.letterRows.maxOf { it.keys.size } else null, keyboard.rowStretch(shown),
    )

    private fun draw(activity: Activity, keyboard: DynamicKeyboardView, page: KeyboardSpec): Drawn {
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        keyboard.buildInto(container, page)
        keyboard.pauseLights()
        idle()
        val width = activity.resources.displayMetrics.widthPixels
        container.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        container.layout(0, 0, width, container.measuredHeight)
        val firstRow = if (page.digitRow) 1 else 0
        val centres = HashMap<Char, Pair<Double, Double>>()
        val rows = page.letterRows.indices.map { container.getChildAt(firstRow + it) as ViewGroup }
        page.letterRows.forEachIndexed { r, row ->
            val view = rows[r]
            for (key in row.keys) {
                val cell = (0 until view.childCount).map(view::getChildAt).single { shows(it, key.label) }
                centres[key.label[0].lowercaseChar()] = (cell.left + cell.right) / 2.0 to view.top + view.height / 2.0
            }
        }
        return Drawn(centres, rows[0].width)
    }

    /** Whether the key cell [view] has [label] as its letter. */
    private fun shows(view: View, label: String): Boolean = when (view) {
        is TextView -> view.text.toString().equals(label, ignoreCase = true)
        is ViewGroup -> (0 until view.childCount).any { shows(view.getChildAt(it), label) }
        else -> false
    }

    private companion object {
        /** In key widths: the pixels a row's keys are rounded to. */
        const val TOLERANCE = 0.03
        /** Of the distance between two rows. */
        const val ROW_TOLERANCE = 0.05
    }
}