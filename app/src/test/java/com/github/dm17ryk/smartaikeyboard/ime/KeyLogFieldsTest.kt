package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.KeyEvent
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun `while the user has Never suggest words every letter and digit key is hidden, nothing else (#45)`() {
        val list = BlockedWords.of(listOf("damn"))
        listOf("d", "x", "Я", "ש", "7").forEach { assertTrue(it, LlmKeyboardService.hidesKey(KeyEvent(text = it), list)) }
        listOf(",", "-", "'").forEach { assertFalse(it, LlmKeyboardService.hidesKey(KeyEvent(text = it), list)) }
        assertFalse(LlmKeyboardService.hidesKey(KeyEvent(special = SpecialKey.SPACE), list))
        assertFalse("no list, no change", LlmKeyboardService.hidesKey(KeyEvent(text = "d"), BlockedWords.EMPTY))
    }

    @Test
    fun `a hidden key is a star, without its row (#45)`() {
        val letter = KeyEvent(text = "d", touch = Touch(0.5f, -0.25f), holdMs = 80)
        assertEquals(
            listOf("k" to LlmKeyboardService.HIDDEN_KEY, "kc" to "letter", "mode" to "ALPHA", "dx" to 0.5, "dy" to -0.25, "hold" to 80L),
            LlmKeyboardService.keyLogFields(letter, "ALPHA", row = "middle", hidden = true),
        )
        assertEquals(
            listOf("k" to LlmKeyboardService.HIDDEN_KEY, "kc" to "digit", "mode" to "NUM"),
            LlmKeyboardService.keyLogFields(KeyEvent(text = "7"), "NUM", row = null, hidden = true),
        )
    }

    @Test
    fun `the large layout marker survives hiding a key without revealing its letter or row`() {
        val letter = KeyEvent(text = "ש")
        val fields = LlmKeyboardService.keyLogFields(letter, "ALPHA", row = "middle", hidden = true, large = true)
        assertEquals(mapOf("k" to "*", "kc" to "letter", "mode" to "ALPHA", "large" to true), fields.toMap())
    }

    @Test
    fun `stretched rows mark both hidden letters and the space bar`() {
        val hidden = LlmKeyboardService.keyLogFields(KeyEvent(text = "q"), "ALPHA", row = "top", hidden = true, stretched = true)
        assertEquals(mapOf("k" to "*", "kc" to "letter", "mode" to "ALPHA", "stretched" to true), hidden.toMap())
        val space = LlmKeyboardService.keyLogFields(KeyEvent(special = SpecialKey.SPACE), "ALPHA", row = null, stretched = true)
        assertEquals(mapOf("k" to "SPACE", "mode" to "ALPHA", "stretched" to true), space.toMap())
    }

    @Test
    fun `a space without a touch logs the key alone`() {
        assertEquals(
            listOf("k" to "SPACE", "mode" to "ALPHA"),
            LlmKeyboardService.keyLogFields(KeyEvent(special = SpecialKey.SPACE), "ALPHA", row = null),
        )
    }
}
