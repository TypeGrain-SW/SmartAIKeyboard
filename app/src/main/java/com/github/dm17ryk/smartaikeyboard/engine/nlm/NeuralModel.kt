package com.github.dm17ryk.smartaikeyboard.engine.nlm

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * A tiny causal transformer language model over SentencePiece pieces (#489), read from the file
 * tools/nlm/export_nlm.py writes. Pure Kotlin: no native library, and the unit tests run the
 * code the phone runs.
 *
 * Pre-LN GPT: token + learned position embeddings, [layers] blocks of attention and a GELU
 * feed-forward, a final LayerNorm, and logits from the token embedding (tied). Linear weights stay
 * int8 in memory with one float scale per output row (about 5 MB for the 5M-parameter model).
 *
 * Thread-safe: the weights are read only; each caller owns its [Cache].
 */
class NeuralModel private constructor(
    val vocab: Int,
    val dim: Int,
    val layers: Int,
    val heads: Int,
    val ff: Int,
    val maxLen: Int,
    val tokenizer: PieceTokenizer,
    private val tok: QMatrix,
    private val pos: FloatArray,
    private val blocks: Array<Block>,
    private val lnOut: Norm,
) {
    private val headDim = dim / heads

    /** Keys and values of the tokens seen so far; [parent] holds an earlier, shared part. */
    class Cache internal constructor(
        layers: Int,
        private val dim: Int,
        val capacity: Int,
        val parent: Cache? = null,
        /** How many of [parent]'s tokens this cache follows. */
        val parentLength: Int = 0,
    ) {
        internal val keys = Array(layers) { FloatArray(capacity * dim) }
        internal val values = Array(layers) { FloatArray(capacity * dim) }

        /** Tokens in this cache (not counting the parent's). */
        var size = 0
            internal set

        /** Position of the next token. */
        val length: Int get() = parentLength + size

        /** A copy that can go on without changing this one (a beam forks). */
        fun copy(extra: Int): Cache {
            val c = Cache(keys.size, dim, size + extra, parent, parentLength)
            for (l in keys.indices) {
                System.arraycopy(keys[l], 0, c.keys[l], 0, size * dim)
                System.arraycopy(values[l], 0, c.values[l], 0, size * dim)
            }
            c.size = size
            return c
        }
    }

    /** An empty cache for up to [capacity] tokens. */
    fun newCache(capacity: Int = maxLen): Cache = Cache(layers, dim, capacity)

    /** A cache that continues [parent] (all its tokens) with up to [capacity] more. */
    fun follow(parent: Cache, capacity: Int): Cache {
        require(parent.parent == null) { "only one level of sharing" }
        return Cache(layers, dim, capacity, parent, parent.size)
    }

    /**
     * Feeds [token] at the cache's next position and returns the final hidden state (size [dim]);
     * [logProbs] turns it into the next token's log-probabilities.
     */
    fun step(cache: Cache, token: Int): FloatArray {
        val p = cache.length
        require(p < maxLen) { "context longer than the model's $maxLen positions" }
        require(cache.size < cache.capacity) { "cache full" }
        val x = FloatArray(dim)
        tok.row(token, x)
        for (i in 0 until dim) x[i] += pos[p * dim + i]
        val h = FloatArray(dim)
        val qkv = FloatArray(3 * dim)
        val att = FloatArray(dim)
        val tmp = FloatArray(dim)
        val f = FloatArray(ff)
        val slot = cache.size
        for (l in 0 until layers) {
            val b = blocks[l]
            b.ln1.apply(x, h)
            b.qkv.times(h, qkv, b.qkvBias)
            System.arraycopy(qkv, dim, cache.keys[l], slot * dim, dim)
            System.arraycopy(qkv, 2 * dim, cache.values[l], slot * dim, dim)
            attend(cache, l, qkv, slot, att)
            b.proj.times(att, tmp, b.projBias)
            for (i in 0 until dim) x[i] += tmp[i]
            b.ln2.apply(x, h)
            b.fc1.times(h, f, b.fc1Bias)
            for (i in 0 until ff) f[i] = gelu(f[i])
            b.fc2.times(f, tmp, b.fc2Bias)
            for (i in 0 until dim) x[i] += tmp[i]
        }
        cache.size = slot + 1
        lnOut.apply(x, h)
        return h
    }

    /** Feeds every token of [tokens]; the hidden state after the last one (null when empty). */
    fun feed(cache: Cache, tokens: IntArray): FloatArray? {
        var h: FloatArray? = null
        for (t in tokens) h = step(cache, t)
        return h
    }

    /** Next-token log-probabilities from a hidden state [step] returned. */
    fun logProbs(hidden: FloatArray): FloatArray {
        val logits = FloatArray(vocab)
        tok.times(hidden, logits, null)
        var max = Float.NEGATIVE_INFINITY
        for (v in logits) if (v > max) max = v
        var sum = 0.0
        for (v in logits) sum += exp((v - max).toDouble())
        val norm = max + ln(sum).toFloat()
        for (i in logits.indices) logits[i] -= norm
        return logits
    }

    private fun attend(cache: Cache, layer: Int, qkv: FloatArray, slot: Int, out: FloatArray) {
        val parent = cache.parent
        val n0 = cache.parentLength
        val n = n0 + slot + 1
        val scores = FloatArray(n)
        val scale = 1f / sqrt(headDim.toFloat())
        for (hd in 0 until heads) {
            val o = hd * headDim
            var max = Float.NEGATIVE_INFINITY
            for (j in 0 until n) {
                val keys = if (j < n0) parent!!.keys[layer] else cache.keys[layer]
                val base = (if (j < n0) j else j - n0) * dim + o
                var s = 0f
                for (i in 0 until headDim) s += qkv[o + i] * keys[base + i]
                s *= scale
                scores[j] = s
                if (s > max) max = s
            }
            var sum = 0f
            for (j in 0 until n) {
                val e = exp(scores[j] - max)
                scores[j] = e
                sum += e
            }
            for (i in 0 until headDim) out[o + i] = 0f
            for (j in 0 until n) {
                val values = if (j < n0) parent!!.values[layer] else cache.values[layer]
                val base = (if (j < n0) j else j - n0) * dim + o
                val w = scores[j] / sum
                for (i in 0 until headDim) out[o + i] += w * values[base + i]
            }
        }
    }

    /** Rows of int8 weights, each with its own scale: [rows] x [cols], row-major. */
    internal class QMatrix(
        private val data: ByteArray,
        private val offset: Int,
        val rows: Int,
        val cols: Int,
        private val scale: FloatArray,
    ) {
        /** out[r] = scale[r] * (row r . x) + bias[r]. */
        fun times(x: FloatArray, out: FloatArray, bias: FloatArray?) {
            for (r in 0 until rows) {
                var base = offset + r * cols
                val end = base + cols
                var s0 = 0f
                var s1 = 0f
                var s2 = 0f
                var s3 = 0f
                var c = 0
                while (base + 3 < end) {
                    s0 += x[c] * data[base]
                    s1 += x[c + 1] * data[base + 1]
                    s2 += x[c + 2] * data[base + 2]
                    s3 += x[c + 3] * data[base + 3]
                    base += 4
                    c += 4
                }
                while (base < end) {
                    s0 += x[c++] * data[base++]
                }
                out[r] = (s0 + s1 + s2 + s3) * scale[r] + (bias?.get(r) ?: 0f)
            }
        }

        /** Row [r] as floats (the embedding of token r). */
        fun row(r: Int, out: FloatArray) {
            val base = offset + r * cols
            val s = scale[r]
            for (c in 0 until cols) out[c] = data[base + c] * s
        }
    }

    internal class Norm(private val weight: FloatArray, private val bias: FloatArray) {
        fun apply(x: FloatArray, out: FloatArray) {
            val n = x.size
            var mean = 0f
            for (v in x) mean += v
            mean /= n
            var variance = 0f
            for (v in x) variance += (v - mean) * (v - mean)
            variance /= n
            val inv = 1f / sqrt(variance + EPS)
            for (i in 0 until n) out[i] = (x[i] - mean) * inv * weight[i] + bias[i]
        }
    }

    internal class Block(
        val ln1: Norm,
        val qkv: QMatrix,
        val qkvBias: FloatArray,
        val proj: QMatrix,
        val projBias: FloatArray,
        val ln2: Norm,
        val fc1: QMatrix,
        val fc1Bias: FloatArray,
        val fc2: QMatrix,
        val fc2Bias: FloatArray,
    )

    companion object {
        private val MAGIC = byteArrayOf('T'.code.toByte(), 'G'.code.toByte(), 'N'.code.toByte(), 'L'.code.toByte(), 'M'.code.toByte(), 1)
        private const val EPS = 1e-5f
        private const val MAX_VOCAB = 1 shl 18
        private const val MAX_DIM = 2048
        private const val MAX_LAYERS = 64
        private const val MAX_LEN = 4096

        /** Reads a model file; throws [IOException] when it is not one. */
        fun read(input: InputStream): NeuralModel = parse(input.readBytes())

        fun parse(bytes: ByteArray): NeuralModel {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (bytes.size < MAGIC.size) throw IOException("not a Typegrain neural model")
            for (m in MAGIC) if (buf.get() != m) throw IOException("not a Typegrain neural model")
            try {
                return parseBody(bytes, buf)
            } catch (e: RuntimeException) {
                throw IOException("broken neural model", e)
            }
        }

        private fun parseBody(bytes: ByteArray, buf: ByteBuffer): NeuralModel {
            val vocab = buf.int
            val dim = buf.int
            val layers = buf.int
            val heads = buf.int
            val ff = buf.int
            val maxLen = buf.int
            if (vocab !in 1..MAX_VOCAB || dim !in 1..MAX_DIM || layers !in 1..MAX_LAYERS || heads !in 1..dim ||
                dim % heads != 0 || ff !in 1..4 * MAX_DIM || maxLen !in 1..MAX_LEN
            ) {
                throw IOException("bad neural model shape")
            }
            // The weights alone (int8 matrices): a file shorter than them is cut, and is not read.
            val weights = vocab.toLong() * dim + layers.toLong() * (4L * dim * dim + 2L * dim * ff)
            if (weights > bytes.size) throw IOException("neural model is cut")
            val n = buf.int
            if (n != vocab) throw IOException("tokenizer and model disagree")
            val pieces = Array(n) { "" }
            val scores = FloatArray(n)
            val types = ByteArray(n)
            for (i in 0 until n) {
                val len = buf.short.toInt() and 0xFFFF
                pieces[i] = String(bytes, buf.position(), len, Charsets.UTF_8)
                buf.position(buf.position() + len)
                scores[i] = buf.float
                types[i] = buf.get()
            }
            fun floats(count: Int) = FloatArray(count).also { buf.asFloatBuffer().get(it); buf.position(buf.position() + 4 * count) }
            fun qmat(rows: Int, cols: Int): QMatrix {
                val at = buf.position()
                buf.position(at + rows * cols)
                return QMatrix(bytes, at, rows, cols, floats(rows))
            }
            fun norm() = Norm(floats(dim), floats(dim))
            val tok = qmat(vocab, dim)
            val pos = floats(maxLen * dim)
            val blocks = Array(layers) {
                val ln1 = norm()
                val qkv = qmat(3 * dim, dim)
                val qkvBias = floats(3 * dim)
                val proj = qmat(dim, dim)
                val projBias = floats(dim)
                val ln2 = norm()
                val fc1 = qmat(ff, dim)
                val fc1Bias = floats(ff)
                val fc2 = qmat(dim, ff)
                val fc2Bias = floats(dim)
                Block(ln1, qkv, qkvBias, proj, projBias, ln2, fc1, fc1Bias, fc2, fc2Bias)
            }
            val lnOut = norm()
            val end = ByteArray(3).also { buf.get(it) }
            if (String(end, Charsets.US_ASCII) != "END" || buf.hasRemaining()) throw IOException("neural model has a bad end")
            return NeuralModel(vocab, dim, layers, heads, ff, maxLen, PieceTokenizer(pieces, scores, types), tok, pos, blocks, lnOut)
        }

        /** Exact GELU, 0.5 x (1 + erf(x / sqrt 2)), as PyTorch's default. */
        internal fun gelu(x: Float): Float = 0.5f * x * (1f + erf(x / 1.4142135f))

        /** erf with an absolute error below 1.2e-7 (Numerical Recipes erfc, Chebyshev fit). */
        internal fun erf(x: Float): Float {
            val z = abs(x.toDouble())
            val t = 1.0 / (1.0 + 0.5 * z)
            val r = t * exp(
                -z * z - 1.26551223 + t * (1.00002368 + t * (0.37409196 + t * (0.09678418 + t * (-0.18628806 +
                    t * (0.27886807 + t * (-1.13520398 + t * (1.48851587 + t * (-0.82215223 + t * 0.17087277)))))))),
            )
            val e = 1.0 - r
            return (if (x >= 0) e else -e).toFloat()
        }
    }
}
