package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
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
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The last row of keys is drawn whole (#624): the keyboard keeps room under it ([KeyboardSize.bottomMarginPx]),
 * so a key's shadow, rim or glow below its cell is not cut off by the keyboard's bottom edge, as far as the
 * rows above show theirs in the gap below them. For every shape, flat and mechanical, and every skin.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BottomRowRoomTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val activity: Activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }
    private val density get() = context.resources.displayMetrics.density
    private val plain = KeyboardStyle(entrance = false, showHints = false)

    @Test
    fun `the last row's keys are drawn whole for every shape and skin`() {
        val styles = KeyShape.entries.map { "${it.name} keys" to plain.withShape(it) } +
            KeyShape.entries.map { "mechanical ${it.name} keys" to plain.withShape(it).copy(mechanical = true) } +
            Skins.ALL.map { "${it.id} skin" to plain.withSkin(it) }
        val cut = mutableListOf<String>()
        for ((name, style) in styles) {
            val container = build(style)
            val drawn = style.keysDrawn()
            val margin = KeyboardSize.bottomMarginPx(drawn, density)
            // A row above shows what its keys draw below their cells as far as half the gap under it.
            val shownAbove = KeyboardSize.rowGapPx(drawn, density) / 2
            val lastRow = (0 until container.childCount).map { container.getChildAt(it) }.last { it is LinearLayout } as ViewGroup
            for (i in 0 until lastRow.childCount) {
                val frame = lastRow.getChildAt(i) as ViewGroup
                val key = frame.getChildAt(0)
                val cap = key.background as? KeycapDrawable ?: continue
                // The room under the key inside its row: the keyboard clips each row to itself.
                val room = lastRow.height - (frame.top + key.bottom)
                assertEquals("$name: the room under the last row", margin, room)
                val reach = reachBelow(cap, key.width, key.height)
                if (room < minOf(reach, shownAbove)) cut += "$name: key $i draws ${reach}px below its cell, ${room}px room"
            }
        }
        assertTrue(cut.joinToString("\n"), cut.isEmpty())
    }

    @Test
    fun `the room under the last row is at least a rim, the keys' height and their shadow`() {
        for (shape in KeyShape.entries) {
            val style = plain.withShape(shape)
            val reach = ((RIM_DP + style.depthDp + SHADOW_DP) * density).toInt()
            assertTrue("$shape", KeyboardSize.bottomMarginPx(style, density) >= reach)
            assertTrue("$shape: half a row gap", KeyboardSize.bottomMarginPx(style, density) >= KeyboardSize.rowGapPx(style, density) / 2)
        }
    }

    /** How many px below its [w] x [h] cell [cap] draws anything at rest. */
    private fun reachBelow(cap: KeycapDrawable, w: Int, h: Int): Int {
        val bitmap = Bitmap.createBitmap(w + 2 * EXTRA, h + 2 * EXTRA, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(EXTRA.toFloat(), EXTRA.toFloat())
        val saved = android.graphics.Rect(cap.bounds)
        cap.setBounds(0, 0, w, h)
        cap.draw(canvas)
        cap.bounds = saved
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
        const val EXTRA = 40
        /** Fainter than this is not seen. */
        const val VISIBLE_ALPHA = 8
        const val RIM_DP = 1.5f
        const val SHADOW_DP = 1.5f
    }
}
