package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.ClipItem
import com.github.dm17ryk.smartaikeyboard.ime.ClipPictureFixture
import com.github.dm17ryk.smartaikeyboard.ime.ClipStore
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.ui.ClipThumbnail
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClipPictureScreenshotTest {
    @get:Rule val relay = RelayShown()

    @After
    fun resetHistory() {
        ClipStore::class.java.getDeclaredField("book").apply { isAccessible = true }.set(null, null)
    }

    @Test fun english() = pictures(Look.LIGHT, "en", "See you at sunset!", "North trail")
    @Test fun russian() = pictures(Look.DARK, "ru", "Встретимся на закате!", "Северная тропа")

    private fun pictures(look: Look, language: String, message: String, place: String) {
        applyScreen(Device.PHONE, look)
        resetHistory()
        val app = ApplicationProvider.getApplicationContext<Context>()
        ClipPictureFixture.set(app)
        val name = "phone_${look.id}_$language"
        KeyboardHarness(look).use { keyboard ->
            keyboard.start(language)
            idleUntil("picture on strip") {
                descendants(keyboard.toolbar).filterIsInstance<ClipThumbnail>().any { it.drawable != null }
            }
            capture(keyboard.window, "keyboard/clip_image/$name")
            ClipStore.update(app) { cards ->
                val at = cards.single().at
                cards + ClipItem(message, at - 1000, pinned = true) + ClipItem(place, at - 2000)
            }
            keyboard.useTool(Tool.CLIPBOARD)
            idleUntil("picture and dimensions in Clipboard") {
                descendants(keyboard.keysContainer).filterIsInstance<TextView>().any { it.text == "960 × 640" }
            }
            capture(keyboard.window, "keyboard/clipboard_images/$name")
        }
    }
}
