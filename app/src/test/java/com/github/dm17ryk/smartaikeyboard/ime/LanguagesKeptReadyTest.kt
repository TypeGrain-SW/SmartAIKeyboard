package com.github.dm17ryk.smartaikeyboard.ime

import android.app.ActivityManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.time.Duration
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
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
 * Every language that is on is kept ready, as far as memory allows (#976): the one in use first, the others one
 * by one in the background when typing pauses. The correctors here are tiny, built by the test, and the heap is
 * reckoned from the languages held, so that room and pressure are what the test says.
 */
@RunWith(RobolectricTestRunner::class)
class LanguagesKeptReadyTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    /** The room of the heap with no language held; each one held takes its [CorrectorRepository.size]. */
    @Volatile private var room = Long.MAX_VALUE
    private var now = 0L
    private val builds: MutableList<String> = Collections.synchronizedList(ArrayList())
    /** Run by a build of a language before it is done. */
    @Volatile private var during: (String) -> Unit = {}
    private var made: CorrectorRepository? = null
    private val repository: CorrectorRepository by lazy {
        CorrectorRepository(app, freeHeap = ::free).also {
            made = it
            it.clockMs = { now }
            it.collectGarbage = {} // the heap is reckoned, not read
            it.builder = { lang, wanted, _ ->
                builds += lang
                during(lang)
                tiny(lang, wanted)
            }
        }
    }

    private fun free(): Long = if (room == Long.MAX_VALUE) room else room - made!!.kept().sumOf { cost(it) }

    private fun cost(lang: String) = if (lang == PACK) PACK_COST else CorrectorRepository.size(lang)

    private fun tiny(lang: String, wanted: CorrectorRepository.Keys): Corrector =
        Languages.buildCorrector(TestData.source("en").rules, Lexicon.build(mapOf(word(lang) to 5L)), wanted.letterRows, wanted.shiftKey)

    private fun word(lang: String) = "word$lang"

    private fun keys(lang: String) = CorrectorRepository.Keys(TestData.letterRows(if (lang == PACK) "en" else lang), lang != "he")

    @After
    fun tearDown() {
        during = {}
        repository.shutdown()
    }

    /** The user goes to [lang]; its load, if one starts, has run. */
    private fun use(lang: String, wait: Boolean = true) {
        repository.request(lang, keys(lang))
        if (wait) {
            repository.awaitWorker()
            repository.awaitBackground()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun on(vararg langs: String) = repository.keepReady(langs.toList()) { keys(it) }

    /** [ms] pass without a key. */
    private fun pause(ms: Long = CorrectorRepository.PAUSE_MS) {
        now += ms
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        repository.awaitBackground()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Pauses enough for every language that has room. */
    private fun settle() = repeat(6) { pause() }

    @Test
    fun `three languages are loaded one by one and switches reload nothing`() {
        use("ru")
        on("ru", "en", "he")
        assertEquals("only the one in use at first", listOf("ru"), repository.kept())
        pause()
        assertEquals("one more in the first pause", listOf("ru", "en"), repository.kept())
        pause()
        assertEquals(listOf("ru", "en", "he"), repository.kept())
        for (lang in listOf("en", "he", "ru", "he", "en", "ru")) {
            repository.request(lang, keys(lang))
            assertTrue("$lang at once", repository.get(lang)!!.isKnown(word(lang)))
            assertFalse(repository.isLoading(lang))
        }
        settle()
        assertEquals("each built once", listOf("ru", "en", "he"), builds.toList())
    }

    @Test
    fun `with two languages on the other one is loaded, and a language turned off goes`() {
        use("en")
        on("en", "he")
        settle()
        assertEquals(listOf("en", "he"), repository.kept())
        on("en")
        assertEquals(listOf("en"), repository.kept())
        settle()
        assertEquals(listOf("en", "he"), builds.toList())
    }

    @Test
    fun `nothing is loaded while the user types`() {
        use("ru")
        on("ru", "en")
        repeat(10) {
            repository.typed()
            pause(CorrectorRepository.PAUSE_MS / 2)
        }
        assertEquals("keys come faster than a pause", listOf("ru"), repository.kept())
        pause()
        assertEquals(listOf("ru", "en"), repository.kept())
    }

    @Test
    fun `a heap with room for two holds two, the one used last`() {
        room = CorrectorRepository.size("ru") + CorrectorRepository.need("en")
        use("ru")
        on("ru", "en", "he")
        settle()
        assertEquals("no room for Hebrew", listOf("ru", "en"), repository.kept())
        use("he")
        assertEquals("the one left stays, the one used least goes", listOf("he", "ru"), repository.kept())
        settle()
        assertEquals("nothing pushes another out in the background", listOf("he", "ru"), repository.kept())
    }

    @Test
    fun `a language that does not fit leaves the room to the next one`() {
        room = CorrectorRepository.size("ru") + CorrectorRepository.need("en")
        use("ru")
        on("ru", PACK, "en")
        settle()
        assertEquals("the pack is guessed too large, English fits", listOf("ru", "en"), repository.kept())
        assertEquals(listOf("ru", "en"), builds.toList())
    }

    @Test
    fun `a heap with room for one holds the one in use`() {
        room = CorrectorRepository.need("ru")
        use("ru")
        on("ru", "en", "he")
        settle()
        assertEquals(listOf("ru"), repository.kept())
        use("en")
        settle()
        assertEquals(listOf("en"), repository.kept())
        assertEquals("no build in the background", listOf("ru", "en"), builds.toList())
    }

    @Test
    fun `the keyboard's own share is given back when it needs it`() {
        use("ru")
        on("ru", "en", "he")
        settle()
        use("en")
        room = CorrectorRepository.KEYBOARD_ROOM_MB * MB + cost("en") + cost("ru") // three no longer fit
        settle()
        assertEquals("the one used least goes, no more", listOf("en", "ru"), repository.kept())
    }

    @Test
    fun `memory pressure takes the least used first, then all but the one in use`() {
        use("ru")
        on("ru", "en", "he")
        settle()
        use("en")
        assertEquals(listOf("en", "ru", "he"), repository.kept())
        repository.memoryLow(critical = false)
        assertEquals(listOf("en", "ru"), repository.kept())
        repository.memoryLow(critical = true)
        assertEquals(listOf("en"), repository.kept())
        settle()
        assertEquals("not taken again at once", listOf("en"), repository.kept())
        pause(CorrectorRepository.REFILL_WAIT_MS)
        use("en") // the next field
        settle()
        assertEquals(listOf("en", "ru", "he"), repository.kept())
    }

    @Test
    fun `a background build out of memory costs nothing and is not repeated`() {
        during = { if (it == "en") throw OutOfMemoryError("a test's build") }
        use("ru")
        val russian = repository.get("ru")
        on("ru", "en", "he")
        settle()
        assertSame("the one in use stays", russian, repository.get("ru"))
        assertEquals(1, builds.count { it == "en" })
        assertNull("no failure the user would be told of", repository.failure("en"))
        during = {}
        use("en")
        assertNotNull("a switch to it builds it", repository.get("en"))
    }

    @Test
    fun `a low-RAM phone loads nothing ahead`() {
        shadowOf(app.getSystemService(ActivityManager::class.java)).setIsLowRamDevice(true)
        use("ru")
        on("ru", "en", "he")
        settle()
        assertEquals(listOf("ru"), repository.kept())
        use("en")
        assertEquals(listOf("en"), repository.kept())
    }

    @Test
    fun `the language asked for does not wait for one being loaded in the background`() {
        val started = CountDownLatch(1)
        val go = CountDownLatch(1)
        val hebrewSeen = CountDownLatch(1)
        during = {
            if (it == "en") { started.countDown(); go.await(WAIT_S, TimeUnit.SECONDS) }
            // Held until it was seen loading: the worker may be faster than this thread (#1054).
            if (it == "he") hebrewSeen.await(WAIT_S, TimeUnit.SECONDS)
        }
        use("ru")
        on("ru", "en", "he")
        now += CorrectorRepository.PAUSE_MS
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CorrectorRepository.PAUSE_MS))
        assertTrue("English is being built", started.await(WAIT_S, TimeUnit.SECONDS))
        assertNull("not ready: words go in as typed, nothing waits", repository.loaded("en"))
        repository.request("he", keys("he"))
        assertTrue(repository.isLoading("he"))
        hebrewSeen.countDown()
        repository.awaitWorker()
        assertNotNull("Hebrew is there while English is still being built", repository.get("he"))
        go.countDown()
        repository.awaitBackground()
        assertEquals(listOf("he", "ru"), repository.kept().take(2))
        settle()
        assertEquals(listOf("he", "ru", "en"), repository.kept())
    }

    @Test
    fun `loading ahead goes on after a load stopped for another language ends late`() {
        val started = CountDownLatch(1)
        val go = CountDownLatch(1)
        during = { if (it == "en") { started.countDown(); go.await(WAIT_S, TimeUnit.SECONDS) } }
        use("ru")
        on("ru", "en", "he")
        fun pauseOnly() {
            now += CorrectorRepository.PAUSE_MS
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CorrectorRepository.PAUSE_MS))
        }
        pauseOnly()
        assertTrue(started.await(WAIT_S, TimeUnit.SECONDS))
        repository.request("he", keys("he"))
        repository.awaitWorker()
        shadowOf(Looper.getMainLooper()).idle()
        pauseOnly() // Hebrew is there and typing pauses, while the stopped English load still runs
        go.countDown()
        settle()
        assertEquals("English follows with no switch or new field", listOf("he", "ru", "en"), repository.kept())
    }

    @Test
    fun `each language loaded in the background is told once, and not as the one in use (#1003)`() {
        val ahead = ArrayList<Pair<String, Corrector>>()
        val inUse = ArrayList<String>()
        repository.onLoadedAhead = { lang, c -> ahead += lang to c }
        repository.onLoaded = { lang, _, _ -> inUse += lang }
        use("ru")
        on("ru", "en", "he")
        settle()
        assertEquals(listOf("en", "he"), ahead.map { it.first })
        for ((lang, c) in ahead) assertSame(repository.loaded(lang), c)
        assertEquals(listOf("ru"), inUse)
    }

    @Test
    fun `a language asked for while it is loaded in the background is built once`() {
        val started = CountDownLatch(1)
        val go = CountDownLatch(1)
        during = { if (it == "en") { started.countDown(); go.await(WAIT_S, TimeUnit.SECONDS) } }
        val told = ArrayList<String>()
        repository.onLoaded = { lang, c, _ -> if (c != null) told += lang }
        use("ru")
        on("ru", "en")
        now += CorrectorRepository.PAUSE_MS
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CorrectorRepository.PAUSE_MS))
        assertTrue(started.await(WAIT_S, TimeUnit.SECONDS))
        repository.request("en", keys("en"))
        assertTrue(repository.isLoading("en"))
        assertNull(repository.get("en"))
        go.countDown()
        repository.awaitBackground()
        repository.awaitWorker()
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(repository.get("en"))
        assertEquals(listOf("ru", "en"), builds.toList())
        assertEquals(listOf("ru", "en"), told)
    }

    @Test
    fun `what a language really took counts, not the first guess`() {
        // A pack's language is guessed high; this one takes 5 MB.
        room = CorrectorRepository.size("ru") + CorrectorRepository.need(PACK)
        use("ru")
        on("ru", PACK)
        settle()
        assertEquals(listOf("ru", PACK), repository.kept())
        repository.memoryLow(critical = true)
        room = CorrectorRepository.size("ru") + (CorrectorRepository.KEYBOARD_ROOM_MB + 10) * MB
        pause(CorrectorRepository.REFILL_WAIT_MS)
        use("ru")
        settle()
        assertEquals("there is room for what it takes", listOf("ru", PACK), repository.kept())
    }

    @Test
    fun `any part may ask for a language that is ready, with the settings of now`() {
        use("ru")
        on("ru", "en")
        settle()
        repository.block(BlockedWords.of(listOf("hello")))
        repository.configure(strength = 0.0, usePersonal = false)
        val english = repository.loaded("en")!!
        assertTrue("hello" in english.blocked)
        assertFalse(english.usePersonal)
        assertNull("not the one on the screen", repository.get("en"))
    }

    @Test
    fun `fast switches while memory is taken back leave the right language in use`() {
        val random = Random(976)
        during = { if (random.nextInt(3) == 0) Thread.sleep(random.nextLong(4)) ; if (random.nextInt(40) == 0) throw OutOfMemoryError("a test's build") }
        var lang = "ru"
        use(lang)
        on(*LANGS)
        repeat(SWITCHES) { i ->
            when (random.nextInt(12)) {
                0 -> repository.memoryLow(critical = random.nextBoolean())
                1 -> room = if (random.nextBoolean()) Long.MAX_VALUE else random.nextLong(20 * MB, 140 * MB)
                2 -> now += CorrectorRepository.REFILL_WAIT_MS
                3 -> repository.typed()
                4 -> repository.packsChanged()
                5 -> { now += CorrectorRepository.PAUSE_MS; shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CorrectorRepository.PAUSE_MS)) }
                else -> { lang = LANGS[random.nextInt(LANGS.size)]; use(lang, wait = random.nextInt(4) == 0) }
            }
            val kept = repository.kept()
            assertTrue("switch $i: $kept", kept.size <= LANGS.size && kept.distinct() == kept)
            for (l in LANGS) {
                val inUse = repository.get(l)
                if (inUse != null) assertTrue("switch $i: $l has its own words", l == lang && inUse.isKnown(word(l)))
                repository.loaded(l)?.let { assertTrue("switch $i: $l held", it.isKnown(word(l))) }
            }
        }
        during = {}
        room = Long.MAX_VALUE
        now += CorrectorRepository.OUT_OF_MEMORY_RETRIES_MS.last()
        for (l in LANGS) use(l) // a switch to a language builds it whatever failed before
        for (l in LANGS) { use(l); settle(); assertTrue(repository.get(l)!!.isKnown(word(l))) }
        now += CorrectorRepository.REFILL_WAIT_MS + CorrectorRepository.FAILED_WAIT_MS
        use(LANGS.last())
        settle()
        assertEquals("all are ready again", LANGS.toSet(), repository.kept().toSet())
    }

    private companion object {
        const val MB = 1024L * 1024L
        const val PACK = "xx"
        const val PACK_COST = 5 * MB
        const val WAIT_S = 20L
        const val SWITCHES = 3000
        val LANGS = arrayOf("ru", "en", "he")
    }
}
