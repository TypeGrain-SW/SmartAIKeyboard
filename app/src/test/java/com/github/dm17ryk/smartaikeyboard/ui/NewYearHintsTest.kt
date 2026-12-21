package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Region
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins535
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The New Year skins (#535) with the corner hints on, as the keyboard comes: the snow keeps off each letter's
 * label and its corner hint, and every hint stays readable (4.5:1) on what is drawn under it, snow, lights and
 * gloss included. Drawn as the phone draws them.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
class NewYearHintsTest {

    @Test
    fun `the snow keeps off each letter's label and corner hint`() {
        val bad = mutableListOf<String>()
        for (skin in Skins535.ALL.filter { it.effects.newYear?.ornaments == false }) {
            val root = build(skin)
            draw(root)
            var checked = 0
            for (key in letterKeys(root)) {
                val drawn = (key.background as KeycapDrawable).newYearSnow ?: continue
                val snow = Path(drawn.snow!!.path).apply { transform(Matrix().apply { setTranslate(drawn.dx, drawn.dy) }) }
                val region = Region().apply { setPath(snow, Region(-10_000, -10_000, 10_000, 10_000)) }
                val label = siblings(key).first { !isCorner(it) } as TextView
                inkIn(label, key)?.let { if (Region(region).op(it, Region.Op.INTERSECT)) bad += "${skin.id} ${label.text}: snow on the label $it" }
                siblings(key).filter(::isCorner).filterIsInstance<TextView>().forEach { hint ->
                    inkIn(hint, key)?.let { if (Region(region).op(it, Region.Op.INTERSECT)) bad += "${skin.id} ${label.text}: snow on the hint ${hint.text} $it" }
                }
                checked++
            }
            assertTrue("${skin.id}: letters with snow: $checked", checked >= 26)
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun `every corner hint keeps 4,5 to 1 on what is drawn under it`() {
        val bad = mutableListOf<String>()
        for (skin in Skins535.ALL) {
            val root = build(skin)
            val hints = letterKeys(root).flatMap { key -> siblings(key).filter(::isCorner).filterIsInstance<TextView>() }
                .filter { !it.text.isNullOrBlank() && it.visibility == View.VISIBLE }
            assertTrue("${skin.id}: hints found: ${hints.size}", hints.size >= 20)
            val colors = hints.map { it.currentTextColor }
            // What lies under each hint: drawn with the hint all but clear (still there, so the snow keeps off it).
            hints.forEach { it.setTextColor(it.currentTextColor and 0x00FFFFFF or 0x01000000) }
            val under = draw(root)
            hints.zip(colors).forEach { (hint, color) ->
                hint.setTextColor(color)
                val ink = inkIn(hint, root) ?: return@forEach
                val ratios = mutableListOf<Double>()
                for (y in ink.top until ink.bottom) for (x in ink.left until ink.right) ratios += ThemeColors.contrast(color, under.getPixel(x, y))
                ratios.sort()
                // All but the worst tenth of the box: a glint's dot or a bulb's edge may touch a corner of it.
                val low = ratios[ratios.size / 10]
                if (low < MIN_CONTRAST) bad += "${skin.id} '${hint.text}' at $ink: ${"%.2f".format(low)}"
            }
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    private fun build(skin: Skin): ViewGroup {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = KeyboardStyle(entrance = false, showHints = true).withSkin(skin).shown(systemNight = true)
        keyboard.buildInto(container, KeyboardLoader.load(activity, KeyboardLanguage.all(activity).first().resId))
        keyboard.pauseLights()
        idle()
        return container
    }

    private fun draw(root: View): Bitmap =
        Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }

    /** The letters' keycap views (a letter's label and hint are its siblings). */
    private fun letterKeys(root: View): List<View> = views(root).filter { v ->
        (v.background as? KeycapDrawable)?.newYearRole == KeyRole.LETTER && v !is ViewGroup
    }

    private fun siblings(v: View): List<View> = (v.parent as ViewGroup).let { p -> (0 until p.childCount).map(p::getChildAt) - v }

    private fun isCorner(c: View): Boolean {
        val lp = c.layoutParams as? FrameLayout.LayoutParams ?: return false
        return lp.height != MATCH_PARENT && lp.gravity and Gravity.VERTICAL_GRAVITY_MASK == Gravity.TOP
    }

    /** The box of [tv]'s ink (its text as drawn, one px in from each side) in [ancestor]'s coordinates; null for none. */
    private fun inkIn(tv: TextView, ancestor: View): Rect? {
        val text = tv.text?.toString().orEmpty()
        val layout = tv.layout ?: return null
        if (text.isBlank()) return null
        val bounds = Rect()
        tv.paint.getTextBounds(text, 0, text.length, bounds)
        val x = tv.totalPaddingLeft + layout.getLineLeft(0)
        val ink = Rect(
            (x + bounds.left).toInt() + 1, tv.baseline + bounds.top + 1,
            (x + bounds.right).toInt() - 1, tv.baseline + bounds.bottom - 1,
        )
        var at: View = tv
        while (at !== ancestor) {
            ink.offset(at.left + at.translationX.toInt(), at.top + at.translationY.toInt())
            at = at.parent as? View ?: return null
            if (at === ancestor) break
        }
        // In a sibling's coordinates: the views share their parent's place.
        if (ancestor !== tv && tv.parent === ancestor.parent) ink.offset(-ancestor.left - ancestor.translationX.toInt(), -ancestor.top - ancestor.translationY.toInt())
        return ink.takeIf { it.width() > 0 && it.height() > 0 }
    }

    private fun views(root: View): List<View> =
        listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()

    private companion object {
        const val MIN_CONTRAST = 4.5
    }
}
