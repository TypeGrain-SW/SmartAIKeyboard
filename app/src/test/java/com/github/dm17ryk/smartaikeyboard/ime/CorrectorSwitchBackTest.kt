package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Switching ru -> en -> ru does not load the Russian corrector again (#625): the language used just
 * before is kept loaded, so a word typed right after the switch back is checked at once instead of
 * going in unchecked ("loading") for the seconds a reload takes. Only one such language is kept.
 */
@RunWith(RobolectricTestRunner::class)
class CorrectorSwitchBackTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val repository = CorrectorRepository(app) { 0L }
    private val ready = mutableListOf<Triple<String, Corrector?, Long>>()

    @After
    fun tearDown() {
        repository.shutdown()
    }

    private fun keys(lang: String) = CorrectorRepository.Keys(TestData.letterRows(lang), TestData.shiftKey(lang))

    /** Asks for [lang] and waits until its corrector is loaded. */
    private fun load(lang: String): Corrector {
        repository.request(lang, keys(lang))
        val deadline = System.currentTimeMillis() + LOAD_TIMEOUT_MS
        while (repository.get(lang) == null && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)
        shadowOf(Looper.getMainLooper()).idle()
        val loaded = repository.get(lang)
        assertNotNull("$lang loaded", loaded)
        return loaded!!
    }

    @Test
    fun `switching back to the language just left is instant and leaves no word unchecked`() {
        repository.configure(strength = 0.0, usePersonal = true, capitalizeNames = true)
        repository.onLoaded = { lang, c, ms -> ready += Triple(lang, c, ms) }
        val russian = load("ru")
        val english = load("en")

        // The user turns name capitals off while typing in English: Russian follows when it is back.
        repository.configure(strength = 0.0, usePersonal = true, capitalizeNames = false)
        repository.request("ru", keys("ru"))
        assertSame("the Russian corrector is ready at once, the same one", russian, repository.get("ru"))
        assertFalse("no word typed now waits for a load", repository.isLoading("ru"))
        assertFalse("the settings changed meanwhile reach it", russian.capitalizeNames)
        assertNull("English is no longer the one in use", repository.get("en"))

        shadowOf(Looper.getMainLooper()).idle()
        val (lang, corrector, ms) = ready.last()
        assertEquals("the log says Russian is ready", "ru", lang)
        assertSame(russian, corrector)
        assertEquals("without a wait", 0L, ms)

        // And back to English, again without loading it.
        repository.request("en", keys("en"))
        assertSame("English is ready at once too, the same one", english, repository.get("en"))
        assertFalse(repository.isLoading("en"))
    }

    @Test
    fun `only the language used last is kept besides the one in use`() {
        load("en")
        load("he")
        assertEquals("he in use, en kept", listOf("he", "en"), repository.kept())
        load("ru")
        assertEquals("ru in use, he kept, en let go", listOf("ru", "he"), repository.kept())
        repository.request("he", keys("he"))
        assertEquals("he in use again at once, ru kept", listOf("he", "ru"), repository.kept())

        repository.dropSpare()
        assertEquals("memory runs low: only the one in use stays", listOf("he"), repository.kept())
    }

    @Test
    fun `saved words changed in the settings drop the kept language too`() {
        repository.reloadIfChanged(1L) // the first look only notes the stamp
        load("en")
        load("he")
        assertEquals(listOf("he", "en"), repository.kept())
        assertTrue(repository.reloadIfChanged(2L))
        assertEquals("both are read again from the changed files", emptyList<String>(), repository.kept())
        assertNull(repository.get("he"))
    }

    private companion object {
        const val LOAD_TIMEOUT_MS = 120_000L
        const val POLL_MS = 50L
    }
}
