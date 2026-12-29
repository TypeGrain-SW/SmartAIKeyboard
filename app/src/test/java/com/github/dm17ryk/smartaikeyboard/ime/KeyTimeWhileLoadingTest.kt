package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.CorrectorFootprintTest
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Opt-in: the time of a key's correction while another language is loaded ahead (#976), against the same with
 * nothing loading, and what the repository measures a language to take. JVM numbers, not phone numbers. Run with
 * `FOOTPRINT=keys`; the report is printed.
 */
@RunWith(RobolectricTestRunner::class)
class KeyTimeWhileLoadingTest {

    @Test
    fun `key time while another language loads (opt in)`() {
        assumeTrue("set FOOTPRINT=keys to measure", System.getenv("FOOTPRINT") == "keys")
        val app = ApplicationProvider.getApplicationContext<Context>()
        val words = CorrectorFootprintTest.evalCases("ru", WORDS, seed = 976)
        fun Corrector.key(i: Int): Double {
            val w = words[i % words.size]
            val t = System.nanoTime()
            correct(w.typed, w.previous)
            return (System.nanoTime() - t) / 1e6
        }
        fun report(name: String, ms: List<Double>) = ms.sorted().let { s ->
            println("KEYS $name: ${s.size} keys, median %.2f ms, 95%% %.2f ms, longest %.1f ms".format(s[s.size / 2], s[s.size * 95 / 100], s.last()))
        }
        val alone = ArrayList<Double>()
        val loading = ArrayList<Double>()
        repeat(ROUNDS) { round ->
            val repository = CorrectorRepository(app)
            try {
                fun keys(lang: String) = CorrectorRepository.Keys(TestData.letterRows(lang), TestData.shiftKey(lang))
                repository.request("ru", keys("ru"))
                repository.awaitWorker()
                shadowOf(Looper.getMainLooper()).idle()
                val russian = repository.get("ru")!!
                repeat(WARM) { russian.key(it) }
                repeat(ALONE) { alone += russian.key(it) }
                repository.keepReady(listOf("ru", "en", "he"), ::keys)
                for (held in 2..3) {
                    val t = System.nanoTime()
                    Thread.sleep(CorrectorRepository.PAUSE_MS)
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CorrectorRepository.PAUSE_MS))
                    var i = 0
                    while (repository.kept().size < held && System.nanoTime() - t < LIMIT_NS) loading += russian.key(i++)
                    repository.awaitBackground()
                    shadowOf(Looper.getMainLooper()).idle()
                }
                assertEquals(3, repository.kept().size)
                if (round == ROUNDS - 1) for (lang in listOf("en", "he")) println("KEYS measured $lang: %.1f MB".format(repository.cost(lang) / 1048576.0))
            } finally {
                repository.shutdown()
            }
        }
        report("nothing loading", alone)
        report("while another language loads", loading)
    }

    private companion object {
        const val WORDS = 400
        const val WARM = 600
        const val ALONE = 400
        const val ROUNDS = 4
        const val LIMIT_NS = 60_000_000_000L
    }
}
