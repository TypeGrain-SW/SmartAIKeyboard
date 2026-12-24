package com.github.dm17ryk.smartaikeyboard.store

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The personal store's saves at the model's caps, on a device (#727): the time of a save of 1, 20 and
 * 200 changed keys, the time the model's lock is held while a save copies them out, and the bytes the
 * save puts in the write-ahead log; the same for a table pruned at its cap (#733), and the whole rewrite of PR 1 as the
 * baseline. Made-up words only, in a folder of the app's cache that is deleted after.
 * Run: `adb shell am instrument -w -e class com.github.dm17ryk.smartaikeyboard.store.PersonalStoreBench \
 *   com.typegrain.keyboard.test/androidx.test.runner.AndroidJUnitRunner`; read logcat tag StoreBench.
 */
@RunWith(AndroidJUnit4::class)
class PersonalStoreBench {
    private fun log(line: String) {
        Log.i(TAG, line)
        println("$TAG: $line")
    }

    private fun ms(start: Long) = (System.nanoTime() - start) / 1e6

    @Test
    fun savesAtTheCaps() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.cacheDir, "store-bench").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val store = PersonalStore(File(dir, "bench.db"), File(dir, "aside"), pendingFile = File(dir, "pending.txt"))
            val model = capsModel()
            val words = LearnedWords().apply { repeat(5_000) { add(name(it), WordSource.TYPED, it.toLong()) } }
            var start = System.nanoTime()
            assertTrue(store.replaceModel("ru", model))
            assertTrue(store.replaceWords("ru", words))
            log("first write of ${model.entries().count()} entries and 5000 words: ${"%.1f".format(ms(start))} ms")
            store.logBytesThenEmpty()

            // PR 1's whole rewrite of one change, as the baseline. Its log bytes are not shown: a rewrite
            // of this size passes SQLite's autocheckpoint (1000 pages), and Android's journal_size_limit
            // then cuts the log back, so its length no longer says what was written.
            repeat(3) {
                model.learnWord(null, name(it))
                start = System.nanoTime()
                assertTrue(store.replaceModel("ru", model))
                log("baseline, whole rewrite for 1 change: ${"%.1f".format(ms(start))} ms")
                store.logBytesThenEmpty()
            }

            var round = 0
            for (n in listOf(1, 20, 200)) {
                repeat(3) {
                    round++
                    repeat(n) { i -> model.learnWord(null, name(round * 211 + i)) } // learned words: no new key
                    val changes = model.takeChanges()
                    start = System.nanoTime()
                    model.rowsOf(changes)
                    val copy = ms(start)
                    val lock = model.lastLockNanos / 1e6
                    model.giveBack(changes)
                    start = System.nanoTime()
                    assertTrue(store.save("ru", words, model))
                    val save = ms(start)
                    log(
                        "save of $n changed words (${store.lastSavedRows} rows): ${"%.1f".format(save)} ms, " +
                            "copy ${"%.3f".format(copy)} ms, lock held ${"%.3f".format(lock)} ms, ${store.logBytesThenEmpty()} bytes in the log",
                    )
                }
            }

            // A new word past the cap: the word table is pruned (#733) and written whole.
            start = System.nanoTime()
            model.learnWord(null, "новоеслово")
            val pass = ms(start)
            val changes = model.takeChanges()
            assertEquals(setOf(PersonalModel.WORD), changes.tables)
            start = System.nanoTime()
            model.rowsOf(changes)
            val copy = ms(start)
            val lock = model.lastLockNanos / 1e6
            model.giveBack(changes)
            start = System.nanoTime()
            assertTrue(store.save("ru", words, model))
            log(
                "word table pruned at its cap (${store.lastSavedRows} rows): save ${"%.1f".format(ms(start))} ms, the pass on the " +
                    "typing thread ${"%.1f".format(pass)} ms, copy ${"%.2f".format(copy)} ms (outside the lock), lock held ${"%.3f".format(lock)} ms, ${store.logBytesThenEmpty()} bytes in the log",
            )
            store.close()
        } finally {
            dir.deleteRecursively()
        }
    }

    /** A model at its caps, of made-up words: 20,000 words, 30,000 pairs, 5,000 fixes, 5,000 kept, 2,000 phrases. */
    private fun capsModel(): PersonalModel {
        val entries = ArrayList<PersonalModel.Entry>()
        fun add(tag: Char, key: String) {
            entries += PersonalModel.Entry(tag, key, doubleArrayOf(2.0))
        }
        repeat(20_000) { add(PersonalModel.WORD, name(it)) }
        repeat(30_000) { add(PersonalModel.PAIR, "${name(it)}\t${name(it + 1)}") }
        repeat(5_000) { add(PersonalModel.FIX, "ъ${name(it)}\t${name(it)}") }
        repeat(5_000) { add(PersonalModel.KEPT, name(it)) }
        repeat(2_000) { add(PersonalModel.PHRASE, "${name(it)} ${name(it + 7)}") }
        return PersonalModel.fromEntries("ru", entries.asSequence())
    }

    /** A made-up word of letters only, different for each [i] below 20,000. */
    private fun name(i: Int): String {
        val letters = "абвгдежзиклмнопрстуфхцчшщэюя"
        var n = i % 20_000
        val s = StringBuilder()
        do {
            s.append(letters[n % letters.length])
            n /= letters.length
        } while (n > 0)
        return s.append("ка").toString()
    }

    private companion object {
        const val TAG = "StoreBench"
    }
}
