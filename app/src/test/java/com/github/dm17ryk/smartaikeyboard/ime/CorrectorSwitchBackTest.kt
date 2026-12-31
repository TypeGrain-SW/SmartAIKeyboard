package com.github.dm17ryk.smartaikeyboard.ime

import android.app.ActivityManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.CorrectorFootprintTest
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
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
    private val repository = CorrectorRepository(app, freeHeap = { Long.MAX_VALUE })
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

    /** The suggestions' thread, stopped as the keyboard ends, must not take the app down (#982). */
    @Test
    fun `a thread stopped while it waits for the learned words gets none`() {
        try {
            Thread.currentThread().interrupt()
            assertNull(repository.learnedWordsOf("he"))
        } finally {
            Thread.interrupted()
        }
        assertNotNull(repository.learnedWordsOf("he"))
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
     * Prints how much heap one corrector of each language takes, the measure behind the spare's need
     * (CorrectorRepository.need). A JVM measurement, not an ART one, and other test classes share this
     * JVM: since #697 a corrector keeps only about 12 MB on the heap, less than the garbage another
     * class may leave (#722). So each reading waits for the heap to settle, a corrector that seems to
     * take nothing is measured again, up to [HEAP_TRIES] times, and that it was loaded at all is
     * checked directly: it knows the common words of its language.
     */
    @Test
    fun `each language's corrector is loaded and its heap size is printed`() {
        for ((lang, common) in COMMON_WORDS) {
            val sizes = ArrayList<Long>()
            for (attempt in 1..HEAP_TRIES) {
                val own = CorrectorRepository(app, freeHeap = { Long.MAX_VALUE })
                try {
                    val before = usedHeap()
                    val corrector = load(lang, own)
                    sizes += usedHeap() - before
                    // After the reading, so the corrector is still in use while the heap is read.
                    for (w in common) assertTrue("$lang knows \"$w\"", corrector.inDictionary(w))
                    println("HEAP $lang corrector: ${sizes.last() / MB} MB (try $attempt)")
                } finally {
                    own.shutdown()
                }
                if (sizes.last() > 0) break
            }
            assertTrue("$lang takes some heap in one of ${sizes.size} tries: $sizes", sizes.last() > 0)
        }
    }

    @Test
    fun `the language of a word still open is kept rather than one passed on the way (#964)`() {
        val english = load("en")
        repository.wordLanguage = "en"
        load("he")
        load("ru")
        assertEquals("two are held, as ever", listOf("ru", "en"), repository.kept())
        assertSame(english, repository.loaded("en"))
        repository.wordLanguage = null
        load("he")
        assertEquals("no word open: the language left is kept", listOf("he", "ru"), repository.kept())
    }

    @Test
    fun `the language passed on the way gives its room to the one built next (#964)`() {
        var free = Long.MAX_VALUE
        val own = CorrectorRepository(app, freeHeap = { free })
        try {
            load("en", own)
            own.wordLanguage = "en"
            load("he", own)
            free = CorrectorRepository.need("ru") - CorrectorRepository.size("he")
            own.request("ru", keys("ru"))
            assertEquals("Hebrew goes, English stays", listOf("en"), own.kept())
            own.awaitWorker()
        } finally {
            own.shutdown()
        }
    }

    @Test
    fun `a switch back keeps the language left even with little heap, as nothing is built`() {
        var free = Long.MAX_VALUE
        val own = CorrectorRepository(app, freeHeap = { free })
        try {
            load("ru", own)
            load("en", own)
            assertEquals(listOf("en", "ru"), own.kept())
            free = 0L // the heap fills up while typing in English
            own.request("ru", keys("ru"))
            assertEquals("Russian back at once, English kept", listOf("ru", "en"), own.kept())
        } finally {
            own.shutdown()
        }
    }

    @Test
    fun `a heap without room for a spare lets the language left go before the next one is built`() {
        val tight = CorrectorRepository(app, freeHeap = { CorrectorRepository.need("he") - 1 })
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
    fun `the room asked for follows the language to be built`() {
        assertTrue(CorrectorRepository.need("he") <= CorrectorRepository.need("en"))
        assertTrue(CorrectorRepository.need("en") < CorrectorRepository.need("ru"))
        val room = CorrectorRepository(app, freeHeap = { CorrectorRepository.need("he") })
        try {
            load("en", room)
            load("he", room)
            assertEquals("room enough to build Hebrew: English kept", listOf("he", "en"), room.kept())
            room.dropSpare() // no spare to free: the heap's own room decides alone
            room.request("ru", keys("ru"))
            assertEquals("not enough to build Russian: Hebrew let go first", emptyList<String>(), room.kept())
        } finally {
            room.shutdown()
        }
    }

    @Test
    fun `a language that reads its file into the heap asks for that room`() {
        for (lang in listOf("ru", "en", "he")) {
            assertTrue(lang, CorrectorRepository.need(lang, inHeap = true) > CorrectorRepository.need(lang))
            assertTrue(lang, CorrectorRepository.size(lang, inHeap = true) > CorrectorRepository.size(lang))
        }
        // Hebrew's copy did not open in this install (#644): it reads the APK's file into the heap
        // (#698), so the room for its mapped list is not enough to keep English while it is built.
        val stamp = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime.toString()
        val lexicons = File(app.noBackupFilesDir, "lexicons").apply { mkdirs() }
        File(lexicons, "he.lex.failed").writeText(stamp)
        var free = CorrectorRepository.need("he")
        val room = CorrectorRepository(app, freeHeap = { free })
        try {
            load("en", room)
            room.request("he", keys("he"))
            assertEquals("English is let go before Hebrew is read into the heap", emptyList<String>(), room.kept())
            load("he", room)
            // English, mapped, needs only its mapped room: with that, Hebrew stays while it is built.
            free = CorrectorRepository.need("en")
            room.request("en", keys("en"))
            assertEquals(listOf("he"), room.kept())
            room.awaitWorker()
        } finally {
            room.shutdown()
            lexicons.deleteRecursively()
        }
    }

    /**
     * The spare let go counts only the heap its corrector takes (#687): Hebrew mapped is about 5 MB (#644 stage 3),
     * not the 26 MB it took before its pairs were mapped. So Russian, its file read into the heap
     * (#698), may keep English only with 103 MB free; at 102 MB English goes before Russian is built.
     */
    @Test
    fun `a mapped spare let go counts only what it takes when the next language is read into the heap`() {
        assertEquals(103 * MB, CorrectorRepository.need("ru", inHeap = true) - CorrectorRepository.size("he"))
        val stamp = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime.toString()
        val lexicons = File(app.noBackupFilesDir, "lexicons").apply { mkdirs() }
        File(lexicons, "ru.lex.failed").writeText(stamp)
        var free = Long.MAX_VALUE
        val own = CorrectorRepository(app, freeHeap = { free })
        try {
            load("he", own)
            load("en", own)
            assertEquals("en in use, he kept", listOf("en", "he"), own.kept())
            free = 102 * MB
            own.request("ru", keys("ru"))
            assertEquals("Hebrew goes, and English too: Russian in the heap needs more", emptyList<String>(), own.kept())
            own.awaitWorker()
        } finally {
            own.shutdown()
            lexicons.deleteRecursively()
        }
    }

    @Test
    fun `the spare a switch lets go counts towards the room for the next build`() {
        var free = Long.MAX_VALUE
        val own = CorrectorRepository(app, freeHeap = { free })
        try {
            load("ru", own)
            load("en", own)
            assertEquals("en in use, ru kept", listOf("en", "ru"), own.kept())
            // Just under what building Hebrew needs, but over it with Russian counted, which this switch lets go.
            free = CorrectorRepository.need("he") - 1
            assertTrue(free + CorrectorRepository.size("ru") >= CorrectorRepository.need("he"))
            own.request("he", keys("he"))
            assertEquals("English kept while Hebrew is built", listOf("en"), own.kept())
            load("he", own)
            assertEquals("he in use, en kept", listOf("he", "en"), own.kept())
        } finally {
            own.shutdown()
        }
    }

    @Test
    fun `a build out of memory with a spare held lets the spare go and is tried once more`() {
        val own = CorrectorRepository(app, freeHeap = { Long.MAX_VALUE })
        try {
            load("he", own)
            val real = own.builder
            val builds = mutableListOf<String>()
            own.builder = { lang, wanted, gen ->
                builds += lang
                if (builds.size == 1) throw OutOfMemoryError("a test's build") else real(lang, wanted, gen)
            }
            val reported = mutableListOf<Corrector?>()
            own.onLoaded = { lang, c, _ -> if (lang == "en") reported += c }
            own.request("en", keys("en")) // Hebrew becomes the spare
            own.awaitWorker()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals("tried once more, once", listOf("en", "en"), builds)
            assertEquals("Hebrew let go for it", listOf("en"), own.kept())
            assertNotNull("English is there", own.get("en"))
            assertEquals("reported once, as built", listOf(own.get("en")), reported)
        } finally {
            own.shutdown()
        }
    }

    @Test
    fun `a build out of memory with no spare is not tried again at once`() {
        val own = CorrectorRepository(app, freeHeap = { Long.MAX_VALUE })
        try {
            var builds = 0
            own.builder = { _, _, _ ->
                builds++
                throw OutOfMemoryError("a test's build")
            }
            val reported = mutableListOf<Corrector?>()
            own.onLoaded = { _, c, _ -> reported += c }
            own.request("en", keys("en"))
            own.awaitWorker()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals("nothing to free: one build only", 1, builds)
            assertNull(own.get("en"))
            assertEquals("reported as not found", listOf<Corrector?>(null), reported)
            assertEquals(CorrectorRepository.Failure.OUT_OF_MEMORY, own.failure("en"))
            // The next field, at once: not built again yet.
            own.request("en", keys("en"))
            own.awaitWorker()
            assertEquals(1, builds)
        } finally {
            own.shutdown()
        }
    }

    @Test
    fun `a build out of memory is built again at a later request, and then loads`() {
        val own = CorrectorRepository(app, freeHeap = { Long.MAX_VALUE })
        try {
            val real = own.builder
            var builds = 0
            own.builder = { lang, wanted, gen ->
                builds++
                if (builds == 1) throw OutOfMemoryError("a test's build") else real(lang, wanted, gen)
            }
            var now = 0L
            own.clockMs = { now }
            own.request("en", keys("en"))
            own.awaitWorker()
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(own.get("en"))
            assertEquals(CorrectorRepository.Failure.OUT_OF_MEMORY, own.failure("en"))

            now += CorrectorRepository.OUT_OF_MEMORY_RETRIES_MS[0]
            val english = load("en", own) // a later field asks for the same language
            assertEquals("built again", 2, builds)
            assertSame(english, own.get("en"))
            assertNull("no failure once loaded", own.failure("en"))
        } finally {
            own.shutdown()
        }
    }

    /** Asks [repo] for [lang] and waits until its load, if one starts, has been reported. */
    private fun ask(repo: CorrectorRepository, lang: String) {
        repo.request(lang, keys(lang))
        repo.awaitWorker()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `a build out of memory is built again after 30 s, 2 and 10 min, then only at a switch`() {
        val own = CorrectorRepository(app, freeHeap = { Long.MAX_VALUE })
        try {
            var now = 0L
            own.clockMs = { now }
            val builds = HashMap<String, Int>()
            own.builder = { lang, _, _ ->
                builds.merge(lang, 1, Int::plus)
                throw OutOfMemoryError("a test's build")
            }
            ask(own, "en")
            assertEquals(1, builds["en"])
            for ((wait, after) in listOf(30_000L to 2, 120_000L to 3, 600_000L to 4)) {
                now += wait - 1
                ask(own, "en")
                assertEquals("not yet, ${wait - 1} ms on", after - 1, builds["en"])
                now += 1
                ask(own, "en")
                assertEquals("$wait ms on: built again", after, builds["en"])
            }
            now += DAY_MS
            ask(own, "en")
            assertEquals("after the third wait, no field builds it, not even a day on", 4, builds["en"])
            assertEquals(CorrectorRepository.Failure.OUT_OF_MEMORY, own.failure("en"))
            assertFalse(own.isLoading("en"))
            ask(own, "he")
            ask(own, "en")
            assertEquals("a switch to it builds it", 5, builds["en"])
        } finally {
            own.shutdown()
        }
    }

    @Test
    fun `an unreadable word list is not built again at a field, another failure once more 30 s on`() {
        for ((thrown, failure) in listOf(null to CorrectorRepository.Failure.UNREADABLE, IllegalStateException("a test's build") to CorrectorRepository.Failure.ERROR)) {
            val own = CorrectorRepository(app, freeHeap = { Long.MAX_VALUE })
            try {
                var now = 0L
                own.clockMs = { now }
                var builds = 0
                own.builder = { _, _, _ ->
                    builds++
                    thrown?.let { throw it }
                    null // no word list could be read
                }
                repeat(2) { ask(own, "en") }
                assertEquals("$failure: one build at once", 1, builds)
                now += CorrectorRepository.ERROR_RETRIES_MS[0]
                ask(own, "en")
                val retried = if (failure == CorrectorRepository.Failure.ERROR) 1 else 0
                assertEquals("$failure: 30 s on", 1 + retried, builds)
                now += DAY_MS
                ask(own, "en")
                assertEquals("$failure: no more", 1 + retried, builds)
                assertEquals(failure, own.failure("en"))
                assertFalse(own.isLoading("en"))
            } finally {
                own.shutdown()
            }
        }
    }

    @Test
    fun `learned words the store could not read are tried again at every later request, 30 s apart, without a limit (#751)`() {
        val own = CorrectorRepository(app, freeHeap = { Long.MAX_VALUE })
        try {
            var now = 0L
            own.clockMs = { now }
            var builds = 0
            own.builder = { _, _, _ ->
                builds++
                throw com.github.dm17ryk.smartaikeyboard.store.PersonalData.Unreadable()
            }
            repeat(2) { ask(own, "en") }
            assertEquals("one build at once", 1, builds)
            assertEquals(CorrectorRepository.Failure.PERSONAL_UNREADABLE, own.failure("en"))
            for (round in 2..6) {
                now += CorrectorRepository.PERSONAL_RETRY_MS - 1
                ask(own, "en")
                assertEquals("not before 30 s", round - 1, builds)
                now += 1
                ask(own, "en")
                assertEquals("30 s on, again: try $round", round, builds)
            }
            now += DAY_MS
            ask(own, "en")
            assertEquals("a day on, still", 7, builds)
        } finally {
            own.shutdown()
        }
    }

    @Test
    fun `a low-RAM phone keeps no spare`() {
        shadowOf(app.getSystemService(ActivityManager::class.java)).setIsLowRamDevice(true)
        val small = CorrectorRepository(app, freeHeap = { Long.MAX_VALUE }) // room enough: only low RAM counts
        try {
            load("en", small)
            load("he", small)
            assertEquals("only Hebrew is held", listOf("he"), small.kept())
        } finally {
            small.shutdown()
        }
    }

    /** The heap in use once the garbage is collected and the reading settled, as far as the JVM lets a test ask for that. */
    private fun usedHeap(): Long = CorrectorFootprintTest.usedAfterGc()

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
        const val MB = 1024L * 1024L
        const val HEAP_TRIES = 3
        const val DAY_MS = 24L * 60 * 60 * 1000

        /** Words every corrector of its language knows: one that does not was not loaded. */
        val COMMON_WORDS = mapOf(
            "ru" to listOf("что", "это", "привет"),
            "en" to listOf("the", "and", "hello"),
            "he" to listOf("של", "את", "שלום"),
        )
    }
}
