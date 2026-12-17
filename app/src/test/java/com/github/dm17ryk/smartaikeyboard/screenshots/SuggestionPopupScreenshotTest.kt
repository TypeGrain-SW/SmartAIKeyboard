package com.github.dm17ryk.smartaikeyboard.screenshots

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView.Item
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SuggestionPopupScreenshotTest {
    @get:Rule
    val relay = RelayShown()

    @Test
    fun russian() = draw("ru", Look.DARK, "ru_dark", "предсказываеш", "предсказываешь", "предсказывают", "предсказывает")

    @Test
    fun hebrew() = draw("he", Look.RTL, "he_light", "ההסתברוית", "ההסתברויות", "ההסתברות", "ההסתברותית")

    @Test
    fun skin() = draw("en", Look.DARK, "en_space_mission", "internationaly", "internationally", "international", "internationalization")

    private fun draw(language: String, look: Look, name: String, typed: String, auto: String, other: String, extra: String) {
        applyScreen(Device.PHONE, look)
        if (language == "en") {
            val style = KeyboardStyle().withSkin(Skins.byId("space_mission")!!)
            StylePrefs.save(ApplicationProvider.getApplicationContext(), style)
        }
        KeyboardHarness(look).use { keyboard ->
            keyboard.start(language)
            keyboard.toolbar.setTyping(true)
            val strip = keyboard.strip as SuggestionStripView
            val left = Item(typed, label = "«$typed»")
            val middle = Item(auto, highlighted = true)
            val right = Item(other)
            strip.show(listOf(left, middle, right), listOf(middle, left, right, Item(extra)))
            idle()
            assertTrue(strip.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
            idle()
            keyboard.capturePopup(strip, "keyboard/suggestions/$name")
        }
    }
}

internal fun KeyboardHarness.capturePopup(button: android.view.View, name: String) {
    // PopupWindow is a separate window. Draw both real views at their on-screen positions.
    val popup = shadowOf(window.application).latestPopupWindow!!.contentView
    val decor = window.window.decorView
    val origin = IntArray(2).also { decor.getLocationOnScreen(it) }
    val loc = IntArray(2).also { popup.getLocationOnScreen(it) }
    val anchor = IntArray(2).also { button.getLocationOnScreen(it) }
    assertTrue("popup above anchor", loc[1] + popup.height <= anchor[1])
    val screen = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(screen)
    decor.draw(canvas)
    canvas.translate((loc[0] - origin[0]).toFloat(), (loc[1] - origin[1]).toFloat())
    popup.draw(canvas)
    screen.captureRoboImage("$name.png", screenshotOptions)
}
