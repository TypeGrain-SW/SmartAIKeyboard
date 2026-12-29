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
import com.github.dm17ryk.smartaikeyboard.ui.KeyLegend
import com.github.dm17ryk.smartaikeyboard.ui.letters.StyledLegendView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyOutline
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * The letters of the Large keys layout (#387) keep room on their faces under their tails (#669): they sat low, under
 * the room kept for a corner hint, and a tail (ק, ן, Щ, Д) ran onto the face's lower edge.
 *
 * What #669 changes, which master fails: without hints every letter keeps [DynamicKeyboardView.LARGE_TAIL_MARGIN] of
 * its size above its face's lower edge, Shift on or off; with hints the hints go up, and the letters as far as the
 * hints let them, which on the skins of #669 keeps them on their faces.
 *
 * Guards of the new design, which master meets too: never past the middle, with Shift a row's capitals on one
 * baseline, a Shift press moving a letter by 0 to its capital's drop, and every letter clear of its hint (master
 * misses this one only where Pearl rose's and Watch dial's Q and Ц touch their hints).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeKeysLiftTest(
    private val skinId: String,
    private val page: LegendPage,
    private val hints: Boolean,
    private val device: Device,
    private val look: Look,
    private val mechanical: Boolean,
) {

    /** The room under a letter the page's look keeps, as a share of its size: less on a mechanical face (#768). */
    private var tailMargin = TAIL_MARGIN

    @Test
    fun lettersKeepRoomUnderTheirTails() {
        applyScreen(device, look)
        page.language?.let { RuntimeEnvironment.setQualifiers("+${if (it == "he") "iw" else it}") }
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            val board = DynamicKeyboardView(activity) { }.apply {
                val base = KeyboardStyle(entrance = false, showHints = hints, lighting = LightingStyle(reflections = false))
                val look = (Skins.byId(skinId)?.let { base.withSkin(it) } ?: base).copy(mechanical = mechanical)
                style = look.withLargeKeys().shown(systemNight = true)
                langLabel = "x"
                buildInto(keys, letterPage(KeyboardLoader.load(activity, page.xml)))
                if (page.shift) setAutoShift(true)
                pauseLights()
            }
            idle()
            tailMargin = if (board.style.mechanical) TAIL_MARGIN_MECHANICAL else TAIL_MARGIN
            val letters = labels(keys)
            assertTrue("$this: no letters found", letters.size >= MIN_LETTERS)
            val above = letters.minOf { it.ink.top - it.face.top }
            val below = letters.minOf { it.face.bottom - it.ink.bottom }
            val shown = letters.joinToString { it.text }
            val density = activity.resources.displayMetrics.density
            // Guards: never past the middle of the face, a hint's gap kept, one baseline.
            assertTrue("$this: the letters went past the middle ($above above, $below below)", above >= below - SLACK_PX)
            if (hints) keepClearOfHints(letters, density)
            if (page.shift) oneBaselinePerRow(letters)
            // What #669 changes, which master fails: on the faces, the hints raised, room under the tails.
            assertTrue("$this: the letters reach past their faces ($above above, $below below): $shown", above > 0f && below > 0f)
            // With no skin the capitals under their hints stood on the face's lower edge, Q's tail past it (#729).
            if (skinId == "none" && page.shift) {
                letters.forEach { l ->
                    val room = l.face.bottom - l.ink.bottom
                    assertTrue("$this: $room px under '${l.text}' at ${l.size} px", room >= CAPITAL_ROOM * l.size - ONE_PX)
                }
            }
            // A honeycomb's hints sit at their hexagons' top points (#778), where the slanted edges hold them, not raised
            // with the page: one line in each row instead.
            val honeycomb = Skins.byId(skinId)?.outline == KeyOutline.HONEYCOMB
            if (hints) hintsRaised(letters, density, raised = !honeycomb)
            if (hints && honeycomb) hintsInRows(letters)
            if (!hints) {
                letters.forEach { l ->
                    val room = l.face.bottom - l.ink.bottom
                    assertTrue("$this: too little room under '${l.text}' ($room px at ${l.size} px)", room >= tailMargin * l.size - SLACK_PX)
                }
            }
            // Last, as they turn Shift off: a guard, and with hints the capitals rise until something stops them.
            if (page.shift) {
                val small = withoutShift(board, keys, letters)
                staysWithoutShift(letters, small)
                if (hints) capitalsRiseTillStopped(letters, small, density)
            }
        }
        idle()
    }

    /**
     * Each letter keeps [LEGEND_GAP_DP] from its hint, beside it or under it, as the fit keeps a label: within the
     * slack of rounding, as the fit measures a label a little differently (a small f beside its hint, 1.5 px).
     * [SLACK_PX] is 2 px, so at density 3 this checks 1 px of the 3 px gap, not a full dp.
     */
    private fun keepClearOfHints(letters: List<Letter>, density: Float) {
        val gap = LEGEND_GAP_DP * density
        letters.forEach { l ->
            val hint = l.hint ?: return@forEach
            val room = maxOf(hint.left - l.ink.right, l.ink.left - hint.right, l.ink.top - hint.bottom)
            assertTrue("$this: '${l.text}' is $room px from its hint (${l.ink} by $hint)", room >= gap - SLACK_PX)
        }
    }

    /**
     * The hints went up together (#669) until the highest of their letters, in any form, is where the top of their
     * line was laid out ([CORNER_GAP_DP] under the face's top): so the highest shown is no higher than that, and not
     * much lower. Each stays on its face. Checked as the page is shown, Shift on or off. Hints not [raised] (a
     * honeycomb's, at the top point) are checked on their faces here, and in their rows by [hintsInRows].
     */
    private fun hintsRaised(letters: List<Letter>, density: Float, raised: Boolean) {
        val withHints = letters.filter { it.hint != null }
        if (withHints.isEmpty()) return
        if (raised) {
            val highest = withHints.minOf { it.hint!!.top - it.hintLineTop }
            assertTrue("$this: the hints went higher than their lines' top ($highest px)", highest >= -SLACK_PX)
            assertTrue("$this: the hints stayed low ($highest px under their lines' top)", highest <= HINT_SPREAD_DP * density)
        }
        withHints.forEach { l ->
            val hint = l.hint!!
            assertTrue("$this: the hint over '${l.text}' leaves its face ($hint on ${l.face})", hint.top > l.face.top && hint.right < l.face.right)
        }
    }

    /**
     * A honeycomb's hints at their top points (#778) stand on one line in each row, Shift off or on: their baselines lie
     * no more than [ROW_SPREAD_PX] apart, a pixel of rounding, as the hints of a row take one size and one top. Each at
     * the size its own letter left it, from the top its own width allowed, they lay up to 6 dp apart (the ";" over b
     * over the "?" over m, the "(" over ל over the "=" over ח), the "1" over й 2.7 dp above the "2" beside it.
     */
    private fun hintsInRows(letters: List<Letter>) {
        letters.filter { it.hint != null }.groupBy { it.row }.forEach { (row, hinted) ->
            val spread = hinted.maxOf { it.hintBaseline } - hinted.minOf { it.hintBaseline }
            val shown = hinted.joinToString { "${it.hintText} over ${it.text}" }
            assertTrue("$this: the hints of row $row stand $spread px apart: $shown", spread <= ROW_SPREAD_PX)
        }
    }

    /**
     * With Shift the capitals of a row, of one size, stand on one baseline (#669): every capital of the page drops
     * by the same amount, whatever its tail. Keys whose cap lifts tails are left out: master lifts a tail by itself.
     */
    private fun oneBaselinePerRow(letters: List<Letter>) {
        letters.filter { !it.liftsTails && it.text != it.text.lowercase() }.groupBy { it.row to it.size }.forEach { (_, row) ->
            val spread = row.maxOf { it.dy } - row.minOf { it.dy }
            assertTrue("$this: the capitals ${row.joinToString("") { it.text }} stand $spread px apart", spread <= ONE_PX)
        }
    }

    /**
     * Shift off again (as after a sentence's first letter): the page's lift stays, so a letter moves by no more than
     * its capital's own drop, as before, and never up: one shaped alike in both cases (с, о, х) does not hop. A
     * page whose capitals' tails need the room drops them all less (#669). (The page's letter size may change with Shift, as it did
     * before: a capital may need a smaller one, #598.) Keys whose cap lifts tails are left out: a tail moves its
     * letter by itself. The hints stay where they are.
     */
    private fun staysWithoutShift(shifted: List<Letter>, small: List<Letter>) {
        shifted.zip(small).forEach { (cap, low) ->
            if (cap.liftsTails) return@forEach
            // A key Shift does not change (a page of capitals at rest) keeps its place.
            val drop = if (cap.text == low.text) 0 else cap.capitalDrop
            val moved = cap.dy - low.dy
            assertTrue("$this: '${low.text}' moved $moved px with Shift off, its capital's drop $drop px", moved >= 0f && moved <= drop + ONE_PX)
            assertTrue("$this: the hint over '${low.text}' moved with Shift (${cap.hintAt} to ${low.hintAt})", abs(cap.hintAt - low.hintAt) <= SLACK_PX)
        }
    }

    /** The page's letters with Shift turned off again (as after a sentence's first letter), key for key as [shifted]. */
    private fun withoutShift(view: DynamicKeyboardView, keys: ViewGroup, shifted: List<Letter>): List<Letter> {
        view.setAutoShift(false)
        idle()
        return labels(keys).also { assertTrue("$this: the keys changed with Shift", it.size == shifted.size) }
    }

    /**
     * With hints and Shift, the page's capitals go up together (#669) until every tail keeps its room, or the
     * capitals stand where their small letters do (their drop used up), or one comes [LEGEND_GAP_DP] and its glow (#768) under its hint:
     * when tails still lack room, one of them stands under its hint at the gap. A capital BESIDE its hint, however
     * near, does not stop them: going up does not bring it nearer (a T or F a pixel inside the gap once kept a whole
     * page's Щ and Ц low, on a 7 inch tablet and with a large font).
     */
    private fun capitalsRiseTillStopped(shifted: List<Letter>, small: List<Letter>, density: Float) {
        val capitals = shifted.zip(small).filter { (cap, low) -> !cap.liftsTails && cap.text != low.text }
        val short = capitals.filter { (cap, _) -> cap.face.bottom - cap.ink.bottom < tailMargin * cap.size - SLACK_PX }
        if (short.isEmpty()) return
        if (capitals.any { (cap, low) -> cap.dy - low.dy <= ONE_PX }) return
        val gap = LEGEND_GAP_DP * density
        val stopped = capitals.any { (cap, _) ->
            val hint = cap.hint
            hint != null && cap.ink.right > hint.left && cap.ink.left < hint.right && cap.ink.top - hint.bottom <= gap + cap.glow + SLACK_PX
        }
        assertTrue("$this: ${short.joinToString("") { it.first.text }} lack room under their tails, yet no capital is under its hint at the gap", stopped)
    }

    /**
     * A key's letter as drawn, its face and its hint's letters, in the key's px: the top of the hint's line as laid
     * out, and where its view is drawn ([hintAt], 0 with no hint); how far the letter's view is moved down ([dy]),
     * a capital's drop at its size, whether its cap lifts tails, the letter's size, and its row (from the top).
     */
    private data class Letter(
        val text: String,
        val ink: RectF,
        val face: RectF,
        val hint: RectF?,
        val hintLineTop: Float,
        val hintAt: Float,
        val dy: Float,
        val capitalDrop: Int,
        val liftsTails: Boolean,
        val size: Float,
        val row: Int,
        val glow: Float = 0f,
        val hintText: String = "",
        val hintBaseline: Float = 0f,
    )

    /** The letters of the page's letter rows (not the bottom row), with their faces and hints. */
    private fun labels(keys: ViewGroup): List<Letter> {
        val rows = (0 until keys.childCount).map { keys.getChildAt(it) }
        val letterRows = rows.dropLast(1)
        return letterRows.flatMapIndexed { i, row -> descendants(row).filterIsInstance<FrameLayout>().mapNotNull { letter(it, i) }.toList() }
    }

    private fun letter(cell: FrameLayout, row: Int): Letter? {
        val cap = cell.getChildAt(0)?.background as? KeycapDrawable ?: return null
        val texts = (0 until cell.childCount).map { cell.getChildAt(it) }.filterIsInstance<TextView>()
        val main = texts.firstOrNull { it.layoutParams.width == MATCH_PARENT } ?: return null
        val shown = main.text.toString().takeIf { it.isNotBlank() } ?: return null
        // A ring glyph is laid out by its face, not on the text's line (#483): the lift leaves it where it is.
        if ((main as? StyledLegendView)?.letterStyle == LetterStyle.RINGS) return null
        // A view gives its background its bounds only when it draws it.
        cap.setBounds(0, 0, cell.width, cell.height)
        val face = RectF().also { cap.restingFace(it, keepToCurve = false) }
        val corner = texts.firstOrNull { it !== main && it.text.isNotBlank() }
        return Letter(
            shown, inkOf(main), face, corner?.let { inkOf(it) },
            hintLineTop = corner?.top?.toFloat() ?: 0f, hintAt = corner?.let { it.top + it.translationY } ?: 0f,
            dy = main.translationY, capitalDrop = KeyLegend.capitalDrop(main.paint), liftsTails = cap.liftsTails, size = main.textSize,
            row = row, glow = main.shadowRadius,
            hintText = corner?.text?.toString().orEmpty(), hintBaseline = corner?.let { it.top + it.translationY + it.baseline } ?: 0f,
        )
    }


    /**
     * Where [tv]'s letters are drawn in its key, px: centred lines, no font padding (as the keyboard lays them out),
     * moved and scaled as the view is (a corner hint shrinks beside its label).
     */
    private fun inkOf(tv: TextView): RectF {
        val shown = tv.text.toString()
        val r = Rect().also { tv.paint.getTextBounds(shown, 0, shown.length, it) }
        val m = tv.paint.fontMetrics
        val innerH = tv.height - tv.paddingTop - tv.paddingBottom
        val baseline = tv.paddingTop + innerH / 2f - (m.descent - m.ascent) / 2f - m.ascent
        val middle = tv.paddingLeft + (tv.width - tv.paddingLeft - tv.paddingRight) / 2f
        // A skin's own letters (#483) are drawn as paths, centred on the same baseline.
        val paths = (tv as? StyledLegendView)?.shownPaths()?.bounds
        val ink = paths?.let { RectF(middle + it.left, baseline + it.top, middle + it.right, baseline + it.bottom) }
            ?: (middle - tv.paint.measureText(shown) / 2f).let { left -> RectF(left + r.left, baseline + r.top, left + r.right, baseline + r.bottom) }
        return ink.also {
            tv.matrix.mapRect(it)
            it.offset(tv.left.toFloat(), tv.top.toFloat())
        }
    }

    override fun toString() = "$skinId${if (mechanical) " mechanical" else ""} ${page.id}${if (hints) " with hints" else ""}" +
        if (device == Device.PHONE && look == Look.DARK) "" else " (${device.id} ${look.id})"

    companion object {
        /** A pixel each way for rounding the lift, and one for the views' own rounding. */
        private const val SLACK_PX = 2f

        /** A pixel's rounding: what Shift may move a letter by, beyond its capital's drop. */
        private const val ONE_PX = 1f

        /**
         * How far apart a honeycomb row's hints at their top points may stand (#778): one pixel, as each key rounds its
         * hint's top to a whole pixel under a face the stagger moves by a fraction of one.
         */
        private const val ROW_SPREAD_PX = 1f

        /** How much lower than its line's top the page's highest hint may stay: the forms Shift shows may reach higher. */
        private const val HINT_SPREAD_DP = 1.5f

        /** DynamicKeyboardView.LEGEND_GAP_DP: the least room between a label and its corner hint. */
        private const val LEGEND_GAP_DP = 1f

        /** DynamicKeyboardView.LARGE_TAIL_MARGIN: the room under a letter, as a share of its size. */
        private const val TAIL_MARGIN = 0.10f

        /** DynamicKeyboardView.LARGE_TAIL_MARGIN_MECHANICAL: the same on a mechanical key's face. */
        private const val TAIL_MARGIN_MECHANICAL = 0.05f

        /** The room under a capital that keeps it off the face's lower edge (#729), as a share of its size. */
        private const val CAPITAL_ROOM = 0.05f

        /** Any letter page has at least this many letters. */
        private const val MIN_LETTERS = 20

        /** The look with no skin and every skin but those of ring glyphs (laid out by their faces): the seven of #669 among them. */
        private val SKINS = listOf("none") + Skins.ALL.filter { it.letterStyle != LetterStyle.RINGS }.map { it.id }
        private val PAGES = listOf(LegendPage.LARGE, LegendPage.LARGE_SHIFT, LegendPage.RU_LARGE, LegendPage.RU_LARGE_SHIFT, LegendPage.HE_LARGE)

        /**
         * Other screens, with no skin and a New Year one, with hints and Shift, where the page's capitals rise only as
         * far as a hint lets them: a 7 inch tablet and a phone with a large font, whose letters stand otherwise beside
         * their hints.
         */
        private val SCREENS = listOf(Device.TABLET7 to Look.DARK, Device.PHONE to Look.LARGE_FONT)

        /** The honeycomb skins, whose hints stand at their top points in rows (#778): flat above, mechanical too. */
        private val HONEYCOMBS = Skins.ALL.filter { it.outline == KeyOutline.HONEYCOMB }.map { it.id }

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1} hints={2} {3} {4} mechanical={5}")
        fun cases(): List<Array<Any>> =
            SKINS.flatMap { s -> PAGES.flatMap { p -> listOf(false, true).map { arrayOf<Any>(s, p, it, Device.PHONE, Look.DARK, false) } } } +
                SCREENS.flatMap { (d, l) ->
                    listOf("none", "newyear_night_snow").flatMap { s ->
                        listOf(LegendPage.LARGE_SHIFT, LegendPage.RU_LARGE_SHIFT).map { arrayOf<Any>(s, it, true, d, l, false) }
                    }
                } +
                HONEYCOMBS.flatMap { s -> PAGES.map { arrayOf<Any>(s, it, true, Device.PHONE, Look.DARK, true) } }
    }
}
