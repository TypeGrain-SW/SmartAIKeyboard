package com.github.dm17ryk.smartaikeyboard.ui.letters

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.RoundFace
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Key letters (#487) on the keyboard: the skeletons load from the app's assets, a styled key draws its
 * letter's paths, and anything without a centre line (a comma, a word) falls back to the font. Normal
 * letters are the plain text views they always were.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
class StyledLegendViewTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the skeletons load from the assets once, with every keyboard letter`() {
        val all = GlyphSkeletons.all(context)
        assertTrue("${all.size} letters", all.size > 150)
        assertSame(all, GlyphSkeletons.all(context))
        assertNotNull(GlyphSkeletons.of(context, "ж"))
        assertNotNull(GlyphSkeletons.of(context, "א"))
        assertNull(GlyphSkeletons.of(context, ","))
    }

    @Test
    fun `a styled letter draws its paths, a comma or a word is drawn as text`() {
        val view = StyledLegendView(context, LetterStyle.BLOCK).apply { setTextSize(TypedValue.COMPLEX_UNIT_PX, 60f) }
        view.text = "ж"
        val paths = view.shownPaths()
        assertNotNull(paths)
        assertSame("the same letter and size: looked up once", paths, view.shownPaths())
        view.text = ","
        assertNull(view.shownPaths())
        view.text = "ok"
        assertNull(view.shownPaths())
        assertNull(LetterPaths.of(context, "a", LetterStyle.NORMAL, 60f))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a letter resized during the layout is drawn on its key, not above it`() {
        // The page's labels are fitted while the keys are laid out (#598): a new size drops the text's layout, and
        // the letter was drawn at no baseline, above the key: only the first letters of a typewriter page showed.
        val view = StyledLegendView(context, LetterStyle.BLOCK).apply {
            gravity = Gravity.CENTER
            text = "w"
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 60f)
        }
        val exactly = { px: Int -> View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY) }
        view.measure(exactly(100), exactly(140))
        view.layout(0, 0, 100, 140)
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, 50f)
        val bitmap = Bitmap.createBitmap(100, 140, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val rows = (0 until 140).filter { y -> (0 until 100).any { x -> Color.alpha(bitmap.getPixel(x, y)) > 128 } }
        assertTrue("the letter shows", rows.isNotEmpty())
        assertTrue("in the middle of its key: ${rows.first()}..${rows.last()}", rows.first() > 35 && rows.last() < 105)
    }

    @Test
    fun `the letter's paths are made once per letter, style and size`() {
        val a = LetterPaths.of(context, "a", LetterStyle.CIRCUIT, 50f)
        assertSame(a, LetterPaths.of(context, "a", LetterStyle.CIRCUIT, 50f))
        assertNotNull(a!!.lines)
        assertTrue(a.lineWidth > 0f)
        assertTrue("another size is another path", a !== LetterPaths.of(context, "a", LetterStyle.CIRCUIT, 51f))
    }

    @Test
    fun `normal letters stay plain text views, a style draws them all`() {
        assertEquals(0, labels(LetterStyle.NORMAL).count { it is StyledLegendView })
        val styled = labels(LetterStyle.DIAL)
        val letters = styled.filterIsInstance<StyledLegendView>()
        assertTrue("${letters.size} styled keys", letters.size >= 26)
        assertTrue("every letter key draws its shape", letters.filter { it.text.length == 1 && it.text[0].isLetter() }.all { it.shownPaths() != null })
    }

    @Test
    fun `on round typewriter keys a ring glyph and its letter are laid out on the face`() {
        val gap = RoundFace.GAP_DP * context.resources.displayMetrics.density
        val rings = labels(LetterStyle.RINGS, KeyShape.TYPEWRITER).filterIsInstance<StyledLegendView>()
            .filter { it.shownPaths() != null }
        assertTrue("${rings.size} ring glyphs", rings.size >= 26)
        for (view in rings) {
            val face = view.roundFace
            assertNotNull("'${view.text}' knows its face", face)
            // The letter fits the face above the ring at the size it is drawn (#598): not at a size fitted to a
            // glyph the face does not draw.
            val share = view.ringLetterShare(face!!, view.text.toString(), view.textSize, gap)!!
            assertTrue("'${view.text}' fits at ${"%.3f".format(share)} of its size", share >= 1f - 1e-3f)
        }
        assertTrue("on a flat key, the cell", labels(LetterStyle.RINGS).filterIsInstance<StyledLegendView>().all { it.roundFace == null })
    }

    /** The labels of the English keyboard drawn with [letters], on keys of [shape]. */
    private fun labels(letters: LetterStyle, shape: KeyShape = KeyShape.CYLINDRICAL): List<TextView> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        DynamicKeyboardView(activity) { }.apply {
            style = KeyboardStyle(entrance = false, letterStyle = letters, shape = shape)
            buildInto(container, KeyboardLoader.load(activity, R.xml.layout_en_qwerty))
            pauseLights()
        }
        idle()
        return textViews(container)
    }

    private fun textViews(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textViews(v.getChildAt(it)) }
        else -> emptyList()
    }
}
