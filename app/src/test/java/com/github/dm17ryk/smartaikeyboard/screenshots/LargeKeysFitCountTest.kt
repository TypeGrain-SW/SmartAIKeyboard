package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * A Large keys page (#387) is fitted once per build (#768), not once for each key laid out and again on each Shift
 * press: the fit measures every letter's places on its face, and ran about 33 times a page build and on every Shift,
 * on the main thread. Here with the owner's look (a skin, mechanical keys, glowing block letters, hints) in Russian.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeKeysFitCountTest {

    @Test
    fun aPageIsFittedOncePerBuildAndNeverForShift() {
        applyScreen(Device.PHONE, Look.DARK)
        RuntimeEnvironment.setQualifiers("+ru")
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            val board = DynamicKeyboardView(activity) { }
            val base = KeyboardStyle(entrance = false, showHints = true, lighting = LightingStyle(reflections = false))
            val skinned = Skins.byId(SKIN)?.let { base.withSkin(it) } ?: error("no skin $SKIN")
            val look = skinned.copy(mechanical = true, glowLegends = true, letterStyle = LetterStyle.BLOCK, font = LegendFont.MONO)
            board.style = look.withLargeKeys().shown(systemNight = true)
            // The page is laid out for the style: a Large keys page only with Large keys on.
            val spec = board.letterPage(KeyboardLoader.load(activity, LegendPage.RU.xml))
            board.apply {
                langLabel = "x"
                buildInto(keys, spec)
                pauseLights()
            }
            idle()
            assertEquals("fits of one page build", 1, board.largeFits)
            board.setAutoShift(true)
            idle()
            board.setAutoShift(false)
            idle()
            assertEquals("fits after Shift on and off", 1, board.largeFits)
            board.buildInto(keys, spec)
            idle()
            assertEquals("fits after a second build", 2, board.largeFits)
        }
        idle()
    }

    private companion object {
        /** The owner's skin (#768). */
        const val SKIN = "space_mission"
    }
}
