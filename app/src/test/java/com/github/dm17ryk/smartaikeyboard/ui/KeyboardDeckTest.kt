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
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckTextures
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
        // A deck with a pattern: a flat one is drawn as a color, with no image to render.
        val skin = Skins.ALL.first { s -> s.deck?.let { !DeckTextures.isFlat(it) } == true }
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
                val deck = keyboard.keysContainer.background
                // A size no deck was rendered for: a draw must render it now, as the keyboard draws it.
                deck.setBounds(0, 0, DECK_W, DECK_H)
                val before = DeckDrawable.renders
                deck.draw(Canvas(Bitmap.createBitmap(DECK_W, DECK_H, Bitmap.Config.ARGB_8888)))
                assertEquals("a render was left to the background", 0, queued.size)
                assertEquals("the deck was not rendered on the drawing thread", before + 1, DeckDrawable.renders)
            }
        } finally {
            DeckDrawable.worker = worker
        }
    }

    private companion object {
        /** An odd size, so no deck image is kept for it already. */
        const val DECK_W = 1077
        const val DECK_H = 613
    }
}
