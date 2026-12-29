package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.ArtStatus.Line
import com.github.dm17ryk.smartaikeyboard.translate.PictureArt
import com.github.dm17ryk.smartaikeyboard.translate.PictureArt.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The art panel's status line (#300): size, characters, and a warning first when the app can't take the art. */
@RunWith(RobolectricTestRunner::class)
class ArtStatusTest {

    private val telegram = ArtStatus.limits("org.telegram.messenger")
    private val telegramX = ArtStatus.limits("org.thunderdog.challegram")
    private val other = ArtStatus.limits("com.whatsapp")

    /** [rows] rows of [columns] Braille characters. */
    private fun art(columns: Int, rows: Int) = List(rows) { "⣿".repeat(columns) }.joinToString("\n")

    private fun line(art: String, codeBlock: Boolean, limits: ArtStatus.Limits, subject: String? = null) =
        ArtStatus.line(art, if (codeBlock) PictureArt.codeBlock(art) else art, codeBlock, Mode.BRAILLE, subject, limits, ApplicationProvider.getApplicationContext<Context>().resources)

    @Test
    fun `telegram takes 4096 characters in its field and 32768 in its expanded editor`() {
        assertEquals(4096, telegram.maxChars)
        assertEquals(32768, telegram.fullEditorMaxChars)
        assertEquals(telegram, ArtStatus.limits("org.telegram.messenger.web"))
        // Telegram X and the other clients: the same message limit, no expanded editor known.
        assertEquals(4096, telegramX.maxChars)
        assertNull(telegramX.fullEditorMaxChars)
        assertEquals(4096, ArtStatus.limits("tw.nekomimi.nekogram").maxChars)
        // Other apps: no limit known.
        assertNull(other.maxChars)
        assertNull(ArtStatus.limits(null).maxChars)
    }

    @Test
    fun `the status gives the size, the characters put in, the style and the code block`() {
        val art = art(24, 12) // 12 rows of 24, 11 line breaks: 299 characters, 307 with the fences
        assertEquals(Line("24 × 12 · 307 characters · Braille · in a code block", warn = false), line(art, true, telegram))
        assertEquals(Line("🌹 · 24 × 12 · 299 characters · Braille", warn = false), line(art, false, other, subject = "🌹"))
    }

    @Test
    fun `art over telegram's 4096 with its fences says to send it from the expanded editor`() {
        // 26 × 151: 3926 characters and 150 line breaks = 4076, with the fences 4084: fits.
        assertFalse(line(art(26, 151), true, telegram).warn)
        // 26 × 153: 3978 + 152 + 8 = 4138: over.
        val over = line(art(26, 153), true, telegram)
        assertEquals(Line("Over Telegram's 4096 characters: send it from the expanded editor · 4138 characters · 26 × 153", warn = true), over)
        // The fences count: art that fits alone is over once they are added.
        val edge = art(4096, 1)
        assertFalse(line(edge, false, telegram.copy(plainColumns = 5000)).warn)
        assertTrue(line(edge, true, telegram).text.startsWith("Over Telegram's 4096"))
    }

    @Test
    fun `art over a limit with no way around it is too long`() {
        // Telegram X: no expanded editor known.
        assertEquals(
            Line("Too long for Telegram: 4138 of 4096 characters · 26 × 153 · Braille · in a code block", warn = true),
            line(art(26, 153), true, telegramX),
        )
        // Telegram without a code block: the expanded editor would not keep the rows either.
        assertTrue(line(art(26, 153), false, telegram).text.startsWith("Too long for Telegram: 4130 of 4096"))
        // Over even the expanded editor's limit.
        assertTrue(line(art(300, 120), true, telegram).text.startsWith("Too long for Telegram: 36127 of 32768"))
    }

    @Test
    fun `other apps never warn about length`() {
        assertFalse(line(art(256, 80), true, other).warn)
    }

    @Test
    fun `wide rows without a code block may wrap`() {
        assertEquals(Line("Lines may wrap: 80 columns without a code block · 809 characters", warn = true), line(art(80, 10), false, other))
        assertFalse(line(art(60, 10), false, other).warn)
        assertFalse(line(art(80, 10), true, other).warn)
        // A Telegram bubble shows fewer columns (#232).
        assertTrue(line(art(30, 10), false, telegram).text.startsWith("Lines may wrap: 30 columns"))
        assertFalse(line(art(24, 10), false, telegram).warn)
    }

    @Test
    fun `wide rows in a telegram code block stay whole only from the expanded editor`() {
        assertEquals(
            Line("Lines stay whole when sent from Telegram's expanded editor · 80 × 10 · 817 characters", warn = true),
            line(art(80, 10), true, telegram),
        )
        assertFalse(line(art(26, 10), true, telegram).warn)
        // Telegram X: how it shows a wide code block is not known, so nothing is said.
        assertFalse(line(art(80, 10), true, telegramX).warn)
    }

    @Test
    fun `the size is the art's own, which may be narrower than the width asked for`() {
        assertEquals("3 × 2 · 5 characters · Braille", line("⣿⣿⣿\n⣿", false, other).text)
    }

    @Test
    @org.robolectric.annotation.Config(qualifiers = "ru")
    fun `the numbers have the right Russian endings`() {
        assertTrue(line(art(20, 1), false, other).text.contains("20 символов ·"))
        assertTrue(line(art(21, 1), false, other).text.contains("21 символ ·"))
        assertTrue(line(art(22, 1), false, other).text.contains("22 символа ·"))
        assertTrue(line(art(62, 1), false, other).text.contains("62 колонки без блока кода"))
    }
}
