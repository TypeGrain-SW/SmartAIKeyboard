package com.github.dm17ryk.smartaikeyboard.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FieldPrivacyTest {

    private val text = InputType.TYPE_CLASS_TEXT
    private val noLearning = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING

    /**
     * Telegram's code block in its expanded editor (#303), as its source sets it (RichTextCell): text,
     * multi-line, no suggestions, visible password; Next as the action, and the no-Enter-action flag a
     * multi-line field adds.
     */
    private val codeBlockType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
    private val codeBlockOptions = EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NO_ENTER_ACTION

    /** Telegram's message field, as the debug log shows it. */
    private val messageType = 2244609

    private val password = FieldPrivacy.of(text or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0)
    private val codeBlock = FieldPrivacy.of(codeBlockType, codeBlockOptions)

    @Test
    fun `Telegram's code block is a no-learning field, not a password`() {
        assertEquals(655505, codeBlockType)
        assertEquals(FieldPrivacy.NO_LEARNING, codeBlock)
    }

    @Test
    fun `real passwords - text, web and number - are passwords`() {
        assertEquals(FieldPrivacy.PASSWORD, password)
        assertEquals(FieldPrivacy.PASSWORD, FieldPrivacy.of(text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, 0))
        assertEquals(
            FieldPrivacy.PASSWORD,
            FieldPrivacy.of(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0),
        )
    }

    @Test
    fun `a visible password and the no-learning flag are no-learning fields`() {
        assertEquals(FieldPrivacy.NO_LEARNING, FieldPrivacy.of(text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, 0))
        assertEquals(FieldPrivacy.NO_LEARNING, FieldPrivacy.of(text, noLearning))
        assertEquals(FieldPrivacy.NO_LEARNING, FieldPrivacy.of(messageType, noLearning)) // a secret chat
    }

    @Test
    fun `a password with the no-learning flag is still a password`() {
        assertEquals(FieldPrivacy.PASSWORD, FieldPrivacy.of(text or InputType.TYPE_TEXT_VARIATION_PASSWORD, noLearning))
        assertEquals(
            FieldPrivacy.PASSWORD,
            FieldPrivacy.of(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, noLearning),
        )
    }

    @Test
    fun `plain fields are normal`() {
        assertEquals(FieldPrivacy.NORMAL, FieldPrivacy.of(messageType, 0))
        assertEquals(FieldPrivacy.NORMAL, FieldPrivacy.of(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0))
        assertEquals(FieldPrivacy.NORMAL, FieldPrivacy.of(InputType.TYPE_CLASS_NUMBER, 0))
        assertEquals(FieldPrivacy.NORMAL, FieldPrivacy.of(InputType.TYPE_CLASS_PHONE, 0))
        assertEquals(FieldPrivacy.NORMAL, FieldPrivacy.of(null))
    }

    @Test
    fun `Dmitry's decision - a no-learning field offers every tool, all run on the phone`() {
        assertTrue(codeBlock.aiTools)
        assertEquals(Tool.entries, Tool.entries.filter { codeBlock.offers(it) })
        assertTrue(FieldPrivacy.NORMAL.aiTools)
        assertEquals(Tool.entries, Tool.entries.filter { FieldPrivacy.NORMAL.offers(it) })
    }

    @Test
    fun `a password offers no tool that reads the field, and keeps the others`() {
        assertFalse(password.aiTools)
        val offered = Tool.entries.filter { password.offers(it) }
        for (ai in listOf(Tool.STYLE, Tool.TRANSLATE, Tool.FIX_ERRORS, Tool.PUNCTUATION, Tool.DRAW_ME)) {
            assertFalse(ai in offered)
        }
        for (local in listOf(Tool.CLIPBOARD, Tool.EDIT, Tool.PICTURE_ART, Tool.EMOJI, Tool.LANGUAGE)) {
            assertTrue(local in offered)
        }
    }

    @Test
    fun `nothing is remembered or learned in either private kind, as before`() {
        assertTrue(FieldPrivacy.NORMAL.remembers)
        assertFalse(codeBlock.remembers)
        assertFalse(password.remembers)
        assertFalse(Incognito.rememberAllowed(privateField = !codeBlock.remembers, incognito = false))
        assertFalse(Incognito.rememberAllowed(privateField = !password.remembers, incognito = false))
        assertTrue(Incognito.rememberAllowed(privateField = !FieldPrivacy.NORMAL.remembers, incognito = false))
        // The flag stops learning; a visible password stops it through corrections, which it never gets.
        assertFalse(Incognito.learningAllowed(correctionEnabled = true, learnFromTyping = true, imeOptions = noLearning, incognito = false))
    }

    @Test
    fun `the tool row in a code block keeps the pinned AI tools`() {
        val row = ToolbarState().tapGrid().items(Tools.DEFAULT_PINNED, aiVisible = codeBlock.aiTools)
        assertEquals(
            listOf(
                BarItem.Close, BarItem.Pin(Tool.STYLE), BarItem.Pin(Tool.TRANSLATE), BarItem.Pin(Tool.FIX_ERRORS),
                BarItem.Pin(Tool.PUNCTUATION), BarItem.Pin(Tool.CLIPBOARD), BarItem.More, BarItem.Fill, BarItem.Hide,
            ),
            row,
        )
    }

    @Test
    fun `the tool row in a password field keeps only the tools that do not read it`() {
        assertEquals(
            listOf(BarItem.Close, BarItem.Pin(Tool.CLIPBOARD), BarItem.More, BarItem.Fill, BarItem.Hide),
            ToolbarState().tapGrid().items(Tools.DEFAULT_PINNED, aiVisible = password.aiTools),
        )
        val pins = listOf(Tool.STYLE, Tool.CLIPBOARD, Tool.DRAW_ME, Tool.PICTURE_ART)
        assertEquals(
            listOf(BarItem.Pin(Tool.CLIPBOARD), BarItem.Pin(Tool.PICTURE_ART)),
            ToolbarState().tapGrid().items(pins, aiVisible = password.aiTools).filterIsInstance<BarItem.Pin>(),
        )
    }

    @Test
    fun `the grid button stays on the collapsed bar in every kind of field`() {
        for (privacy in FieldPrivacy.entries) {
            assertTrue(BarItem.Grid in ToolbarState().items(Tools.DEFAULT_PINNED, aiVisible = privacy.aiTools))
            assertTrue(BarItem.Grid in ToolbarState(typing = true).items(Tools.DEFAULT_PINNED, aiVisible = privacy.aiTools))
        }
    }
}
