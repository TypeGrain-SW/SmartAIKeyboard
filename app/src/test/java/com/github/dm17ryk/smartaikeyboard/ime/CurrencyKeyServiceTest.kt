package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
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
        descendants(keyboard.keysContainer).filterIsInstance<TextView>()
            .map { it.text.toString() }
            .filter { it in SIGNS }
            .toList()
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

    private companion object {
        val SIGNS = setOf("$", "€", "£", "¥", "₹", "₽", "₪")
    }
}
