package com.github.dm17ryk.smartaikeyboard.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPageTest {

    @Test
    fun `the learned words open from the dictionary page, not from the home list`() {
        assertEquals(SettingsPage.DICTIONARY, SettingsPage.LEARNED_WORDS.parent)
        assertFalse(SettingsPage.LEARNED_WORDS in SettingsPage.home)
        assertTrue(SettingsPage.DICTIONARY in SettingsPage.home)
    }

    @Test
    fun `What's new and the test guide open from About`() {
        assertEquals(SettingsPage.ABOUT, SettingsPage.WHATS_NEW.parent)
        assertEquals(SettingsPage.ABOUT, SettingsPage.TEST_GUIDE.parent)
        assertFalse(SettingsPage.TEST_GUIDE in SettingsPage.home)
    }

    @Test
    fun `the models open from On-device AI, not from the home list`() {
        assertEquals(SettingsPage.AI, SettingsPage.MODELS.parent)
        assertFalse(SettingsPage.MODELS in SettingsPage.home)
    }

    @Test
    fun `a model's page and Downloads open from Models`() {
        assertEquals(SettingsPage.MODELS, SettingsPage.MODEL.parent)
        assertEquals(SettingsPage.MODELS, SettingsPage.DOWNLOADS.parent)
        assertFalse(SettingsPage.DOWNLOADS in SettingsPage.home)
    }

    @Test
    fun `a model's details name its size, quantisation, format and context`() {
        val entry = com.github.dm17ryk.smartaikeyboard.llm.ModelEntry.DEFAULT.copy(
            sizeBytes = 386_000_000, quantisation = "Q8_0",
            format = com.github.dm17ryk.smartaikeyboard.llm.ChatFormat.CHATML, contextLength = 8192,
        )
        assertEquals("386 MB · Q8_0 · ChatML · trained for 8,192 tokens", modelDetails(entry))
        assertEquals("4.8 GB · Q4_0 · Gemma 4", modelDetails(com.github.dm17ryk.smartaikeyboard.llm.ModelEntry.DEFAULT))
    }

    @Test
    fun `the home list keeps its order`() {
        // Only the pages this build has (#180): the Play build has no Debug page.
        assertEquals(SettingsPage.entries.filter { it.parent == null && it.available }, SettingsPage.home)
        assertEquals(SettingsPage.THEMES, SettingsPage.home.first())
        assertEquals(SettingsPage.ABOUT, SettingsPage.home.last())
    }
}
