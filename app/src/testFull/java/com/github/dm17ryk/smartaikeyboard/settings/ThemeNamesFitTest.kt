package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.graphics.Paint
import android.text.StaticLayout
import android.text.TextPaint
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * The themes' names in Russian and Hebrew fit their cards on Themes (#775): at the largest font (200 %)
 * each takes at most two lines under its card and no word is wider than the card, so none is cut.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeNamesFitTest {

    @Test
    fun `every theme name fits its card at the largest font`() {
        val problems = listOf("ru", "iw").flatMap { language ->
            RuntimeEnvironment.setQualifiers("+$language")
            val ctx = ApplicationProvider.getApplicationContext<Context>()
            val density = ctx.resources.displayMetrics.density
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = THEME_NAME_SP * LARGEST_FONT * density }
            // The card's width less the name's start padding (LookPages.gallery).
            val width = ((THEME_CARD_DP - NAME_PADDING_DP) * density).toInt()
            Themes.ALL.mapNotNull { theme ->
                val name = theme.label(ctx)
                val lines = StaticLayout.Builder.obtain(name, 0, name.length, paint, width).build().lineCount
                // A line may end at a space or after a hyphen ("Лесби-" / "флаг").
                val wordTooWide = name.split(WORD_ENDS).any { paint.measureText(it) > width }
                if (lines > MAX_LINES || wordTooWide) "$language: $name ($lines lines${if (wordTooWide) ", a word wider than the card" else ""})" else null
            }
        }
        assertEquals("theme names that do not fit their card at 200 % (#775)", emptyList<String>(), problems)
    }

    private companion object {
        const val LARGEST_FONT = 2f
        const val NAME_PADDING_DP = 2
        const val MAX_LINES = 2
        val WORD_ENDS = Regex(" |(?<=-)")
    }
}
