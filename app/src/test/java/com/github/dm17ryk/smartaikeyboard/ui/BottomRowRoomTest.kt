package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.Looper
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CapEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.math.ceil

/**
 * The last row of keys is drawn whole (#624): the keyboard keeps room under it ([KeyboardSize.bottomMarginPx])
 * for all its keys draw below their cells. Each key of the last row is drawn on its own, at rest and held down,
 * and with the halo the deck draws under it, and the lowest pixel it draws is found: the room under the row
 * holds it, for every shape and every skin, flat and mechanical (#623), the stones that reach into the gaps
 * between them (#516) among them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BottomRowRoomTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val activity: Activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }
    private val density get() = context.resources.displayMetrics.density
    private val plain = KeyboardStyle(entrance = false, showHints = false)

    private val styles: List<Pair<String, KeyboardStyle>> by lazy {
        KeyShape.entries.map { "${it.name} keys" to plain.withShape(it) } +
            KeyShape.entries.map { "mechanical ${it.name} keys" to plain.withShape(it).copy(mechanical = true) } +
            Skins.ALL.map { "${it.id} skin" to plain.withSkin(it) } +
            Skins.ALL.map { "mechanical ${it.id} skin" to plain.withSkin(it).copy(mechanical = true) }
    }

    /** [this] without its skin's [CapEffect.Spot], to tell what the spot alone draws. */
    private fun KeyboardStyle.withoutSpot() = copy(effects = effects.copy(caps = effects.caps.filterNot { it is CapEffect.Spot }))

    /** A spot is a light on the face (#637): nothing of it shows below its key's face, on any key of the last row. */
    @Test
    fun `a spot of light stays on its key's face`() {
        val spotted = Skins.ALL.filter { skin -> skin.effects.caps.any { it is CapEffect.Spot } }
        assertTrue("no skin has a spot", spotted.isNotEmpty())
        val spilled = mutableListOf<String>()
        for (skin in spotted) for (mechanical in listOf(false, true)) {
            val style = plain.withSkin(skin).copy(mechanical = mechanical)
            val lit = lastRowFaces(style)
            val unlit = lastRowFaces(style.withoutSpot())
            val most = lit.zip(unlit).maxOf { (a, b) -> a.lowestDifference(b) }
            if (most > 1) spilled += "${skin.id}${if (mechanical) " mechanical" else ""}: ${most}px below the face"
        }
        assertTrue(spilled.joinToString("\n"), spilled.isEmpty())
    }

    /** A key drawn on its own, [EXTRA] round its cell, and where its face ends in the picture. */
    private class Drawn(val bitmap: Bitmap, val faceBottom: Int) {
        /** How many px below the face the lowest pixel is that [other] draws otherwise; 0 for none. */
        fun lowestDifference(other: Drawn): Int {
            for (y in bitmap.height - 1 downTo faceBottom) {
                for (x in 0 until bitmap.width) if (bitmap.getPixel(x, y) != other.bitmap.getPixel(x, y)) return y - faceBottom + 1
            }
            return 0
        }
    }

    private fun lastRowFaces(style: KeyboardStyle): List<Drawn> {
        val container = build(style)
        val lastRow = (0 until container.childCount).map { container.getChildAt(it) }.last { it is LinearLayout } as ViewGroup
        return (0 until lastRow.childCount).mapNotNull { i ->
            val key = (lastRow.getChildAt(i) as ViewGroup).getChildAt(0)
            val cap = key.background as? KeycapDrawable ?: return@mapNotNull null
            cap.setBounds(0, 0, key.width, key.height)
            val face = RectF().also { cap.restingFace(it, keepToCurve = false) }
            val bitmap = Bitmap.createBitmap(key.width + 2 * EXTRA, key.height + 2 * EXTRA, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply { translate(EXTRA.toFloat(), EXTRA.toFloat()); cap.draw(this) }
            Drawn(bitmap, EXTRA + ceil(face.bottom).toInt())
        }
    }

    @Test
    fun `the room under the last row holds all its keys draw below them`() {
        val cut = mutableListOf<String>()
        val report = StringBuilder()
        var most = 0
        for ((name, style) in styles) {
            val margin = KeyboardSize.bottomMarginPx(style, density)
            val reach = lastRowReach(name, style, margin)
            most = maxOf(most, reach)
            report.append("$name: margin $margin, drawn ${reach}px below\n")
            if (reach > margin) cut += "$name: a key draws ${reach}px below its cell, ${margin}px room"
        }
        println(report)
        assertTrue(cut.joinToString("\n"), cut.isEmpty())
        // The measure sees what it is for: some skin draws past the half gap every keyboard has under it.
        assertTrue("no key drew past half a row gap", most > KeyboardSize.rowGapPx(plain, density) / 2)
    }

    @Test
    fun `fitted stones end under the last row as far down as under the others, at every gap`() {
        val megalith = plain.withSkin(Skins.byId("megalith")!!).withoutSpot()
        for (gap in listOf(0, 2, 4, 12)) for (mechanical in listOf(false, true)) {
            val style = megalith.copy(gapDp = gap, mechanical = mechanical)
            val margin = KeyboardSize.bottomMarginPx(style, density)
            val reach = lastRowReach("megalith, gap $gap", style, margin)
            assertTrue("gap $gap, mechanical $mechanical: ${reach}px drawn, ${margin}px room", reach <= margin)
            val rowGap = KeyboardSize.rowGapPx(style, density) / 2
            assertTrue("gap $gap: no further than into the gap above ($rowGap)", reach <= rowGap + density)
        }
    }

    @Test
    fun `plain keys get only half a row gap`() {
        for (shape in KeyShape.entries) {
            for (mechanical in listOf(false, true)) {
                val style = plain.withShape(shape).copy(mechanical = mechanical)
                assertEquals("$shape, mechanical $mechanical", KeyboardSize.rowGapPx(style, density) / 2,
                    KeyboardSize.bottomMarginPx(style, density))
            }
        }
    }

    @Test
    fun `a skin whose keys light up below them gets more room`() {
        // The laser's red halo under the keys spreads 8dp, and 1dp for the edges: 9dp.
        val laser = plain.withSkin(Skins.ALL.first { it.id == "laser" })
        assertEquals(27, KeyboardSize.bottomMarginPx(laser, density))
        // A typewriter skin's halo is round its own key, inside its cell: half a row gap.
        val typewriter = plain.withSkin(Skins.ALL.first { it.id == "tw_black_chrome" })
        assertEquals(KeyboardSize.rowGapPx(typewriter, density) / 2, KeyboardSize.bottomMarginPx(typewriter, density))
    }

    /**
     * The most px any key of [style]'s last row draws below its cell, checking that the keyboard gives the row
     * [margin] px under it.
     */
    private fun lastRowReach(name: String, style: KeyboardStyle, margin: Int): Int {
        val container = build(style)
        val lastRow = (0 until container.childCount).map { container.getChildAt(it) }.last { it is LinearLayout } as ViewGroup
        var reach = 0
        for (i in 0 until lastRow.childCount) {
            val frame = lastRow.getChildAt(i) as ViewGroup
            val key = frame.getChildAt(0)
            val cap = key.background as? KeycapDrawable ?: continue
            // The room under the key inside its row: the keyboard clips each row to itself.
            assertEquals("$name: the room under the last row", margin, lastRow.height - (frame.top + key.bottom))
            // A drawable gets its bounds when its view is drawn: lay the key out in its cell.
            cap.setBounds(0, 0, key.width, key.height)
            reach = maxOf(reach, below(key.width, key.height) { cap.draw(it) })
            hold(cap, pressed = true)
            reach = maxOf(reach, below(key.width, key.height) { cap.draw(it) })
            hold(cap, pressed = false)
            reach = maxOf(reach, below(key.width, key.height) { cap.drawHaloUnder(it, key.width, key.height) })
        }
        return reach
    }

    /** Presses or lets go of [cap] and lets its spring finish. */
    private fun hold(cap: KeycapDrawable, pressed: Boolean) {
        cap.state = if (pressed) intArrayOf(android.R.attr.state_pressed) else intArrayOf()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }

    /** How many px below a [w] x [h] cell at 0, 0 [paint] draws anything that shows. */
    private fun below(w: Int, h: Int, paint: (Canvas) -> Unit): Int {
        val bitmap = Bitmap.createBitmap(w + 2 * EXTRA, h + 2 * EXTRA, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(EXTRA.toFloat(), EXTRA.toFloat())
        paint(canvas)
        for (y in bitmap.height - 1 downTo EXTRA + h) {
            for (x in 0 until bitmap.width) if ((bitmap.getPixel(x, y) ushr 24) > VISIBLE_ALPHA) return y - EXTRA - h + 1
        }
        return 0
    }

    /** The English letters drawn in [style]: the keys' container. */
    private fun build(style: KeyboardStyle): LinearLayout {
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = style
        keyboard.buildInto(container, KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId))
        keyboard.pauseLights()
        idle()
        return container
    }

    private companion object {
        /** Room round the cell in the test's image, more than any key draws past it. */
        const val EXTRA = 80
        /** Fainter than this is not seen. */
        const val VISIBLE_ALPHA = 8
    }
}
