package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.RelayShown
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.store.MainProcess
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The room for the navigation bar under the keys on each side of Android 8.0 (#1253). Android 7 ends the
 * content of a keyboard's window above the bar, and still tells the views inside of the bar's inset.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w320dp-h533dp-port-hdpi")
class NavBarRoomTest {

    @get:Rule
    val relay = RelayShown()

    /** Before Android 9 the process's name is read from the system: here it is the test's own. */
    @Before
    fun inTheAppsProcess() {
        MainProcess.nameForTest = ApplicationProvider.getApplicationContext<Context>().packageName
    }

    @After
    fun realProcessAgain() {
        MainProcess.nameForTest = null
    }

    /** The keys' and the one-handed strip's room in a window whose content the system ends [margin] px above its bottom. */
    private fun rooms(margin: Int, nav: Int): Pair<Int, Int> {
        StylePrefs.save(ApplicationProvider.getApplicationContext(), KeyboardStyle(entrance = false))
        return KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start(language = "en", oneHanded = OneHandedMode.RIGHT)
            val keys = keyboard.keysContainer
            val without = keys.paddingBottom
            // The window's root and its content as the system builds them, not attached: in a test's own window
            // there is no bar, and its insets would be cut to that.
            (keyboard.input.parent as ViewGroup).removeView(keyboard.input)
            val content = FrameLayout(keyboard.window).apply { id = android.R.id.content; addView(keyboard.input) }
            FrameLayout(keyboard.window).addView(
                content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = margin },
            )
            @Suppress("DEPRECATION")
            val insets = WindowInsetsCompat.Builder().setSystemWindowInsets(Insets.of(0, 0, 0, nav)).build()
            val strip = descendants(keyboard.input).filterIsInstance<OneHandedStrip>().first()
            // To each by itself: insets built on an old Android count as used up, and no view passes them on.
            listOf(keys, strip).forEach { ViewCompat.dispatchApplyWindowInsets(it, insets) }
            idle()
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
    @Config(sdk = [26])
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
