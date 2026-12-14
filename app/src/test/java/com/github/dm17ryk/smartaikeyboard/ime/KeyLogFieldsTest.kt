package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.KeyEvent
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.junit.Assert.assertEquals
import org.junit.Test

/** The debug log's `key` event ([LlmKeyboardService.keyLogFields]): where a press landed, offsets only. */
class KeyLogFieldsTest {

    @Test
    fun `a plain tap of the space bar logs where it landed and its hold, as a letter does (#304)`() {
        val space = KeyEvent(special = SpecialKey.SPACE, touch = Touch(0.5f, -0.25f), holdMs = 70)
        assertEquals(
            listOf("k" to "SPACE", "mode" to "ALPHA", "dx" to 0.5, "dy" to -0.25, "hold" to 70L),
            LlmKeyboardService.keyLogFields(space, "ALPHA", row = null),
        )
        val letter = KeyEvent(text = "q", touch = Touch(0.5f, -0.25f), holdMs = 80)
        assertEquals(
            listOf("k" to "q", "mode" to "ALPHA", "dx" to 0.5, "dy" to -0.25, "hold" to 80L, "row" to "top"),
            LlmKeyboardService.keyLogFields(letter, "ALPHA", row = "top"),
        )
    }

    @Test
    fun `a letter on the way to a Never suggest word is a star, without its row (#45)`() {
        val letter = KeyEvent(text = "d", touch = Touch(0.5f, -0.25f), holdMs = 80)
        assertEquals(
            listOf("k" to LlmKeyboardService.HIDDEN_KEY, "mode" to "ALPHA", "dx" to 0.5, "dy" to -0.25, "hold" to 80L),
            LlmKeyboardService.keyLogFields(letter, "ALPHA", row = "middle", hidden = true),
        )
    }

    @Test
    fun `a space without a touch logs the key alone`() {
        assertEquals(
            listOf("k" to "SPACE", "mode" to "ALPHA"),
            LlmKeyboardService.keyLogFields(KeyEvent(special = SpecialKey.SPACE), "ALPHA", row = null),
        )
    }
}
