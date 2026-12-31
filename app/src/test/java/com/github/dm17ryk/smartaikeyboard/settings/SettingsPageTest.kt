package com.github.dm17ryk.smartaikeyboard.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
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
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals("386 MB · Q8_0 · ChatML · trained for 8,192 tokens", modelDetails(ctx, entry))
        assertEquals("4.8 GB · Q4_0 · Gemma 4", modelDetails(ctx, com.github.dm17ryk.smartaikeyboard.llm.ModelEntry.DEFAULT))
    }

    @Test
    fun `Backup and restore is on the home list, right after the dictionary, with a translated title`() {
        val home = SettingsPage.home
        assertEquals(home.indexOf(SettingsPage.DICTIONARY) + 1, home.indexOf(SettingsPage.BACKUP))
        assertTrue(SettingsPage.BACKUP.titleRes != 0 && SettingsPage.BACKUP.descriptionRes != 0)
    }

    @Test
    fun `every backup problem has its own message, and a wrong password says the file may be damaged`() {
        val messages = com.github.dm17ryk.smartaikeyboard.backup.BackupProblem.entries.associateWith { BackupFlow.messageFor(it) }
        assertTrue(messages.values.all { it != 0 })
        assertEquals(
            com.github.dm17ryk.smartaikeyboard.R.string.backup_error_wrong_password,
            messages[com.github.dm17ryk.smartaikeyboard.backup.BackupProblem.WRONG_PASSWORD],
        )
        assertEquals(
            com.github.dm17ryk.smartaikeyboard.R.string.backup_error_newer,
            messages[com.github.dm17ryk.smartaikeyboard.backup.BackupProblem.NEWER_FORMAT],
        )
    }

    @Test
    fun `a backup that could not read the words says that none was saved (#750)`() {
        val unreadable = com.github.dm17ryk.smartaikeyboard.backup.BackupException(com.github.dm17ryk.smartaikeyboard.backup.BackupProblem.WORDS_UNREADABLE, "test")
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val told = app.getString(BackupFlow.saveMessageFor(unreadable))
        assertTrue(told, told.startsWith("No backup saved"))
        assertEquals(com.github.dm17ryk.smartaikeyboard.R.string.backup_save_failed, BackupFlow.saveMessageFor(java.io.IOException("test")))
    }

    @Test
    fun `the home list keeps its order`() {
        // Only the pages this build has (#180): the Play build has no Debug page.
        assertEquals(SettingsPage.entries.filter { it.parent == null && it.available }, SettingsPage.home)
        assertEquals(SettingsPage.THEMES, SettingsPage.home.first())
        assertEquals(SettingsPage.ABOUT, SettingsPage.home.last())
    }
}
