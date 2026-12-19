package com.github.dm17ryk.smartaikeyboard.screenshots

import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView.Item
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * The strip's middle slot with the re-check offer (#495): `earlier -> fix` for the word before the last
 * one, as [com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService] shows it. The outer slots are empty.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecheckOfferScreenshotTest {
    @get:Rule
    val relay = RelayShown()

    @Test
    fun english() = draw("en", Look.LIGHT, "en_light", "th", "the")

    @Test
    fun russian() = draw("ru", Look.DARK, "ru_dark", "мнн", "мне")

    @Test
    fun hebrew() = draw("he", Look.RTL, "he_light", "הי", "היא")

    private fun draw(language: String, look: Look, name: String, earlier: String, fix: String) {
        applyScreen(Device.PHONE, look)
        KeyboardHarness(look).use { keyboard ->
            keyboard.start(language)
            keyboard.toolbar.setTyping(true)
            val strip = keyboard.strip as SuggestionStripView
            val empty = Item("", "")
            val offer = Item(fix, label = "$earlier → $fix", fixes = earlier)
            strip.show(listOf(empty, offer, empty))
            idle()
            assertEquals(fix, offer.text)
            capture(keyboard.window, "keyboard/recheck_offer/$name")
        }
    }
}
