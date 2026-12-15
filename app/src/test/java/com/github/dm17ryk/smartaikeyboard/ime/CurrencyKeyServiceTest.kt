package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The keyboard's 123 page shows the currency key's sign (#41): with Automatic, the one the language being
 * typed picks; with one sign kept, that one in every language. The other signs stay on its long press.
 */
@RunWith(RobolectricTestRunner::class)
class CurrencyKeyServiceTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    /** The signs among the 123 page's key labels, as drawn for [language]. */
    private fun signsOnDigits(language: String): List<String> = KeyboardHarness(Look.LIGHT).use { keyboard ->
        keyboard.start(language)
        keyboard.showDigits()
        signs(keyboard)
    }

    @Test
    fun `automatic shows each language's own sign`() {
        assertEquals(listOf("$"), signsOnDigits("en"))
        assertEquals(listOf("₽"), signsOnDigits("ru"))
        assertEquals(listOf("₪"), signsOnDigits("he"))
    }

    @Test
    fun `a sign kept shows in every language`() {
        TypingPrefs(app).currencyKey = "€"
        for (language in listOf("en", "ru", "he")) assertEquals(language, listOf("€"), signsOnDigits(language))
    }

    @Test
    fun `a sign picked in Settings while the 123 page is open shows when the field comes back`() {
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            keyboard.showDigits()
            assertEquals(listOf("$"), signs(keyboard))

            // The user picks € in Settings and returns to the same field: the keyboard stays on 123.
            TypingPrefs(app).currencyKey = "€"
            keyboard.restartField()
            idle()
            assertEquals("after a restart of the field", listOf("€"), signs(keyboard))

            // And back to Automatic, shown again in the same field.
            TypingPrefs(app).currencyKey = null
            keyboard.hideAndShow()
            idle()
            assertEquals("after the keyboard is shown again", listOf("$"), signs(keyboard))
        }
    }

    private fun signs(keyboard: KeyboardHarness): List<String> =
        descendants(keyboard.keysContainer).filterIsInstance<TextView>()
            .map { it.text.toString() }
            .filter { it in SIGNS }
            .toList()

    private companion object {
        val SIGNS = setOf("$", "€", "£", "¥", "₹", "₽", "₪")
    }
}
