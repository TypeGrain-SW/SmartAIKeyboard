package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.RoundFace
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Shift on a keyboard of round typewriter keys (#598), as drawn: Bubblegum mix's Russian page. A capital
 * takes more of a round face than its small letter, so with Shift on the page's letters are drawn smaller,
 * every capital inside its key's face and off the rim; with Shift off again the small letters are back at
 * the size they had, inside their faces too. Each letter is measured where its view lays it out.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShiftFaceFitTest {
    @Test
    fun capitalsFitTheFaceAndSmallLettersComeBack() {
        applyScreen(Device.PHONE, Look.DARK)
        RuntimeEnvironment.setQualifiers("+ru")
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            val keyboard = DynamicKeyboardView(activity) { }.apply {
                style = KeyboardStyle(entrance = false, showHints = false, lighting = LightingStyle(reflections = false))
                    .withSkin(Skins.byId(SKIN)!!).shown(systemNight = true)
                buildInto(keys, KeyboardLoader.load(activity, R.xml.layout_ru_jcuken))
                pauseLights()
            }
            settle(keys)
            val gap = RoundFace.GAP_DP * activity.resources.displayMetrics.density
            val letters = descendants(keys).filterIsInstance<TextView>()
                .filter { it.isShown && it.text.length == 1 && it.text[0].isLetter() }.toList()
            assertTrue("${letters.size} letter keys", letters.size >= MIN_LETTERS)
            val rest = letters.map { it.textSize }.distinct()
            assertEquals("one size for the page's letters: $rest", 1, rest.size)
            assertFits("small letters", letters, gap)

            keyboard.setAutoShift(true)
            settle(keys)
            assertTrue("Shift shows capitals", letters.all { it.text.toString() == it.text.toString().uppercase(RU) })
            val shifted = letters.map { it.textSize }.distinct()
            assertEquals("one size for the page's capitals: $shifted", 1, shifted.size)
            assertTrue("capitals ${shifted[0]} px are drawn smaller than small letters ${rest[0]} px", shifted[0] < rest[0])
            assertFits("capitals", letters, gap)

            keyboard.setAutoShift(false)
            settle(keys)
            assertTrue("Shift off shows small letters", letters.all { it.text.toString() == it.text.toString().lowercase(RU) })
            letters.forEach { assertEquals("'${it.text}' back at the small letters' size", rest[0], it.textSize, 0f) }
            assertFits("small letters again", letters, gap)
        }
        idle()
    }

    /**
     * Runs what is due, then lays [keys] out and draws them as the next frames would: the letters' views laid out
     * again at their new size (fitting them may ask for one more layout).
     */
    private fun settle(keys: View) {
        idle()
        val root = keys.rootView
        repeat(LAYOUTS) {
            root.measure(MeasureSpec.makeMeasureSpec(root.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(root.height, MeasureSpec.EXACTLY))
            root.layout(root.left, root.top, root.right, root.bottom)
            idle()
        }
        keys.draw(Canvas(Bitmap.createBitmap(keys.width, keys.height, Bitmap.Config.ARGB_8888)))
    }

    /** Fails naming every one of [letters] whose letters reach closer than [gap] px to its key's face's edge. */
    private fun assertFits(what: String, letters: List<TextView>, gap: Float) {
        val off = letters.filterNot { onFace(it, gap) }.map { it.text }
        assertTrue("$what over the rim: $off", off.isEmpty())
    }

    /**
     * Whether the letters of [tv], where its view lays them out (its padding, its baseline, its move onto the
     * face), keep [gap] px inside its key's round face at rest, give or take a pixel of rounding.
     */
    private fun onFace(tv: TextView, gap: Float): Boolean {
        val cell = tv.parent as ViewGroup
        val cap = (0 until cell.childCount).map { cell.getChildAt(it).background }.filterIsInstance<KeycapDrawable>().first()
        val face = cap.restingRoundFace(cell.width, cell.height) ?: return false
        val shown = tv.text.toString()
        val layout = checkNotNull(tv.layout) { "'$shown' is not laid out" }
        val ink = Rect().also { tv.paint.getTextBounds(shown, 0, shown.length, it) }
        val left = tv.left + tv.translationX + tv.compoundPaddingLeft + layout.getLineLeft(0)
        val baseline = tv.top + tv.translationY + tv.baseline
        val cx = cell.width / 2f + face.centerDx
        val cy = cell.height / 2f + face.centerDy
        return listOf(left + ink.left, left + ink.right).all { x ->
            listOf(baseline + ink.top, baseline + ink.bottom).all { y -> face.holds(x - cx, y - cy, gap - SLACK_PX) }
        }
    }

    private companion object {
        const val SKIN = "sweet_mix"
        const val MIN_LETTERS = 30
        /** The rounding of a view's padding and baseline to whole pixels. */
        const val SLACK_PX = 1f
        /** Layout passes: one for the new labels, one for what fitting them asks for. */
        const val LAYOUTS = 2
        val RU: Locale = Locale.forLanguageTag("ru")
    }
}
