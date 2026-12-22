package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.os.Looper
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
import com.github.dm17ryk.smartaikeyboard.ui.FaceIconButton
import com.github.dm17ryk.smartaikeyboard.ui.FittedButton
import com.github.dm17ryk.smartaikeyboard.ui.RoundFace
import com.github.dm17ryk.smartaikeyboard.ui.letters.StyledLegendView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.math.abs

/**
 * Legends on round typewriter keys (#598), as drawn:
 * - a page key's label (123) sinks with its face while the key is held, and stays inside the face held and up;
 * - a key too narrow for a ring glyph and its letter shows the plain letter, and the page's labels keep a size;
 * - Shift leaves a ring glyph where the face puts it, also on the large keys layout's lower labels.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoundKeyLegendsTest {
    @Test
    fun pageKeyLabelSinksWithThePressedFace() {
        applyScreen(Device.PHONE, Look.DARK)
        for (height in HEIGHTS) {
            val look = KeyboardStyle(entrance = false, showHints = false).withShape(KeyShape.TYPEWRITER)
                .copy(mechanical = true, depthPct = 100, heightPct = height)
            keyboard(look, R.xml.layout_en_qwerty) { _, keys ->
                val key = descendants(keys).filterIsInstance<FittedButton>().first { it.text.toString() == "123" }
                val cap = key.background as KeycapDrawable
                val gap = RoundFace.GAP_DP * key.resources.displayMetrics.density
                assertEquals("$height%: 123's label is off its resting face while up", 0f, key.labelTravel, SLACK_PX)
                assertOnFace("$height%: 123 up", key, cap, gap)
                press(key, true)
                assertTrue("$height%: 123's label stays up while the key is held (moved ${key.labelTravel} px)", key.labelTravel > SLACK_PX)
                assertOnFace("$height%: 123 held", key, cap, gap)
                press(key, false)
                assertEquals("$height%: 123's label does not come back up", 0f, key.labelTravel, SLACK_PX)
                assertOnFace("$height%: 123 let go", key, cap, gap)
            }
        }
    }

    @Test
    fun narrowRingKeysShowThePlainLetter() {
        applyScreen(Device.PHONE, Look.DARK)
        RuntimeEnvironment.setQualifiers("+ru")
        val look = KeyboardStyle(entrance = false, showHints = false, letterStyle = LetterStyle.RINGS).withShape(KeyShape.TYPEWRITER)
        val width = (NARROW_DP * RuntimeEnvironment.getApplication().resources.displayMetrics.density).toInt()
        keyboard(look, R.xml.layout_ru_jcuken, widthPx = width) { _, keys ->
            val letters = descendants(keys).filterIsInstance<StyledLegendView>().filter { it.isShown }.toList()
            assertTrue("${letters.size} letter keys", letters.size >= MIN_LETTERS)
            val plain = letters.filter { it.plainText }
            assertTrue("no key is too narrow for its ring at $NARROW_DP dp: the fallback is not reached", plain.isNotEmpty())
            plain.forEach {
                assertNull("'${it.text}' is drawn as a ring glyph", it.shownPaths())
                assertNull("'${it.text}' keeps a face for a ring", it.roundFace)
            }
            val legends = descendants(keys).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotBlank() }.toList()
            val none = legends.filter { it.textSize < MIN_TEXT_PX }.map { "'${it.text}' ${it.textSize}" }
            assertTrue("legends drawn at no size: $none", none.isEmpty())
        }
    }

    @Test
    fun shiftLeavesRingGlyphsOnTheirFaces() {
        applyScreen(Device.PHONE, Look.DARK)
        val look = KeyboardStyle(entrance = false, showHints = false, letterStyle = LetterStyle.RINGS).withShape(KeyShape.TYPEWRITER)
            .withLargeKeys()
        keyboard(look, R.xml.layout_en_qwerty) { keyboard, keys ->
            assertTrue("not the large keys layout", keyboard.letterPage(KeyboardLoader.load(keys.context, R.xml.layout_en_qwerty)).largeKeys)
            for (shift in listOf(false, true, false)) {
                keyboard.setAutoShift(shift)
                settle(keys)
                val rings = descendants(keys).filterIsInstance<StyledLegendView>().filter { it.isShown && it.ringOnFace }.toList()
                assertTrue("Shift $shift: ${rings.size} ring glyphs", rings.size >= MIN_RINGS)
                val off = rings.map { it.text to offFace(it) }.filter { abs(it.second) > SLACK_PX }
                assertTrue("Shift $shift: ring glyphs off their faces (px): $off", off.isEmpty())
            }
        }
    }

    /**
     * Every letter style shows in the frame drawn right after the layout that refits the labels, which no
     * screenshot draws (#598). A screenshot (Roborazzi's capture, and [settle] here) lays the page out twice before
     * it draws: the second pass gives every label its text layout back, so the letters looked right in every golden.
     * On a phone the keys are drawn right after the pass that fits their labels, and a label resized in it had no
     * text layout and so no baseline: a styled letter was drawn above its key, and only a few letters showed.
     * This test lays out once, as a phone does, and checks the letters there and again with Shift.
     */
    @Test
    fun styledLettersShowInTheFrameRightAfterARefitThatScreenshotsNeverDraw() {
        applyScreen(Device.PHONE, Look.DARK)
        for (letters in LetterStyle.entries - LetterStyle.NORMAL) {
            val look = KeyboardStyle(entrance = false, showHints = false, letterStyle = letters).withShape(KeyShape.TYPEWRITER)
            keyboard(look, R.xml.layout_en_qwerty) { keyboard, keys ->
                // A narrower keyboard (one-handed mode, a turned phone): the keys change size, so their labels are fitted again.
                keys.layoutParams = keys.layoutParams.apply { width = keys.width * NARROWER_PCT / 100 }
                layOutOnce(keys)
                val resized = shownLetters(keys).count { it.layout == null }
                assertTrue("$letters: no label was resized in the layout, the case is not reached", resized > 0)
                assertLettersOnKeys("$letters", keys)
                keyboard.setAutoShift(true)
                layOutOnce(keys)
                assertLettersOnKeys("$letters with Shift", keys)
            }
        }
    }

    private fun shownLetters(keys: View) =
        descendants(keys).filterIsInstance<StyledLegendView>().filter { it.isShown && it.text.isNotBlank() }.toList()

    /** One measure and layout of [keys]' window and nothing else, as before a frame is drawn. */
    private fun layOutOnce(keys: View) {
        val root = keys.rootView
        root.measure(MeasureSpec.makeMeasureSpec(root.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(root.height, MeasureSpec.EXACTLY))
        root.layout(root.left, root.top, root.right, root.bottom)
    }

    /** Fails with [what] unless each shown letter of [keys], drawn now, has its ink inside its key and off its edges. */
    private fun assertLettersOnKeys(what: String, keys: View) {
        val letters = shownLetters(keys)
        assertTrue("$what: ${letters.size} letter keys", letters.size >= EN_LETTERS)
        val off = letters.mapNotNull { v ->
            val bitmap = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(bitmap))
            val rows = (0 until v.height).filter { y -> (0 until v.width).any { x -> bitmap.getPixel(x, y) ushr 24 > INK_ALPHA } }
            val inside = rows.isNotEmpty() && rows.first() > 0 && rows.last() < v.height - 1
            if (inside) null else "'${v.text}' rows ${rows.firstOrNull()}..${rows.lastOrNull()} of ${v.height}"
        }
        assertTrue("$what: letters not drawn on their keys: $off", off.isEmpty())
    }

    @Test
    fun iconsSitInTheMiddleOfTheirFaces() {
        applyScreen(Device.PHONE, Look.DARK)
        for (id in ICON_SKINS) {
            val look = KeyboardStyle(entrance = false, showHints = false).withSkin(Skins.byId(id)!!)
            keyboard(look, R.xml.layout_en_qwerty) { _, keys ->
                val icons = descendants(keys).filterIsInstance<FaceIconButton>().filter { it.isShown }.toList()
                // Shift, Delete, the emoji key and Enter.
                assertTrue("$id: ${icons.size} icon keys", icons.size >= MIN_ICONS)
                val gap = RoundFace.GAP_DP * keys.resources.displayMetrics.density
                for (icon in icons) {
                    val cap = icon.background as KeycapDrawable
                    val name = icon.contentDescription ?: icon.drawable.javaClass.simpleName
                    assertIconOnFace("$id $name up", icon, cap, gap)
                    press(icon, true)
                    assertTrue("$id $name: the icon stays up while the key is held", icon.iconTravel > SLACK_PX)
                    assertIconOnFace("$id $name held", icon, cap, gap)
                    press(icon, false)
                    assertIconOnFace("$id $name let go", icon, cap, gap)
                }
            }
        }
    }

    /**
     * Fails with [what] unless [icon]'s drawable, where it is drawn (fitted into the padding, moved onto the face,
     * made smaller to fit it and sunk with it), has its middle within a pixel of the middle of its cap's face as
     * the cap is drawn now, and its strokes' share of it on the face, [gap] px in.
     */
    private fun assertIconOnFace(what: String, icon: FaceIconButton, cap: KeycapDrawable, gap: Float) {
        val face = checkNotNull(cap.roundFaceNow()) { "$what: not a round key" }
        val box = RectF(icon.drawable.bounds).also { icon.imageMatrix.mapRect(it) }
        box.offset(icon.paddingLeft.toFloat(), icon.paddingTop.toFloat())
        // Made smaller about the middle of what the padding leaves, then moved onto the face and sunk.
        val cx = icon.paddingLeft + (icon.width - icon.paddingLeft - icon.paddingRight) / 2f
        val cy = icon.paddingTop + (icon.height - icon.paddingTop - icon.paddingBottom) / 2f
        val s = icon.faceScale
        val drawn = RectF(cx + s * (box.left - cx), cy + s * (box.top - cy), cx + s * (box.right - cx), cy + s * (box.bottom - cy))
        drawn.offset(icon.onFaceX, icon.onFaceY + icon.iconTravel)
        val fx = icon.width / 2f + face.centerDx
        val fy = icon.height / 2f + face.centerDy
        assertEquals("$what: the icon's middle across, from the face's", 0f, drawn.centerX() - fx, SLACK_PX)
        assertEquals("$what: the icon's middle down, from the face's", 0f, drawn.centerY() - fy, SLACK_PX)
        val hw = drawn.width() * ICON_INK / 2f
        val hh = drawn.height() * ICON_INK / 2f
        val corners = listOf(-hw to -hh, hw to -hh, -hw to hh, hw to hh)
        val out = corners.filterNot { (x, y) -> face.holds(drawn.centerX() - fx + x, drawn.centerY() - fy + y, gap - SLACK_PX) }
        assertTrue("$what: the icon's strokes reach over the rim at $out", out.isEmpty())
    }

    /**
     * Builds the letters of [layout] in [look] as the keyboard service does ([DynamicKeyboardView.letterPage]),
     * [widthPx] wide (0: the screen's width, as a one-handed keyboard's keys get less), then runs [check].
     */
    private fun keyboard(look: KeyboardStyle, layout: Int, widthPx: Int = 0, check: (DynamicKeyboardView, LinearLayout) -> Unit) {
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val width = if (widthPx > 0) widthPx else MATCH_PARENT
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(width, WRAP_CONTENT)) })
            val keyboard = DynamicKeyboardView(activity) { }.apply {
                style = look
                keysWidthPx = widthPx
                buildInto(keys, letterPage(KeyboardLoader.load(activity, layout)))
                pauseLights()
            }
            settle(keys)
            check(keyboard, keys)
        }
        idle()
    }

    /** Runs what is due, lays [keys] out again as fitting their labels may ask, and draws them (the caps get their bounds). */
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

    private fun press(key: View, down: Boolean) {
        key.isPressed = down
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PRESS_SETTLE_MS)) // the keycap's press runs as an animation
        key.draw(Canvas(Bitmap.createBitmap(key.width, key.height, Bitmap.Config.ARGB_8888)))
    }

    /**
     * Fails with [what] unless the label of [key], where it is drawn (centred in its padding, moved onto the face
     * and sunk with it), keeps [gap] px inside its cap's face as the cap is drawn now, give or take a pixel.
     */
    private fun assertOnFace(what: String, key: FittedButton, cap: KeycapDrawable, gap: Float) {
        val face = checkNotNull(cap.roundFaceNow()) { "$what: not a round key" }
        val shown = key.text.toString()
        val ink = Rect().also { key.paint.getTextBounds(shown, 0, shown.length, it) }
        val left = key.compoundPaddingLeft + checkNotNull(key.layout) { "$what: not laid out" }.getLineLeft(0)
        val baseline = key.baseline + key.onFace + key.labelTravel
        val cx = key.width / 2f + face.centerDx
        val cy = key.height / 2f + face.centerDy
        val corners = listOf(left + ink.left, left + ink.right).flatMap { x -> listOf(baseline + ink.top, baseline + ink.bottom).map { x to it } }
        val out = corners.filterNot { (x, y) -> face.holds(x - cx, y - cy, gap - SLACK_PX) }
        assertTrue("$what: the label's corners $out are over the rim", out.isEmpty())
    }

    /**
     * How far, in px, the face [ring] lays its ring glyph out on is from its key's face as the cap draws it at rest:
     * the view's place (its move with the face, and any capital's) and its [StyledLegendView.roundFace].
     */
    private fun offFace(ring: StyledLegendView): Float {
        val cell = ring.parent as ViewGroup
        val cap = (0 until cell.childCount).map { cell.getChildAt(it).background }.filterIsInstance<KeycapDrawable>().first()
        val face = checkNotNull(cap.restingRoundFace(cell.width, cell.height))
        val drawn = ring.top + ring.translationY + ring.height / 2f + ring.roundFace!!.centerDy
        return drawn - (cell.height / 2f + face.centerDy)
    }

    private companion object {
        /** The keyboard heights (percent) at which the page keys' label had the least room on a round face. */
        val HEIGHTS = listOf(70, 74)
        /** A narrow one-handed row's width: about 12 dp per Russian key. */
        const val NARROW_DP = 170
        const val MIN_LETTERS = 30
        /** The English page's letter keys. */
        const val EN_LETTERS = 26
        /** The keyboard's width after it narrows, in percent. */
        const val NARROWER_PCT = 90
        /** A pixel this opaque counts as a letter's ink. */
        const val INK_ALPHA = 128
        const val MIN_RINGS = 20
        /** Smaller than any label on a keyboard: none is drawn at no size. */
        const val MIN_TEXT_PX = 1f
        /** The rounding of a view's padding and baseline to whole pixels. */
        const val SLACK_PX = 1f
        /** Layout passes: one for the new labels, one for what fitting them asks for. */
        const val LAYOUTS = 2
        /** Longer than a keycap's press and release animations. */
        const val PRESS_SETTLE_MS = 500L
        /** A typewriter skin and Bubblegum mix: round faces whose middle is above the key's. */
        val ICON_SKINS = listOf("tw_vintage", "sweet_mix")
        const val MIN_ICONS = 4
        /** The share of their 24 dp grid the keys' line icons draw their strokes in. */
        const val ICON_INK = 0.85f
    }
}
