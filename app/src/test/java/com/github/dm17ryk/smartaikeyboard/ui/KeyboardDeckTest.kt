package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * The keyboard draws a skin's deck whole from its first frame (#622 review): only the settings preview renders
 * a deck off the main thread with its colors standing in, and the keyboard cannot be told to.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardDeckTest {

    @Test
    fun `the keyboard renders its deck at once, never in the background`() {
        applyScreen(Device.PHONE, Look.DARK)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val skin = Skins.ALL.first { it.deck != null }
        StylePrefs.save(context, KeyboardStyle().withSkin(skin))
        val queued = ArrayList<Runnable>()
        val worker = DeckDrawable.worker
        DeckDrawable.worker = Executor { queued += it }
        try {
            KeyboardHarness(Look.DARK).use { keyboard ->
                keyboard.start("en")
                val keys = LlmKeyboardService::class.java.getDeclaredField("dyn").apply { isAccessible = true }
                    .get(keyboard.service) as DynamicKeyboardView
                assertFalse("the keyboard's decks are rendered in the background", keys.decksInBackground)
                val container = keyboard.keysContainer
                val deck = container.background
                Canvas(Bitmap.createBitmap(container.width.coerceAtLeast(1), container.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888))
                    .let { deck.draw(it) }
                assertEquals("a render was left to the background", 0, queued.size)
            }
        } finally {
            DeckDrawable.worker = worker
        }
    }
}
