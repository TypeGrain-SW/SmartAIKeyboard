package com.github.dm17ryk.smartaikeyboard.engine

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * The time a new key at a table's cap costs on the typing thread, on a device (#733): the old halving
 * (its two lines, run on a copy of the same table) and the new pass ([PersonalModel] halves, then drops
 * the lowest down to 90%), for each table full, with every count equal (the worst case: the whole table
 * is sorted by key) and with mixed counts. Made-up keys only.
 * Run: `adb shell am instrument -w -e class com.github.dm17ryk.smartaikeyboard.engine.PersonalModelCapBench \
 *   com.typegrain.keyboard.test/androidx.test.runner.AndroidJUnitRunner`; read logcat tag CapBench.
 */
@RunWith(AndroidJUnit4::class)
class PersonalModelCapBench {
    private class Table(val tag: String, val cap: Int, val key: (Int) -> String, val learn: (PersonalModel) -> Unit)

    private val tables = listOf(
        Table("w", 20_000, { "w" + letters(it) }) { it.learnWord(null, "new") },
        Table("p", 30_000, { "a\tw" + letters(it) }) { it.learnWord("b", "new") },
        Table("f", 5_000, { "a" + letters(it) + "\tb" + letters(it) }) { it.learnFix("anew", "bnew") },
        Table("r", 5_000, { "w" + letters(it) }) { it.learnKeptOverCorrection("new") },
        Table("s", 2_000, { letters(it) + " ok" }) { it.learnPhrase("brand new") },
    )

    @Test
    fun capCosts() {
        repeat(2) { warmUp ->
            for (t in tables) {
                for (mixed in listOf(false, true)) {
                    val counts = DoubleArray(t.cap) { if (mixed) Random(it).nextInt(1, 50).toDouble() else 1.0 }
                    val old = ConcurrentHashMap<String, Double>().apply { for (i in 0 until t.cap) put(t.key(i), counts[i]) }
                    old["new"] = 1.0
                    var start = System.nanoTime()
                    old.replaceAll { _, c -> c / 2 }
                    old.values.removeIf { it < 0.5 }
                    val halving = ms(start)

                    val model = model(t, counts)
                    start = System.nanoTime()
                    t.learn(model)
                    val pass = ms(start)
                    if (warmUp == 1) {
                        Log.i(
                            TAG,
                            "${t.tag} at ${t.cap}, counts ${if (mixed) "mixed" else "equal"}: old halving %.1f ms, new pass %.1f ms"
                                .format(halving, pass),
                        )
                    }
                }
            }
        }
    }

    private fun model(t: Table, counts: DoubleArray): PersonalModel {
        val text = buildString {
            append("personal-model v1\n")
            for (i in counts.indices) append(t.tag).append('\t').append(t.key(i)).append('\t').append(counts[i]).append('\n')
        }
        return PersonalModel.load("ru", text.reader().buffered())
    }

    private fun ms(start: Long) = (System.nanoTime() - start) / 1e6

    private companion object {
        const val TAG = "CapBench"

        fun letters(i: Int): String = (3 downTo 0).map { 'a' + (i / pow26(it)) % 26 }.joinToString("")

        fun pow26(n: Int): Int = (1..n).fold(1) { acc, _ -> acc * 26 }
    }
}
