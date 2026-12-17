package com.github.dm17ryk.smartaikeyboard.ui.letters

import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.SeededRandom
import java.util.Locale
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Our own made-up script for the glyph skin (#483, [com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle.RINGS]):
 * every letter is a ring with two to four marks in twelve places round it (a dash pointing in, a tick
 * across, or a chevron pointing out, by the place). Each letter of the Latin, Cyrillic and Hebrew alphabets
 * gets a set of places no other letter has, and one that differs from the letter before it in the alphabet
 * by at least [MIN_APART] places, so neighbours never look alike. A letter outside them gets its own set by
 * a hash. Capitals are drawn as their small letter (the real letter stands in the key's corner).
 *
 * Pure Kotlin: the sets are made once, the same on every phone and version.
 */
object RingGlyphs {
    /** The places round the ring, as on a clock. */
    const val SLOTS = 12
    /** How many places a pair of letters next to each other in an alphabet differ by, at least. */
    const val MIN_APART = 3
    private const val SALT = 483

    /** The alphabets in order: Latin, Cyrillic with ё, Hebrew with its final letters. */
    internal val ALPHABETS = listOf(
        "abcdefghijklmnopqrstuvwxyz",
        "абвгдеёжзийклмнопрстуфхцчшщъыьэюя",
        "אבגדהוזחטיכךלמםנןסעפףצץקרשת",
    )

    /** Each alphabet letter's places, as a bit mask (bit k for place k). */
    private val table: Map<Int, Int> by lazy { build() }
    private val alphabetSets: Set<Int> by lazy { table.values.toHashSet() }

    /**
     * The marks' reach and their middle, in glyph pixels (see [GlyphSkeletons.PX_PER_EM]) round the middle of
     * a capital. The key draws the glyph scaled to its own size, with a faint ring of its own (see
     * [StyledLegendView]), so the marks keep the mockup's proportions: strokes a sixth of the reach.
     */
    internal const val RADIUS = 80f
    internal const val CENTRE_Y = -50f
    private const val LINE = RADIUS / 6f
    private const val DOT_R = RADIUS * 0.1f

    /** The places of [letter] (a bit mask), or null when it is not a single letter (drawn as text then). */
    fun slots(letter: String): Int? {
        val cp = letterCode(letter) ?: return null
        return table[cp] ?: hashed(cp)
    }

    /** [letter] as a ring glyph, in glyph pixels round the middle of its baseline; null when it is not a letter. */
    fun shape(letter: String): GlyphShape? {
        val mask = slots(letter) ?: return null
        val lines = ArrayList<GlyphLine>()
        for (k in 0 until SLOTS) if (mask and (1 shl k) != 0) lines += mark(k)
        return GlyphShape(
            fills = emptyList(),
            discs = floatArrayOf(0f, CENTRE_Y, DOT_R),
            rings = FloatArray(0),
            ringWidth = 0f,
            lines = lines,
            lineWidth = LINE,
        )
    }

    /** The mark in place [k]: a dash pointing in, a tick across, or a chevron pointing out. */
    private fun mark(k: Int): GlyphLine {
        val a = (k * 30 - 90) * PI / 180.0
        val ca = cos(a).toFloat()
        val sa = sin(a).toFloat()
        // The direction across the ray.
        val tx = -sa
        val ty = ca
        fun x(r: Float, t: Float) = ca * r + tx * t
        fun y(r: Float, t: Float) = CENTRE_Y + sa * r + ty * t
        val r = RADIUS
        return when (k % 3) {
            0 -> GlyphLine(floatArrayOf(x(r * 0.38f, 0f), y(r * 0.38f, 0f), x(r, 0f), y(r, 0f)), closed = false)
            1 -> GlyphLine(floatArrayOf(x(r * 0.82f, -r * 0.34f), y(r * 0.82f, -r * 0.34f), x(r * 0.82f, r * 0.34f), y(r * 0.82f, r * 0.34f)), closed = false)
            else -> GlyphLine(
                floatArrayOf(
                    x(r * 0.5f, -r * 0.26f), y(r * 0.5f, -r * 0.26f),
                    x(r * 0.95f, 0f), y(r * 0.95f, 0f),
                    x(r * 0.5f, r * 0.26f), y(r * 0.5f, r * 0.26f),
                ),
                closed = false,
            )
        }
    }

    /** [letter]'s small letter's code point when it is one letter, else null. */
    private fun letterCode(letter: String): Int? {
        if (letter.isEmpty() || letter.codePointCount(0, letter.length) != 1) return null
        val cp = letter.lowercase(Locale.ROOT).let { if (it.codePointCount(0, it.length) == 1) it.codePointAt(0) else letter.codePointAt(0) }
        return cp.takeIf { Character.isLetter(it) }
    }

    /** A set of 2 to 4 places drawn by [cp] and [salt]. */
    private fun draw(cp: Int, salt: Int): Int {
        val crc = CRC32().apply { update("$cp:$SALT:$salt".toByteArray(Charsets.UTF_8)) }.value
        val rng = SeededRandom(crc.toInt())
        val n = 2 + (crc % 3).toInt()
        var mask = 0
        while (Integer.bitCount(mask) < n) mask = mask or (1 shl (rng.next() * SLOTS).toInt().coerceAtMost(SLOTS - 1))
        return mask
    }

    private fun build(): Map<Int, Int> {
        val out = HashMap<Int, Int>()
        val taken = HashSet<Int>()
        for (alphabet in ALPHABETS) {
            var before = 0
            var i = 0
            while (i < alphabet.length) {
                val cp = alphabet.codePointAt(i)
                i += Character.charCount(cp)
                var salt = 0
                var mask: Int
                do {
                    mask = draw(cp, salt++)
                } while (mask in taken || (before != 0 && Integer.bitCount(mask xor before) < MIN_APART))
                out[cp] = mask
                taken += mask
                before = mask
            }
        }
        return out
    }

    /** A letter outside the alphabets: its own set by a hash, never one an alphabet letter has. */
    private fun hashed(cp: Int): Int {
        val used = alphabetSets
        var salt = 0
        var mask: Int
        do mask = draw(cp, salt++) while (mask in used)
        return mask
    }
}
