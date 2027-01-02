package com.github.dm17ryk.smartaikeyboard.screenshots

import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardWindow
import com.github.dm17ryk.smartaikeyboard.ui.OneHandedStrip
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The room for the navigation bar under the keys on each side of Android 8.0 (#1253). Before it the system ends the
 * content of a keyboard's window above the bar, and still tells the views inside of the bar's inset.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w320dp-h533dp-port-hdpi")
class NavBarRoomTest {

    @get:Rule
    val relay = RelayShown()

    /** The keys' and the one-handed strip's room in a window whose content the system ends [margin] px above its bottom. */
    private fun rooms(margin: Int, nav: Int): Pair<Int, Int> {
        StylePrefs.save(ApplicationProvider.getApplicationContext(), KeyboardStyle(entrance = false))
        return KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start(language = "en", oneHanded = OneHandedMode.RIGHT)
            val keys = keyboard.keysContainer
            val without = keys.paddingBottom
            val content = keyboard.window.findViewById<View>(android.R.id.content)
            (content.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin = margin
            @Suppress("DEPRECATION")
            val insets = WindowInsetsCompat.Builder().setSystemWindowInsets(Insets.of(0, 0, 0, nav)).build()
            ViewCompat.dispatchApplyWindowInsets(keyboard.input, insets)
            idle()
            val strip = descendants(keyboard.input).filterIsInstance<OneHandedStrip>().first()
            (keys.paddingBottom - without) to strip.paddingBottom
        }
    }

    @Test
    @Config(sdk = [24, 25])
    fun theRoomTheSystemKeepsIsNotAddedOnceMore() = assertEquals(0 to 0, rooms(margin = BAR, nav = BAR))

    @Test
    @Config(sdk = [24])
    fun aBarTheSystemKeepsNoRoomForStillGetsIt() = assertEquals(BAR to BAR, rooms(margin = 0, nav = BAR))

    @Test
    @Config(sdk = [26, 29])
    fun fromAndroid8TheKeysKeepTheRoomThemselves() = assertEquals(BAR to BAR, rooms(margin = 0, nav = BAR))

    /** The photo's frame in the settings has the shape of the area behind the keys. */
    private fun photoRoom(): Int {
        val style = KeyboardStyle()
        val window = KeyboardWindow.area(ApplicationProvider.getApplicationContext()).copy(navBottomPx = BAR)
        return KeyboardSize.backdropHeightPx(style, 1.5f, window, BAR) -
            KeyboardSize.backdropHeightPx(style, 1.5f, window.copy(navBottomPx = 0), 0)
    }

    @Test
    @Config(sdk = [25])
    fun thePhotosFrameHasNoRoomForTheBarBeforeAndroid8() = assertEquals(0, photoRoom())

    @Test
    @Config(sdk = [26])
    fun thePhotosFrameHasItFromAndroid8() = assertEquals(BAR, photoRoom())

    private companion object {
        /** 48 dp at 240 dpi. */
        const val BAR = 72
    }
}
