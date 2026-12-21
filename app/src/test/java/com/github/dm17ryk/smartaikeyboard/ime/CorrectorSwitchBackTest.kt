package com.github.dm17ryk.smartaikeyboard.ime

import android.app.ActivityManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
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
    /** With room for a spare whatever else this test JVM holds: the heap checks have tests of their own. */
    private val repository = CorrectorRepository(app, freeHeap = { Long.MAX_VALUE }) { 0L }
    private val ready = mutableListOf<Triple<String, Corrector?, Long>>()

    @After
    fun tearDown() {
        repository.shutdown()
    }

    private fun keys(lang: String) = CorrectorRepository.Keys(TestData.letterRows(lang), TestData.shiftKey(lang))

    /** Asks [from] for [lang] and waits until its corrector is loaded. */
    private fun load(lang: String, from: CorrectorRepository = repository): Corrector {
        from.request(lang, keys(lang))
        val deadline = System.currentTimeMillis() + LOAD_TIMEOUT_MS
        while (from.get(lang) == null && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)
        shadowOf(Looper.getMainLooper()).idle()
        val loaded = from.get(lang)
        assertNotNull("$lang loaded", loaded)
        return loaded!!
    }

    @Test
    fun `switching back to the language just left is instant and leaves no word unchecked`() {
        repository.configure(strength = 0.0, usePersonal = true, capitalizeNames = true)
        repository.onLoaded = { lang, c, ms -> ready += Triple(lang, c, ms) }
        val russian = load("ru")
        val english = load("en")

        // While typing in English the user turns name capitals off, adds a Never suggest word and turns
        // the large keys on: Russian follows all three when it is back.
        repository.configure(strength = 0.0, usePersonal = true, capitalizeNames = false)
        repository.block(BlockedWords.of(listOf("привет")))
        assertFalse("not yet: Russian waits as it was", "привет" in russian.blocked)
        val rows = TestData.letterRows("ru")
        val across = rows.maxOf { row -> row.count { it.length == 1 } } + 2
        assertEquals("standard keys at first", 1.0, russian.keyGeometry.keyWidth, 0.0)
        repository.request("ru", CorrectorRepository.Keys(rows, TestData.shiftKey("ru"), standardKeysAcross = across))
        assertSame("the Russian corrector is ready at once, the same one", russian, repository.get("ru"))
        assertFalse("no word typed now waits for a load", repository.isLoading("ru"))
        assertFalse("the settings changed meanwhile reach it", russian.capitalizeNames)
        assertTrue("so do the Never suggest words", "привет" in russian.blocked)
        assertTrue("and the large keys: its letters are where they are drawn", russian.keyGeometry.keyWidth > 1.0)
        assertEquals("and its touches are learned as large keys", true, russian.personal?.largeKeys)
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
    fun `back to Russian before English finished loading lets the English load go`() {
        val russian = load("ru")
        repository.request("en", keys("en"))
        repository.request("ru", keys("ru"))
        assertSame("Russian at once", russian, repository.get("ru"))
        repository.awaitWorker()
        shadowOf(Looper.getMainLooper()).idle()
        assertSame("still the same Russian corrector", russian, repository.get("ru"))
        assertEquals("English never became the one in use, so nothing is kept", listOf("ru"), repository.kept())
    }

    @Test
    fun `ru en ru en within one load builds English once`() {
        load("ru")
        repository.onLoaded = { lang, c, ms -> ready += Triple(lang, c, ms) }
        repository.request("en", keys("en"))
        repository.request("ru", keys("ru"))
        repository.request("en", keys("en"))
        repository.awaitWorker() // every load queued so far has run
        shadowOf(Looper.getMainLooper()).idle()

        val english = ready.filter { it.first == "en" }
        assertEquals("English is ready once: ${english.map { it.third }}", 1, english.size)
        assertTrue("after a real load", english.single().third > 0)
        assertSame("the corrector reported is the one in use", english.single().second, repository.get("en"))
        assertTrue("at most two held: ${repository.kept()}", repository.kept().size <= 2)
    }

    /**
     * How much heap one corrector takes, for the spare's headroom ([CorrectorRepository.SPARE_HEADROOM_BYTES]).
     * Measured on the JVM, so only a guide for the phone's ART heap.
     */
    @Test
    fun `a Russian and an English corrector's heap size`() {
        for (lang in listOf("ru", "en")) {
            val own = CorrectorRepository(app) { 0L }
            try {
                val before = usedHeap()
                val corrector = load(lang, own)
                val size = usedHeap() - before
                println("HEAP $lang corrector: ${size / MB} MB (${corrector.hashCode()})")
                assertTrue("$lang takes some heap", size > 0)
                assertTrue("the spare's headroom covers building $lang: ${size / MB} MB",
                    size < CorrectorRepository.SPARE_HEADROOM_BYTES)
            } finally {
                own.shutdown()
            }
        }
    }

    @Test
    fun `a heap without room for a spare lets the language left go before the next one is built`() {
        val tight = CorrectorRepository(app, freeHeap = { CorrectorRepository.SPARE_HEADROOM_BYTES - 1 }) { 0L }
        try {
            load("en", tight)
            tight.request("he", keys("he"))
            assertEquals("English is let go before Hebrew is built", emptyList<String>(), tight.kept())
            load("he", tight)
            assertEquals("only Hebrew is held", listOf("he"), tight.kept())
        } finally {
            tight.shutdown()
        }
    }

    @Test
    fun `a low-RAM phone keeps no spare`() {
        shadowOf(app.getSystemService(ActivityManager::class.java)).setIsLowRamDevice(true)
        val small = CorrectorRepository(app) { 0L }
        try {
            load("en", small)
            load("he", small)
            assertEquals("only Hebrew is held", listOf("he"), small.kept())
        } finally {
            small.shutdown()
        }
    }

    /** The heap in use once the garbage is collected, as far as the JVM lets a test ask for that. */
    private fun usedHeap(): Long {
        val runtime = Runtime.getRuntime()
        repeat(GC_ROUNDS) {
            System.gc()
            Thread.sleep(GC_PAUSE_MS)
        }
        return runtime.totalMemory() - runtime.freeMemory()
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
        const val GC_ROUNDS = 3
        const val GC_PAUSE_MS = 200L
        const val MB = 1024L * 1024L
    }
}
