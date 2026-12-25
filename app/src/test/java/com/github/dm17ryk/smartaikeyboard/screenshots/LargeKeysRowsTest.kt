package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * A Large keys page whose one size stays clearly under a normal key's letter sizes each letter row on its own (#825):
 * on the Russian page of a round skin face the first row, nine keys with й, щ and ц under their hints, held every
 * letter of the page small. Each row takes the place its letters are largest at, no larger than 1.15 times the
 * smallest row, and up to three letters of the row that holds the page may be drawn up to 12% smaller than it. A page
 * that reaches about a normal key's letter keeps one size in all rows, exactly as before: a real user's round
 * mechanical look ([RoundMechanicalLook]) and the English pages.
 *
 * Sizes are each letter's drawn size against the middle letter of the same page on normal keys, without hints, with
 * Shift as on the large page.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeKeysRowsTest {

    @Test
    fun `a page that reaches a normal letter keeps one size, as before`() {
        val looks = PAGES.map { "round mechanical look ${it.id}" to (it to look(REAL_USER, true)) } +
            listOf(false, true).map { m -> "laser ${if (m) "mechanical" else "flat"} en" to (LegendPage.EN to look("laser", m)) }
        for ((name, pair) in looks) for (shift in listOf(false, true)) {
            val (page, style) = pair
            val rows = build(style(true), page, shift, ownRows = true)
            val one = build(style(true), page, shift, ownRows = false)
            assertFalse("$name${if (shift) " with Shift" else ""}: rows of their own", rows.ownRows)
            assertTrue("$name: one size ${fmt(rows.ofNormal)} of a normal letter", rows.ofNormal >= NEEDED_BELOW)
            assertEquals("$name${if (shift) " with Shift" else ""}: sizes", one.sizes, rows.sizes)
            assertEquals("$name${if (shift) " with Shift" else ""}: places", one.places, rows.places)
        }
    }

    @Test
    fun `laser's Russian page reaches its sizes in every row`() {
        for (mechanical in listOf(false, true)) for (shift in listOf(false, true)) {
            val name = "laser ${if (mechanical) "mechanical" else "flat"} ru${if (shift) " with Shift" else ""}"
            val style = look("laser", mechanical)
            val normal = median(build(style(false).copy(showHints = false), LegendPage.RU, shift, ownRows = true).sizes.flatten())
            val page = build(style(true), LegendPage.RU, shift, ownRows = true)
            assertTrue("$name: rows of their own", page.ownRows)
            val rows = page.sizes.map { median(it) / normal }
            val (first, other) = ACCEPTED["$name"] ?: (FIRST_ROW to OTHER_ROWS)
            assertTrue("$name: the first row ${fmt(rows.first())}", rows.first() >= first - SLACK)
            rows.drop(1).forEach { assertTrue("$name: a row ${fmt(it)} of ${rows.map(::fmt)}", it >= other - SLACK) }
        }
    }

    @Test
    fun `rows keep one font and no letter gets smaller`() {
        val cases = listOf(
            Triple("laser", false, LegendPage.RU), Triple("laser", true, LegendPage.RU), Triple("pearl_rose", true, LegendPage.RU),
            Triple("newyear_night", false, LegendPage.RU), Triple("newyear_night", true, LegendPage.HE),
        )
        for ((skin, mechanical, pageId) in cases) for (shift in listOf(false, true)) {
            val name = "$skin ${if (mechanical) "mechanical" else "flat"} ${pageId.id}${if (shift) " with Shift" else ""}"
            val style = look(skin, mechanical)
            val one = build(style(true), pageId, shift, ownRows = false)
            val page = build(style(true), pageId, shift, ownRows = true)
            // Rows with Shift off and on alike: Shift never changes how the page is laid out.
            assertTrue("$name: rows of their own", page.ownRows)
            val least = one.sizes.flatten().min()
            assertTrue("$name: a letter smaller than the page's one size", page.sizes.flatten().all { it >= least * (1f - SLACK) })
            val rows = page.sizes.map { row -> row.max() }
            assertTrue("$name: rows ${rows.map(::fmt)}", rows.max() <= rows.min() * ROW_CAP * (1f + SLACK))
            for (row in page.sizes) {
                // At most three letters of a row smaller than it, and those no more than 12%.
                val top = row.max()
                val smaller = row.filter { it < top * (1f - SLACK) }
                assertTrue("$name: ${smaller.size} letters smaller than their row", smaller.size <= MAX_HOLDERS)
                assertTrue("$name: a letter ${fmt(row.min() / top)} of its row", row.min() >= top * HOLDER_SHARE * (1f - SLACK))
            }
        }
    }

    /**
     * Each letter row's letters' drawn sizes, px; where each was put on its key, px; whether the rows take their own; and
     * the page's one size as a share of a normal key's letter, as the rows weighed it.
     */
    private class Page(val sizes: List<List<Float>>, val places: List<Float>, val ownRows: Boolean, val ofNormal: Float)

    private fun build(style: KeyboardStyle, page: LegendPage, shift: Boolean, ownRows: Boolean): Page {
        applyScreen(Device.PHONE, Look.DARK)
        RuntimeEnvironment.setQualifiers("+${when (val language = page.language) { null -> "en"; "he" -> "iw"; else -> language }}")
        var result: Page? = null
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            val board = DynamicKeyboardView(activity) { }.apply {
                ownRowSizes = ownRows
                this.style = style.shown(systemNight = true)
                langLabel = "x"
                buildInto(keys, letterPage(KeyboardLoader.load(activity, page.xml)))
                if (shift) setAutoShift(true)
                pauseLights()
            }
            idle()
            result = measure(keys, board.rowsOfOwnSize, board.largeSizeOfNormal)
        }
        idle()
        return result!!
    }

    private fun measure(keys: ViewGroup, ownRows: Boolean, ofNormal: Float): Page {
        val sizes = mutableListOf<List<Float>>()
        val places = mutableListOf<Float>()
        for (row in (0 until keys.childCount).map { keys.getChildAt(it) }.dropLast(1)) {
            val inRow = mutableListOf<Float>()
            for (cell in descendants(row).filterIsInstance<FrameLayout>()) {
                val main = (0 until cell.childCount).map { cell.getChildAt(it) }.filterIsInstance<TextView>()
                    .firstOrNull { it.layoutParams.width == MATCH_PARENT } ?: continue
                val shown = main.text.toString()
                if (shown.length != 1 || !shown[0].isLetter()) continue
                inRow += main.textSize * main.scaleY
                places += main.translationY
            }
            if (inRow.isNotEmpty()) sizes += inRow
        }
        return Page(sizes, places, ownRows, ofNormal)
    }

    /** A look by its skin, flat or [mechanical], with glowing letters and hints, large or not; or the real user's own. */
    private fun look(skin: String, mechanical: Boolean): (Boolean) -> KeyboardStyle = { large ->
        if (skin == REAL_USER) {
            RoundMechanicalLook.style(large)
        } else {
            val base = KeyboardStyle(entrance = false, showHints = true, lighting = LightingStyle(reflections = false))
            val look = (Skins.byId(skin)?.let { base.withSkin(it) } ?: error("no skin $skin")).copy(mechanical = mechanical, glowLegends = true)
            if (large) look.withLargeKeys() else look
        }
    }

    private fun median(values: List<Float>): Float = values.sorted()[values.size / 2]
    private fun fmt(value: Float): String = String.format(Locale.ROOT, "%.3f", value)

    companion object {
        private const val REAL_USER = "round mechanical look"
        private val PAGES = listOf(LegendPage.EN, LegendPage.RU, LegendPage.HE)

        /** The first row's and the other rows' least size, as a share of a normal key's letter, on laser's Russian page. */
        private const val FIRST_ROW = 0.78f
        private const val OTHER_ROWS = 0.88f

        /**
         * The pages that keep less, each with what was decided for it (#825). Laser mechanical ru with Shift
         * reaches 0.75 / 0.87 with holding letters at 0.88 of their row. At 0.85 it would reach 0.78 / 0.88, but
         * the held letters (Й, Ц, Щ) then look a size smaller than the rest of the first row.
         */
        private val ACCEPTED: Map<String, Pair<Float, Float>> = mapOf(
            "laser mechanical ru with Shift" to (0.75f to 0.87f),
        )

        /** LargeRows' NEEDED_BELOW, ROW_CAP, HOLDER_SHARE and MAX_HOLDERS. */
        private const val NEEDED_BELOW = 0.95f
        private const val ROW_CAP = 1.15f
        private const val HOLDER_SHARE = 0.88f
        private const val MAX_HOLDERS = 3

        /** The views' rounding of a size, as a share of it. */
        private const val SLACK = 0.005f
    }
}
