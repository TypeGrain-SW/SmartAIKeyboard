package com.github.dm17ryk.smartaikeyboard.ime

import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.SpaceBarView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The space bar names the language being typed on every page of keys, also after a swipe on it (#1111). */
@RunWith(RobolectricTestRunner::class)
class SpaceBarLanguageTest {

    @Test
    fun `a swipe on the 123 page changes the name on the space bar`() = swipeOn { it.showDigits() }

    @Test
    fun `a swipe on the page of signs changes the name on the space bar`() = swipeOn { it.showSymbols() }

    /** Goes through every language on the page [open] shows; the letters of each name it the same. */
    private fun swipeOn(open: (KeyboardHarness) -> Unit) = KeyboardHarness(Look.LIGHT).use { keyboard ->
        keyboard.start("en")
        val english = spaceBarText(keyboard)
        repeat(LANGUAGES) { swipe ->
            open(keyboard)
            val before = spaceBarText(keyboard)
            keyboard.swipeToNextLanguage()
            val after = spaceBarText(keyboard)
            assertNotEquals("swipe ${swipe + 1} left the name", before, after)
            keyboard.showLetters()
            assertEquals("the letters after swipe ${swipe + 1}", spaceBarText(keyboard), after)
        }
        assertEquals("round to the first language", english, spaceBarText(keyboard))
    }

    /** All the text on the space bar: the arrows and the language's name. */
    private fun spaceBarText(keyboard: KeyboardHarness): String {
        val space = descendants(keyboard.keysContainer).filterIsInstance<SpaceBarView>().single()
        return descendants(space).filterIsInstance<TextView>().joinToString(" ") { it.text }
    }

    private companion object {
        /** English, Hebrew and Russian: the languages a new keyboard has on. */
        const val LANGUAGES = 3
    }
}