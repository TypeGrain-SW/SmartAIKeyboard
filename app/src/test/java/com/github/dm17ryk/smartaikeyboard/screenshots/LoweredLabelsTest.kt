package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Labels lowered under their hints at the top of their faces (#853, DynamicKeyboardView's hintsToRim):
 * - on a plain fully rounded look (Pill, Round: its hints already on top) with a large Letter size and short keys, the
 *   page's letters go lower and larger, but every one stays inside its key, as drawn: the room a lower letter gains under
 *   its hint it loses at its foot;
 * - a key whose face follows its label (the watch dial's 6 o'clock mark, which it leaves out under a letter's tail)
 *   is told where the label is drawn, lowered too: told where it was before, a lowered Ц or Щ reached the mark.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LoweredLabelsTest {

    @Test
    fun plainRoundLooksKeepTheirLoweredLettersInTheirKeys() {
        val failed = mutableListOf<String>()
        var lowered = 0
        for (shape in listOf(KeyShape.PILL, KeyShape.ROUND)) for (fontScale in FONT_SCALES) for (page in PAGES) {
            val look = KeyboardStyle(entrance = false, showHints = true, lighting = LightingStyle(reflections = false))
                .copy(shape = shape, legendPct = LARGEST_PCT, heightPct = SHORT_PCT, numberRow = true)
            build(look, page, fontScale) { keys, view ->
                if (rimShift(view).values.any { it > 0f }) lowered++
                val r = Rect()
                // At rest and with Shift: a capital is taller, and drawn lower.
                for (shift in listOf(false, true)) {
                    if (shift) {
                        view.setAutoShift(true)
                        idle()
                        keys.draw(Canvas(Bitmap.createBitmap(keys.width, keys.height, Bitmap.Config.ARGB_8888)))
                    }
                    for ((cell, label) in labels(keys)) {
                        val text = label.text.toString()
                        label.paint.getTextBounds(text, 0, text.length, r)
                        val baseline = label.top + label.translationY + label.baseline
                        val top = baseline + r.top
                        val bottom = baseline + r.bottom
                        if (top < -SLACK_PX || bottom > cell.height + SLACK_PX) {
                            failed += "$shape font x$fontScale ${page.id}${if (shift) " Shift" else ""} '$text': " +
                                "ink ${top.toInt()}..${bottom.toInt()} px in a key ${cell.height} px tall"
                        }
                    }
                }
            }
        }
        // The case this test is for: some of these pages lower their letters.
        assertTrue("no page lowered its letters", lowered > 0)
        assertTrue(failed.joinToString("; "), failed.isEmpty())
    }

    @Test
    fun aFaceThatFollowsItsLabelIsToldWhereTheLoweredLabelIs() {
        val failed = mutableListOf<String>()
        var followed = 0
        for (mechanical in listOf(false, true)) {
            val base = KeyboardStyle(entrance = false, showHints = true, lighting = LightingStyle(reflections = false))
            val look = base.withSkin(Skins.byId(DIAL)!!).copy(mechanical = mechanical)
            build(look, LegendPage.RU) { keys, view ->
                val shifts = rimShift(view)
                val r = Rect()
                for ((_, label) in labels(keys)) {
                    val drop = shifts[label] ?: continue
                    if (drop <= 0f) continue
                    val cap = (label.parent as FrameLayout).getChildAt(0).background as? KeycapDrawable ?: continue
                    val told = cap.legendInk()?.takeUnless { it.isEmpty } ?: continue
                    followed++
                    // Where it is drawn, from the key's middle, the face's own place at rest left out ([reportLegendInk]):
                    // a mechanical face is smaller, its label's ink told on it as drawn there, so only its middle is compared
                    // on a flat key, and on a mechanical one that it moved down by the drop.
                    val text = label.text.toString()
                    label.paint.getTextBounds(text, 0, text.length, r)
                    val middle = label.top + label.translationY + label.baseline + r.exactCenterY() - label.height / 2f - cap.restingFaceOffset()
                    val off = told.centerY() - middle
                    if (!mechanical && abs(off) > SLACK_PX) failed += "flat '$text': told ${told.centerY()} px, drawn $middle px from the middle"
                    if (mechanical && off < -drop / 2f) failed += "mechanical '$text': told ${told.centerY()} px, drawn $middle px, lowered $drop px"
                }
            }
        }
        assertTrue("no lowered label on a face that follows it", followed > 0)
        assertTrue(failed.joinToString("; "), failed.isEmpty())
    }

    /** Builds [page] in [look], draws it once (a label's text layout is made as it is drawn) and runs [check] on it. */
    private fun build(look: KeyboardStyle, page: LegendPage, fontScale: Float = 1f, check: (LinearLayout, DynamicKeyboardView) -> Unit) {
        applyScreen(Device.PHONE, Look.DARK)
        page.language?.let { RuntimeEnvironment.setQualifiers("+${if (it == "he") "iw" else it}") }
        RuntimeEnvironment.setFontScale(fontScale)
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            val view = DynamicKeyboardView(activity) { }.apply {
                style = look.shown(systemNight = true)
                langLabel = "Lang"
                buildInto(keys, letterPage(KeyboardLoader.load(activity, page.xml)))
                pauseLights()
            }
            idle()
            keys.draw(Canvas(Bitmap.createBitmap(keys.width, keys.height, Bitmap.Config.ARGB_8888)))
            check(keys, view)
        }
        idle()
        RuntimeEnvironment.setFontScale(1f)
    }

    /** Each one-character key's cell and its label. */
    private fun labels(keys: LinearLayout): List<Pair<FrameLayout, TextView>> =
        descendants(keys).filterIsInstance<FrameLayout>().mapNotNull { cell ->
            val label = (0 until cell.childCount).map { cell.getChildAt(it) }.filterIsInstance<TextView>()
                .firstOrNull { it.layoutParams.width == MATCH_PARENT } ?: return@mapNotNull null
            if (label.text.length != 1) null else cell to label
        }.toList()

    /** How far down each label was moved under a hint on its face's rim, px. */
    @Suppress("UNCHECKED_CAST")
    private fun rimShift(view: DynamicKeyboardView): Map<TextView, Float> =
        DynamicKeyboardView::class.java.getDeclaredField("rimShift").apply { isAccessible = true }.get(view) as Map<TextView, Float>

    private companion object {
        /** The keyboard's least height setting and largest Letter size, percent (KeyboardStyle's HEIGHT_RANGE, LEGEND_RANGE). */
        const val SHORT_PCT = 70
        const val LARGEST_PCT = 150

        /** The system's font sizes: as made, larger, the largest. */
        val FONT_SCALES = listOf(1f, 1.3f, 2f)

        /** The views' rounding, px. */
        const val SLACK_PX = 1.5f

        /** A skin whose dial leaves out its 6 o'clock mark under a letter's tail. */
        const val DIAL = "watch_dial"

        val PAGES = listOf(LegendPage.EN, LegendPage.RU, LegendPage.HE)
    }
}
