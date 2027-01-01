package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.core.view.WindowCompat
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.PicturedGround
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeMode
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/** The navigation bar's icons follow the color drawn under them, not the phone's mode (#1084). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavBarIconsTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    // ------------------------------------------------------------------ the choice itself

    @Test
    fun `dark icons on light grounds, white ones on dark grounds`() {
        for (light in listOf(0xFFFFFFFF, 0xFFE8E6E1, 0xFFFFD54F, 0xFFA5D6A7)) assertTrue(NavBarIcons.darkIconsOn(light.toInt()))
        for (dark in listOf(0xFF000000, 0xFF222222, 0xFF1F5C40, 0xFFB3261E)) assertFalse(NavBarIcons.darkIconsOn(dark.toInt()))
    }

    @Test
    fun `a bar the system paints covers the skin, a transparent one shows it`() {
        val paper = 0xFFEEEEEE.toInt()
        assertEquals(paper, NavBarIcons.underIcons(0, paper))
        assertEquals(0xFF222222.toInt(), NavBarIcons.underIcons(0xFF222222.toInt(), paper))
    }

    @Test
    fun `only the lower edge of a picture counts`() {
        val picture = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        picture.eraseColor(BLACK)
        for (y in 90 until 100) for (x in 0 until 100) picture.setPixel(x, y, WHITE)
        assertEquals(WHITE, NavBarIcons.lowerEdge(picture, 0.1f))
        assertFalse(NavBarIcons.darkIconsOn(NavBarIcons.lowerEdge(picture, 1f)))
        // No bar under the keys: still one row, never none.
        assertEquals(WHITE, NavBarIcons.lowerEdge(picture, 0f))
    }

    @Test
    fun `an icon beside the keys stands on the deck, not on the picture`() {
        val same = NavBarIcons.grounds(0, 1000, 1000, WHITE, BLACK)
        assertEquals(listOf(WHITE, WHITE, WHITE), same)
        // A wide screen, the keys in its middle: both end icons are beside them.
        val centred = NavBarIcons.grounds(250, 750, 1000, WHITE, BLACK)
        assertEquals(listOf(BLACK, WHITE, BLACK), centred)
        assertFalse(NavBarIcons.darkIconsOn(centred))
        // One-handed: the strip is on the left, the rest on the picture.
        val oneHanded = NavBarIcons.grounds(200, 1000, 1000, WHITE, BLACK)
        assertEquals(listOf(BLACK, WHITE, WHITE), oneHanded)
        assertTrue(NavBarIcons.darkIconsOn(oneHanded))
    }

    // ------------------------------------------------------------------ on the keyboard

    @Test
    fun `a light skin at night gets dark icons`() {
        keyboard(Look.DARK, light) { assertTrue(darkIcons(it)) }
    }

    @Test
    fun `a dark skin by day gets white icons`() {
        keyboard(Look.LIGHT, dark) { assertFalse(darkIcons(it)) }
    }

    @Test
    fun `no veil of the system's lies over the skin behind the bar`() {
        keyboard(Look.DARK, light) { assertFalse(requireNotNull(it.service.window?.window).isNavigationBarContrastEnforced) }
    }

    @Test
    fun `a background picture decides, not the phone's mode`() {
        keyboard(Look.DARK, backdrop(Backdrop.MARBLE)) { k -> awaitPicture(k); assertTrue(darkIcons(k)) }
        keyboard(Look.LIGHT, backdrop(Backdrop.STARRY_NIGHT)) { k -> awaitPicture(k); assertFalse(darkIcons(k)) }
    }

    @Test
    fun `on a wide screen the deck beside the keys decides, not the picture under them`() {
        // One-handed: with both hands a tablet's keys reach under the icons (#1124), see the next test.
        keyboard(Look.LIGHT, backdrop(Backdrop.MARBLE), Device.TABLET10_LAND, OneHandedMode.RIGHT) { k ->
            awaitPicture(k)
            assertTrue("the keys fill the screen", k.keysContainer.width < k.input.rootView.width * 0.7f)
            assertFalse(darkIcons(k))
        }
    }

    /** The keys take 85% of a tablet turned sideways (#1124): all the icons stand on the picture. */
    @Test
    fun `under a sideways tablet's wide keys the picture decides`() {
        keyboard(Look.LIGHT, backdrop(Backdrop.MARBLE), Device.TABLET10_LAND) { k ->
            awaitPicture(k)
            assertTrue("the keys leave room for the icons beside them", k.keysContainer.width > k.input.rootView.width * 0.7f)
            assertTrue(darkIcons(k))
        }
    }

    @Test
    fun `a case leaves the skin's color under the icons`() {
        keyboard(Look.DARK, light.copy(case = KeyboardCase.WOOD)) { assertTrue(darkIcons(it)) }
        keyboard(Look.LIGHT, dark.copy(case = KeyboardCase.WOOD)) { assertFalse(darkIcons(it)) }
    }

    @Test
    fun `the icons follow a skin changed while the keyboard is open, under a panel too`() {
        keyboard(Look.DARK, light) { k ->
            assertTrue(darkIcons(k))
            StylePrefs.save(context, dark)
            k.restartField()
            idle()
            assertFalse(darkIcons(k))
            StylePrefs.save(context, light)
            k.restartField()
            k.openEmoji()
            idle()
            assertTrue(darkIcons(k))
        }
    }

    private val light = style(Themes.PAPER, ThemeMode.LIGHT)
    private val dark = style(Themes.GRAPHITE, ThemeMode.DARK)

    private fun style(theme: KeyboardTheme, mode: ThemeMode) = KeyboardStyle(theme = theme, themeMode = mode)

    /** The picture with the theme of the other kind: the picture alone may decide. */
    private fun backdrop(b: Backdrop) = (if (b == Backdrop.MARBLE) dark else light).copy(backdrop = b)

    private fun keyboard(
        look: Look, style: KeyboardStyle, device: Device = Device.PHONE, mode: OneHandedMode = OneHandedMode.OFF, test: (KeyboardHarness) -> Unit,
    ) {
        applyScreen(device, look)
        StylePrefs.save(context, style)
        KeyboardHarness(look).use { k ->
            k.start("en", mode)
            idle()
            test(k)
        }
    }

    private fun darkIcons(k: KeyboardHarness): Boolean {
        val window = requireNotNull(k.service.window?.window)
        return WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars
    }

    /** Long enough for a frame: the test's clock stands still otherwise, and nothing would be drawn again. */
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))

    /**
     * The picture is drawn on a worker thread and handed over on the main one. The test's window never draws by
     * itself, and a view that was not drawn asks for no new frame: each round draws it as a phone would.
     */
    private fun awaitPicture(k: KeyboardHarness) {
        val decor = k.window.window.decorView
        val screen = Canvas(Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888))
        repeat(PICTURE_TRIES) {
            decor.draw(screen)
            k.keysContainer.invalidate()
            idle()
            if ((k.keysContainer.background as PicturedGround).picture != null) {
                decor.draw(screen)
                k.keysContainer.invalidate()
                idle()
                return
            }
            Thread.sleep(PICTURE_STEP_MS)
        }
        error("the background picture never came")
    }
    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val BLACK = 0xFF000000.toInt()
        const val FRAME_MS = 50L
        const val PICTURE_TRIES = 30
        const val PICTURE_STEP_MS = 100L
    }
}
