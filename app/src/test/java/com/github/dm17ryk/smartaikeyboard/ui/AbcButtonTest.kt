package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.InsetDrawable
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiPrefs
import com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropKeys
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeModes
import com.github.dm17ryk.smartaikeyboard.ui.theme.functionLegend
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyOutline
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins522
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/**
 * ABC (#462): every panel shown in place of the keys has the same ABC key, on one line at any font size
 * (the key grows with its label, or the label shrinks to the bar), drawn as a key of the theme.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AbcButtonTest {

    @Test
    fun `ABC is one line and whole in every panel at the largest font`() = checkPanels(Look.LARGEST_FONT)

    @Test
    fun `ABC is one line and whole right to left at the largest font`() = checkPanels(Look.RTL_LARGEST_FONT)

    @Test
    fun `ABC is one line and whole at the usual font`() = checkPanels(Look.LIGHT)

    @Test
    fun `ABC is drawn as a key in the theme's function key colors`() {
        applyScreen(Device.PHONE, Look.DARK)
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (theme in listOf(Themes.PAPER, Themes.GRAPHITE)) {
            val keys = KeyboardStyle(theme = theme)
            val abc = abcOf(ClipboardPanelView(context).also { it.applyTheme(theme, keys) })
            assertNotNull("${theme.id}: no keycap behind ABC", abc.background)
            assertEquals("${theme.id}: ABC's label is not the 123 key's", keys.functionLegend(theme.function), abc.currentTextColor)
        }
    }

    @Test
    fun `ABC's label follows the function legends' strength and backlight, as the 123 key's`() {
        applyScreen(Device.PHONE, Look.DARK)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val theme = Themes.GRAPHITE
        val lighting = listOf(
            "a faint function legend" to LightingStyle(functionLegendPct = FAINT_LEGEND_PCT),
            "a dimmed backlight" to LightingStyle(backlightPct = DIM_BACKLIGHT_PCT),
        )
        for ((name, light) in lighting) {
            val keys = KeyboardStyle(theme = theme, lighting = light)
            val abc = abcOf(ClipboardPanelView(context).also { it.applyTheme(theme, keys) })
            val asThe123 = keys.functionLegend(theme.function)
            assertNotEquals("$name leaves the function legend as it was", theme.function.legend, asThe123)
            assertEquals("with $name ABC's label is not the 123 key's", asThe123, abc.currentTextColor)
        }
    }

    private fun checkPanels(look: Look) {
        applyScreen(Device.PHONE, look)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val panels: List<Pair<String, (KeyboardTheme) -> View>> = listOf(
            "clipboard" to { t -> ClipboardPanelView(context).also { it.applyTheme(t, KeyboardStyle(theme = t)) } },
            "emoji" to { t -> EmojiPanelView(context, EmojiPrefs(context)).also { it.applyTheme(t, KeyboardStyle(theme = t)) } },
            "edit" to { t -> EditPanelView(context).also { it.applyTheme(t, KeyboardStyle(theme = t)) } },
            "tools" to { t -> ToolsPanelView(context).also { it.applyTheme(t, KeyboardStyle(theme = t)) } },
            "style" to { t -> StylePanelView(context).also { it.applyTheme(t, KeyboardStyle(theme = t)) } },
            "translate" to { t -> TranslatePanelView(context).also { it.applyTheme(t, KeyboardStyle(theme = t)) } },
            "picture art" to { t -> PictureArtPanelView(context).also { it.applyTheme(t, KeyboardStyle(theme = t)) } },
        )
        for ((name, build) in panels) {
            val panel = build(Themes.GRAPHITE)
            val width = (context.resources.displayMetrics.density * PHONE_WIDTH_DP).toInt()
            val height = (context.resources.displayMetrics.density * PANEL_DP).toInt()
            panel.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            panel.layout(0, 0, width, height)
            val abc = abcOf(panel)
            assertTrue("$name: ABC is not the shared AbcButton but ${abc.javaClass.simpleName}", abc is AbcButton)
            assertEquals("$name (${look.id}): ABC is on ${abc.lineCount} lines", 1, abc.lineCount)
            val layout = abc.layout
            val roomW = abc.width - abc.totalPaddingLeft - abc.totalPaddingRight
            val roomH = abc.height - abc.totalPaddingTop - abc.totalPaddingBottom
            assertTrue("$name (${look.id}): ABC needs ${layout.getLineMax(0)}px, has $roomW", layout.getLineMax(0) <= roomW + 1)
            assertTrue("$name (${look.id}): ABC needs ${layout.height}px tall, has $roomH", layout.height <= roomH + 1)
        }
    }

    @Test
    fun `on a picture theme ABC is the function keys' glass, see-through also while pressed`() {
        applyScreen(Device.PHONE, Look.LIGHT)
        val theme = BackdropKeys.forBackdrop(Backdrop.SUNSET)
        assertTrue("a picture theme's function keys are glass", theme.function.glass)
        val abc = laidOutAbc(theme)
        assertTrue("ABC is not drawn by the keyboard's keycap", (abc.background as InsetDrawable).drawable is KeycapDrawable)
        assertEquals(KeyboardStyle(theme = theme).functionLegend(theme.function), abc.currentTextColor)
        // Glass lets what is behind it through: the face differs over two backgrounds, at rest and pressed.
        val restOverBlack = faceOf(abc, Color.BLACK)
        assertNotEquals("ABC's face at rest is solid, not the keys' glass", restOverBlack, faceOf(abc, Color.WHITE))
        press(abc, true)
        val pressedOverBlack = faceOf(abc, Color.BLACK)
        assertNotEquals("pressed, ABC's face turns solid", pressedOverBlack, faceOf(abc, Color.WHITE))
        // As on the keys: a press darkens the same face, and letting go brings it back.
        assertTrue("a press does not darken ABC", luminance(pressedOverBlack) < luminance(restOverBlack))
        press(abc, false)
        assertEquals("ABC does not come back after a press", restOverBlack, faceOf(abc, Color.BLACK))
    }

    @Test
    fun `with AMOLED ABC takes the darker function keys and darkens when pressed`() {
        applyScreen(Device.PHONE, Look.DARK)
        val theme = ThemeModes.amoled(Themes.GRAPHITE)
        assertNotEquals("AMOLED leaves Graphite's function keys as they were", Themes.GRAPHITE.function.top, theme.function.top)
        val abc = laidOutAbc(theme)
        assertEquals(KeyboardStyle(theme = theme).functionLegend(theme.function), abc.currentTextColor)
        val rest = faceOf(abc, Color.BLACK)
        assertEquals("ABC's face is not the AMOLED function key's top", theme.function.top or OPAQUE, rest or OPAQUE)
        press(abc, true)
        assertTrue("a press does not darken ABC", luminance(faceOf(abc, Color.BLACK)) < luminance(rest))
    }

    @Test
    fun `ABC takes the key shape the keys are drawn with, not the default one`() {
        applyScreen(Device.PHONE, Look.DARK)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val density = context.resources.displayMetrics.density
        val plain = KeyboardStyle(theme = Themes.GRAPHITE)
        val picked = listOf(
            "typewriter" to plain.withShape(KeyShape.TYPEWRITER),
            "mechanical SA" to plain.withShape(KeyShape.SA).copy(mechanical = true),
        )
        for ((name, keys) in picked) {
            val panel = ClipboardPanelView(context).also { it.applyTheme(keys.theme, keys) }
            val abc = abcOf(panel) as AbcButton
            val cap = abc.cap
            assertNotNull("$name: no keycap behind ABC", cap)
            val drawn = pixelsOf(cap!!)
            val asTheKeys = keys.keycap(keys.theme.function, density).also { it.wearSeed = cap.wearSeed }
            assertTrue("$name: ABC is not drawn as the keys' keycap", drawn.contentEquals(pixelsOf(asTheKeys)))
            val asDefault = plain.keycap(plain.theme.function, density).also { it.wearSeed = cap.wearSeed }
            assertFalse("$name: ABC is drawn in the default shape", drawn.contentEquals(pixelsOf(asDefault)))
        }
        val rimmed = (abcOf(ClipboardPanelView(context).also { it.applyTheme(Themes.GRAPHITE, picked[0].second) }) as AbcButton).cap!!
        rimmed.setBounds(0, 0, CAP_W_PX, CAP_H_PX)
        assertNotNull("a typewriter ABC has no rim", rimmed.restingRim())
    }

    @Test
    fun `the keyboard gives its panels' ABC the key shape picked in the settings`() {
        applyScreen(Device.PHONE, Look.LIGHT)
        val context = ApplicationProvider.getApplicationContext<Context>()
        StylePrefs.save(context, KeyboardStyle().withShape(KeyShape.SA).copy(mechanical = true))
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            keyboard.openClipboard(listOf("a clip"))
            // The style the keys are drawn with (the saved one, in the theme the system's mode picks).
            val keys = (LlmKeyboardService::class.java.getDeclaredField("dyn").apply { isAccessible = true }
                .get(keyboard.service) as DynamicKeyboardView).style
            assertTrue("the keys are not in the saved shape", keys.shape == KeyShape.SA && keys.mechanical)
            val abc = abcOf(keyboard.keysContainer) as AbcButton
            val cap = abc.cap
            assertNotNull("no keycap behind the clipboard's ABC", cap)
            val asTheKeys = keys.keycap(keys.theme.function, context.resources.displayMetrics.density)
                .also { it.wearSeed = cap!!.wearSeed }
            assertTrue("the clipboard's ABC is not in the keys' shape", pixelsOf(cap!!).contentEquals(pixelsOf(asTheKeys)))
            assertEquals("the clipboard's ABC label is not the 123 key's", keys.functionLegend(keys.theme.function), abc.currentTextColor)
        }
    }

    /** [cap] drawn at rest in a [CAP_W_PX] x [CAP_H_PX] box. */
    private fun pixelsOf(cap: KeycapDrawable): IntArray {
        cap.setBounds(0, 0, CAP_W_PX, CAP_H_PX)
        val bitmap = Bitmap.createBitmap(CAP_W_PX, CAP_H_PX, Bitmap.Config.ARGB_8888)
        cap.draw(Canvas(bitmap))
        return IntArray(CAP_W_PX * CAP_H_PX).also { bitmap.getPixels(it, 0, CAP_W_PX, 0, 0, CAP_W_PX, CAP_H_PX) }
    }

    @Test
    fun `ABC's label sinks with the face while pressed, as on the keys`() {
        applyScreen(Device.PHONE, Look.DARK)
        val keys = KeyboardStyle(theme = Themes.GRAPHITE).withShape(KeyShape.SA).copy(mechanical = true)
        val abc = laidOutAbc(keys.theme, keys)
        faceOf(abc, Color.BLACK) // drawn once: the cap gets its bounds
        assertEquals("ABC's label is off its resting face while up", 0f, abc.labelTravel, TRAVEL_SLACK_PX)
        press(abc, true)
        val sunk = abc.labelTravel
        assertTrue("ABC's label stays up while the key is down (moved $sunk px)", sunk > TRAVEL_SLACK_PX)
        press(abc, false)
        assertEquals("ABC's label does not come back up after a press", 0f, abc.labelTravel, TRAVEL_SLACK_PX)
    }

    @Test
    fun `on a typewriter skin ABC is a plate as 123 is, its label close to the plate's sides`() {
        applyScreen(Device.PHONE, Look.DARK)
        val keys = KeyboardStyle().withSkin(Skins522.WALNUT)
        val abc = laidOutAbc(keys.theme, keys)
        val density = abc.resources.displayMetrics.density
        // The padding is the bar's inset (4dp) and the label's room (8dp) on top of the face's inset in the cap.
        val faceLeft = abc.paddingLeft - 12 * density
        val capH = abc.height - 10 * density
        assertTrue("ABC's face starts $faceLeft px in on a $capH px tall cap: a round cap, not a plate", faceLeft < capH / 4)
    }

    @Test
    fun `under a skin's shade that follows the label, ABC tells the keycap inside its insets where its letters are`() {
        applyScreen(Device.PHONE, Look.DARK)
        val keys = KeyboardStyle().withSkin(Skins.byId(SHADED_SKIN)!!).shown(systemNight = true)
        val abc = laidOutAbc(keys.theme, keys)
        val cap = abc.cap!!
        assertTrue("$SHADED_SKIN's function keys no longer follow their label: pick a skin whose do", cap.followsLegend)
        assertTrue("ABC's keycap is not inside an inset", abc.background is InsetDrawable)
        val ink = cap.legendInk()!!
        assertFalse("ABC does not tell its keycap where its label is (#598)", ink.isEmpty)
        val letters = Rect().also { abc.paint.getTextBounds(abc.text.toString(), 0, abc.text.length, it) }
        assertEquals("the label's box is not as wide as its letters", letters.width().toFloat(), ink.width(), INK_SLACK_PX)
        // The line is centred on the keycap by its advance; its letters sit as far off that as their side bearings.
        val lettersOffMiddle = (letters.left + letters.right) / 2f - abc.paint.measureText(abc.text.toString()) / 2f
        assertEquals("the label's box is not across the keycap's middle", lettersOffMiddle, ink.centerX(), INK_SLACK_PX)
        faceOf(abc, Color.BLACK) // drawn once: the keycap gets its bounds, inside the insets
        val halfH = cap.bounds.height() / 2f
        assertTrue("the label's box $ink is off the keycap (half its height $halfH px)", ink.top > -halfH && ink.bottom < halfH)
    }

    @Test
    fun `under a New Year ornament skin ABC is a pill with its light inside, not a circle (#680)`() {
        applyScreen(Device.PHONE, Look.DARK)
        val ornaments = Skins.ALL.filter { it.outline == KeyOutline.BAUBLE }
        assertEquals("the New Year ornament skins are not three", 3, ornaments.size)
        for (skin in ornaments) {
            val keys = KeyboardStyle().withSkin(skin).shown(systemNight = true)
            val abc = laidOutAbc(keys.theme, keys)
            assertFalse("${skin.id}: a New Year picture takes the place of ABC's label", abc.cap!!.showsPicture)
            val bitmap = Bitmap.createBitmap(abc.width, abc.height, Bitmap.Config.ARGB_8888)
            abc.background!!.apply { setBounds(0, 0, abc.width, abc.height) }.draw(Canvas(bitmap))
            val across = solidRun(bitmap, horizontal = true)
            val down = solidRun(bitmap, horizontal = false)
            assertTrue(
                "${skin.id}: ABC's keycap is ${across.size()} px across and ${down.size()} px tall: a circle, not a pill",
                across.size() > down.size() * PILL_MIN_ASPECT,
            )
            val drawn = drawnBox(bitmap)
            assertTrue(
                "${skin.id}: ABC's keycap draws from x=${drawn.left} to ${drawn.right}, out of its face ($across)",
                drawn.left >= across.first - EDGE_SLACK_PX && drawn.right <= across.last + EDGE_SLACK_PX,
            )
        }
    }

    /** The solid pixels across the middle of [bitmap] ([horizontal]) or down it, first to last. */
    private fun solidRun(bitmap: Bitmap, horizontal: Boolean): IntRange {
        val n = if (horizontal) bitmap.width else bitmap.height
        val solid = (0 until n).filter { i ->
            val c = if (horizontal) bitmap.getPixel(i, bitmap.height / 2) else bitmap.getPixel(bitmap.width / 2, i)
            Color.alpha(c) >= SOLID_ALPHA
        }
        return if (solid.isEmpty()) IntRange.EMPTY else solid.first()..solid.last()
    }

    /** The box of every pixel of [bitmap] that shows, light or face. */
    private fun drawnBox(bitmap: Bitmap): Rect {
        val box = Rect(bitmap.width, bitmap.height, -1, -1)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            if (Color.alpha(bitmap.getPixel(x, y)) < SHOWS_ALPHA) continue
            box.left = minOf(box.left, x)
            box.top = minOf(box.top, y)
            box.right = maxOf(box.right, x)
            box.bottom = maxOf(box.bottom, y)
        }
        return box
    }

    private fun IntRange.size() = if (isEmpty()) 0 else last - first + 1

    /** ABC alone in [theme] with the keycaps of [keys], laid out as in a panel's bar. */
    private fun laidOutAbc(theme: KeyboardTheme, keys: KeyboardStyle = KeyboardStyle(theme = theme)): AbcButton {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val abc = AbcButton(context) {}.also { it.applyTheme(theme, keys) }
        val bar = (context.resources.displayMetrics.density * BAR_DP).toInt()
        abc.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(bar, MeasureSpec.EXACTLY))
        abc.layout(0, 0, abc.measuredWidth, bar)
        return abc
    }

    private fun press(abc: AbcButton, down: Boolean) {
        abc.isPressed = down
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PRESS_SETTLE_MS)) // the keycap's press runs as an animation
    }

    /**
     * The color of ABC's face over [behind], beside its label: left of the label's padding, at the
     * label's middle.
     */
    private fun faceOf(abc: AbcButton, behind: Int): Int {
        val bitmap = Bitmap.createBitmap(abc.width, abc.height, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply { drawColor(behind); abc.draw(this) }
        val x = abc.paddingLeft / 2 + abc.paddingLeft / 4
        val y = (abc.paddingTop + abc.height - abc.paddingBottom) / 2
        return bitmap.getPixel(x, y)
    }

    private fun luminance(c: Int) = ColorUtils.calculateLuminance(c)

    /** ABC in [root], found by its id: its label and description differ by language. */
    private fun abcOf(root: View): TextView = root.findViewById(R.id.abc)

    private companion object {
        /** [Device.PHONE]'s width. */
        const val PHONE_WIDTH_DP = 411
        /** A panel's height on a phone: the keys' height. */
        const val PANEL_DP = 260
        /** The panels' bottom bar. */
        const val BAR_DP = 44
        /** Longer than a keycap's press and release animations. */
        const val PRESS_SETTLE_MS = 500L
        const val OPAQUE = 0xFF000000.toInt()
        /** A keycap about ABC's size on a phone. */
        const val CAP_W_PX = 240
        const val CAP_H_PX = 100
        /** A function legend's strength below 100%, and a backlight below neutral. */
        const val FAINT_LEGEND_PCT = 40
        const val DIM_BACKLIGHT_PCT = 20
        /** Rounding in the face's place, in px. */
        const val TRAVEL_SLACK_PX = 0.5f
        /** A skin with a shade under its keys' labels that follows them (#598). */
        const val SHADED_SKIN = "red_brick"
        /** Rounding in the label's box, in px. */
        const val INK_SLACK_PX = 1.5f
        /** A circle's face is as wide as tall; ABC's pill, at its least width, is wider than this by far. */
        const val PILL_MIN_ASPECT = 1.2f
        /** A face's pixel, and a pixel that shows at all (a faint shadow does not count). */
        const val SOLID_ALPHA = 200
        const val SHOWS_ALPHA = 96
        /** Antialiasing at the face's edge, in px. */
        const val EDGE_SLACK_PX = 2
    }
}
