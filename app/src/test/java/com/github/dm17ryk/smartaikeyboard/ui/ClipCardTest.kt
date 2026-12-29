package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.ClipItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ClipCardTest {
    private val words = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun `a card shows the copy on one line`() {
        assertEquals("one two three", ClipCard.preview("  one\ntwo\t three  "))
    }

    @Test
    fun `a long preview never ends with half an emoji`() {
        val text = "a".repeat(ClipCard.PREVIEW_CHARS - 1) + "😀" + "tail"
        val shown = ClipCard.preview(text)
        assertEquals("a".repeat(ClipCard.PREVIEW_CHARS - 1), shown)
        assertFalse(shown.last().isHighSurrogate())
    }

    @Test
    fun `what a screen reader hears never holds the copied text`() {
        val secret = "hunter2 😀"
        assertEquals("Copied text, 9 characters. Double-tap to paste", ClipCard.describe(ClipItem(secret, 0), words))
        assertEquals("Pinned copied text, 1 character. Double-tap to paste", ClipCard.describe(ClipItem("x", 0, pinned = true), words))
        assertFalse(ClipCard.describe(ClipItem(secret, 0), words).contains("hunter2"))
    }
}
