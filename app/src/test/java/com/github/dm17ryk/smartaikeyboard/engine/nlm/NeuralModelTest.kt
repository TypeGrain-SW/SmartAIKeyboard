package com.github.dm17ryk.smartaikeyboard.engine.nlm

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.exp

/**
 * The Kotlin model computes what the trained one does (#489): tools/nlm/export_nlm.py wrote, next to
 * each model, the SentencePiece ids of some lines and the next-piece top 5 of the quantized model
 * (numpy). Both must match here.
 */
class NeuralModelTest {
    private val languages = listOf("en", "ru", "he")

    private data class Fixture(val text: String, val ids: IntArray, val top: IntArray, val logProbs: FloatArray)

    private fun fixtures(lang: String): List<Fixture> =
        File(TestData.resourceDir, "nlm/fixtures_$lang.txt").readLines(Charsets.UTF_8).filter { it.isNotBlank() }.map { line ->
            val f = line.split('\t')
            fun ints(s: String) = s.split(' ').filter { it.isNotEmpty() }.map { it.toInt() }.toIntArray()
            Fixture(f[0], ints(f[1]), ints(f[2]), f[3].split(' ').map { it.toFloat() }.toFloatArray())
        }

    @Test
    fun `the tokenizer splits as SentencePiece does`() {
        for (lang in languages) {
            val tokenizer = TestData.neuralModel(lang).tokenizer
            for (f in fixtures(lang)) {
                assertArrayEquals("$lang '${f.text}'", f.ids, tokenizer.encode(f.text))
                assertEquals("$lang '${f.text}'", f.text, tokenizer.decode(f.ids))
            }
        }
    }

    @Test
    fun `the model predicts the next piece as the trained one`() {
        for (lang in languages) {
            val model = TestData.neuralModel(lang)
            for (f in fixtures(lang)) {
                val cache = model.newCache()
                val lp = model.logProbs(model.feed(cache, intArrayOf(PieceTokenizer.BOS) + f.ids)!!)
                for (k in f.top.indices) {
                    assertEquals("$lang '${f.text}' top $k", f.logProbs[k], lp[f.top[k]], 2e-3f)
                }
                val best = lp.indices.maxBy { lp[it] }
                assertTrue("$lang '${f.text}': best $best", lp[best] - f.logProbs[0] < 2e-3f)
            }
        }
    }

    @Test
    fun `the probabilities of the next piece add up to one`() {
        val model = TestData.neuralModel("en")
        val lp = model.logProbs(model.feed(model.newCache(), intArrayOf(PieceTokenizer.BOS))!!)
        assertEquals(1.0, lp.sumOf { exp(it.toDouble()) }, 1e-4)
    }

    @Test
    fun `a cache that follows a shared one computes what one cache does`() {
        val model = TestData.neuralModel("ru")
        val ids = intArrayOf(PieceTokenizer.BOS) + model.tokenizer.encode("я хочу пойти домой")
        val whole = model.feed(model.newCache(), ids)!!
        val shared = model.newCache()
        model.feed(shared, ids.copyOfRange(0, 3))
        val own = model.follow(shared, ids.size)
        val forked = model.feed(own, ids.copyOfRange(3, ids.size))!!
        for (i in whole.indices) assertEquals(whole[i], forked[i], 1e-4f)
        // A copy goes on alone: the original is left as it was.
        val copy = own.copy(1)
        model.step(copy, ids.last())
        assertEquals(ids.size, own.length)
        assertEquals(ids.size + 1, copy.length)
    }

    @Test
    fun `a file that is not a model is refused`() {
        for (bytes in listOf(ByteArray(0), "hello world".toByteArray(), byteArrayOf('T'.code.toByte(), 'G'.code.toByte(), 'N'.code.toByte(), 'L'.code.toByte(), 'M'.code.toByte(), 1, 0, 0))) {
            try {
                NeuralModel.parse(bytes)
                fail("parsed ${bytes.size} bytes")
            } catch (_: IOException) {
            }
        }
        val good = File(TestData.neuralAssetsDir, "nlm/en.nlm").readBytes()
        try {
            NeuralModel.parse(good.copyOf(good.size - 10))
            fail("parsed a cut file")
        } catch (_: IOException) {
        }
    }

    @Test
    fun `erf is exact enough for GELU`() {
        val known = mapOf(0f to 0.0, 0.5f to 0.5204998778, 1f to 0.8427007929, -1f to -0.8427007929, 2f to 0.9953222650, 3.5f to 0.9999992569)
        for ((x, e) in known) assertTrue("erf($x)", abs(NeuralModel.erf(x) - e) < 2e-7)
    }
}
