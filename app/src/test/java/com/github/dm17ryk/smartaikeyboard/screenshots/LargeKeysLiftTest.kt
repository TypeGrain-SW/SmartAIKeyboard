package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * The letters of the Large keys layout (#387) keep room on their faces under their tails (#669): they sat low, under
 * the room kept for a corner hint, and a tail (ק, ן, Щ, Д) ran onto the face's lower edge. Without hints the room
 * under the page's lowest letter is at least [DynamicKeyboardView.LARGE_TAIL_ROOM] of the room over its highest.
 * With hints they go up only as far as the hints let them: never into a hint, and on the skins of #669 that is far
 * enough to keep them on their faces. Never past the middle.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeKeysLiftTest(private val skinId: String, private val page: LegendPage, private val hints: Boolean) {

    @Test
    fun lettersKeepRoomUnderTheirTails() {
        applyScreen(Device.PHONE, Look.DARK)
        page.language?.let { RuntimeEnvironment.setQualifiers("+${if (it == "he") "iw" else it}") }
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                val base = KeyboardStyle(entrance = false, showHints = hints, lighting = LightingStyle(reflections = false))
                val look = Skins.byId(skinId)?.let { base.withSkin(it) } ?: base
                style = look.withLargeKeys().shown(systemNight = true)
                langLabel = "x"
                buildInto(keys, letterPage(KeyboardLoader.load(activity, page.xml)))
                if (page.shift) setAutoShift(true)
                pauseLights()
            }
            idle()
            val letters = labels(keys)
            assertTrue("$this: no letters found", letters.size >= MIN_LETTERS)
            val above = letters.minOf { it.ink.top - it.face.top }
            val below = letters.minOf { it.face.bottom - it.ink.bottom }
            val shown = letters.joinToString { it.text }
            if (!hints || skinId in SKINS_669) {
                assertTrue("$this: the letters reach past their faces ($above above, $below below): $shown", above > 0f && below > 0f)
            }
            // Never past the middle of the face.
            assertTrue("$this: the letters went past the middle ($above above, $below below)", above >= below - SLACK_PX)
            if (hints) {
                // Never into a hint.
                letters.forEach { l ->
                    val hint = l.hint ?: return@forEach
                    assertTrue("$this: '${l.text}' runs into its hint (${l.ink} under ${hint})", !RectF.intersects(l.ink, hint))
                }
            } else {
                val wanted = TAIL_ROOM * above
                assertTrue("$this: too little room under the letters ($above above, $below below)", below >= wanted - SLACK_PX)
            }
        }
        idle()
    }

    /** A key's letter as drawn, its face and its hint's letters, in the key's px. */
    private data class Letter(val text: String, val ink: RectF, val face: RectF, val hint: RectF?)

    /** The letters of the page's letter rows (not the bottom row), with their faces and hints. */
    private fun labels(keys: ViewGroup): List<Letter> {
        val rows = (0 until keys.childCount).map { keys.getChildAt(it) }
        val letterRows = rows.dropLast(1)
        return letterRows.flatMap { row -> descendants(row).filterIsInstance<FrameLayout>().mapNotNull { letter(it) }.toList() }
    }

    private fun letter(cell: FrameLayout): Letter? {
        val cap = cell.getChildAt(0)?.background as? KeycapDrawable ?: return null
        val texts = (0 until cell.childCount).map { cell.getChildAt(it) }.filterIsInstance<TextView>()
        val main = texts.firstOrNull { it.layoutParams.width == MATCH_PARENT } ?: return null
        val shown = main.text.toString().takeIf { it.isNotBlank() } ?: return null
        // A view gives its background its bounds only when it draws it.
        cap.setBounds(0, 0, cell.width, cell.height)
        val face = RectF().also { cap.restingFace(it, keepToCurve = false) }
        val hint = texts.firstOrNull { it !== main && it.text.isNotBlank() }?.let { inkOf(it) }
        return Letter(shown, inkOf(main), face, hint)
    }

    /** Where [tv]'s letters are drawn in its key, px: centred lines, no font padding (as the keyboard lays them out). */
    private fun inkOf(tv: TextView): RectF {
        val shown = tv.text.toString()
        val r = Rect().also { tv.paint.getTextBounds(shown, 0, shown.length, it) }
        val m = tv.paint.fontMetrics
        val innerH = tv.height - tv.paddingTop - tv.paddingBottom
        val baseline = tv.top + tv.translationY + tv.paddingTop + innerH / 2f - (m.descent - m.ascent) / 2f - m.ascent
        val width = tv.paint.measureText(shown)
        val left = tv.left + tv.translationX + tv.paddingLeft + (tv.width - tv.paddingLeft - tv.paddingRight - width) / 2f
        return RectF(left + r.left, baseline + r.top, left + r.right, baseline + r.bottom)
    }

    override fun toString() = "$skinId ${page.id}${if (hints) " with hints" else ""}"

    companion object {
        /** A pixel each way for rounding the lift, and one for the views' own rounding. */
        private const val SLACK_PX = 2f

        /** DynamicKeyboardView.LARGE_TAIL_ROOM: the room under the letters, as a share of the room over them. */
        private const val TAIL_ROOM = 0.45f

        /** Any letter page has at least this many letters. */
        private const val MIN_LETTERS = 20

        /** The skins of #669, whose tails ran onto the face's edge: with hints on too, their letters stay on their faces. */
        private val SKINS_669 = setOf("sweet_candy", "bubble_soap", "bubble_pastel", "carved_stone", "brass", "forged_copper", "red_brick")

        /** The look with no skin too: with hints and Shift its capitals still reach its face's lower edge (#729). */
        private val SKINS = listOf("none") + SKINS_669
        private val PAGES = listOf(LegendPage.LARGE, LegendPage.LARGE_SHIFT, LegendPage.RU_LARGE, LegendPage.RU_LARGE_SHIFT, LegendPage.HE_LARGE)

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1} hints={2}")
        fun cases(): List<Array<Any>> = SKINS.flatMap { s -> PAGES.flatMap { p -> listOf(arrayOf<Any>(s, p, false), arrayOf<Any>(s, p, true)) } }
    }
}
