package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** The deck textures of #609: woven nylon, a scuffed case, and moss with pine twigs in the corners. */
internal object FieldDecks {
    private const val TAU = (2 * PI).toFloat()

    /**
     * Woven nylon ([DeckTexture.WEAVE]): a fine plain weave, blotched with cloudy wear [scalePx] across and a
     * finer grain, toward [DeckLook.ink]. Generic fabric, no pattern of any kind printed on it.
     */
    fun weave(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val s = max(4f, scalePx)
        val thread = max(1.2f, s * THREAD)
        for (y in 0 until h) for (x in 0 until w) {
            val woven = 0.5f + 0.5f * sin(TAU * x / thread) * sin(TAU * y / thread)
            val wear = DeckTextures.cloud(x / s, y / s, look.seed)
            val grain = DeckTextures.noise(x / (s * FINE), y / (s * FINE), look.seed + 1)
            DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * (WEAVE_SHARE * woven + WEAR_SHARE * wear + GRAIN_SHARE * grain))
        }
    }

    /**
     * A moulded case, scuffed ([DeckTexture.SCUFFS]): cloudy mottling [scalePx] across toward [DeckLook.ink],
     * and short straight scratches here and there, most in the ink, some darker.
     */
    fun scuffs(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val s = max(4f, scalePx)
        for (y in 0 until h) for (x in 0 until w) {
            DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * DeckTextures.cloud(x / s, y / s, look.seed))
        }
        val rng = SeededRandom(look.seed + 1)
        val dark = DeckTextures.mix(look.bottom, BLACK, SCRATCH_DARK)
        val count = max(1, (w * h / (s * s * SCRATCH_SPACING)).toInt())
        repeat(count) {
            val x = rng.next() * w
            val y = rng.next() * h
            val a = (rng.next() - 0.5f) + if (rng.next() < 0.5f) PI.toFloat() else 0f
            val len = s * (SCRATCH_MIN + (SCRATCH_MAX - SCRATCH_MIN) * rng.next())
            val ink = if (rng.next() < SCRATCH_LIGHT) look.ink else dark
            DeckTextures.segment(px, w, h, x, y, x + cos(a) * len, y + sin(a) * len, SCRATCH_HALF, ink, look.amount * SCRATCH_ALPHA)
        }
    }

    /**
     * Moss in the corners ([DeckTexture.MOSS]): a cushion of small round tufts in four greens in each corner and
     * one low in the middle, lit on top, each on a soft shadow with a pine twig or two reaching out from under
     * it. [scalePx] is a dp in px of the cushions' sizes (1 dp in [DeckLook.scaleDp] is the mockup's size);
     * [DeckLook.ink] is the twigs' bark.
     */
    fun moss(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val u = max(0.5f, scalePx)
        val rng = SeededRandom(look.seed)
        for (c in CUSHIONS) {
            val cx = c[0] * w + c[2] * u
            val cy = c[1] * h + c[3] * u
            cushion(px, w, h, cx, cy, c[4] * u, c[5] * u, c[6], c[7].toInt(), look.ink, u, rng)
        }
    }

    private fun cushion(
        px: IntArray, w: Int, h: Int, cx: Float, cy: Float, rx: Float, ry: Float,
        aim: Float, twigs: Int, bark: Int, u: Float, rng: SeededRandom,
    ) {
        // Its shadow: soft discs, darkest in the middle.
        for (i in SHADOW_RINGS downTo 1) {
            val k = i / SHADOW_RINGS.toFloat()
            oval(px, w, h, cx, cy + SHADOW_DROP * u, rx * (0.6f + 0.5f * k), ry * (0.6f + 0.5f * k), SHADOW, SHADOW_ALPHA / SHADOW_RINGS)
        }
        // Twigs under the moss, reaching out toward the deck.
        repeat(twigs) {
            val a = aim + (rng.next() - 0.5f) * TWIG_SPREAD
            val sx = cx + cos(a) * rx * TWIG_ROOT
            val sy = cy + sin(a) * ry * TWIG_ROOT
            twig(px, w, h, sx, sy, a, max(rx, ry) * (TWIG_MIN + (TWIG_MAX - TWIG_MIN) * rng.next()), bark, u, rng)
        }
        // The tufts: lighter toward the middle and on the top half, as lit from above.
        val n = (rx * ry / (u * u * TUFT_AREA)).toInt()
        repeat(n) {
            val a = rng.next() * TAU
            val t = rng.next().pow(TUFT_SPREAD)
            val x = cx + cos(a) * rx * t
            val y = cy + sin(a) * ry * t
            val r = u * (TUFT_MIN + (TUFT_MAX - TUFT_MIN) * rng.next()) * (1.2f - 0.45f * t)
            val light = (1f - t) * 1.6f + (if (sin(a) < 0f) 0.6f else 0f) + rng.next() * 2f
            DeckTextures.disc(px, w, h, x, y, r, MOSS[min(MOSS.size - 1, light.toInt())], 1f)
        }
        // Bright tips.
        repeat(n / TIP_EVERY) {
            val a = rng.next() * TAU
            val t = rng.next().pow(TIP_SPREAD) * 0.9f
            DeckTextures.disc(px, w, h, cx + cos(a) * rx * t, cy + sin(a) * ry * t, u * (0.3f + 0.3f * rng.next()), TIP, 0.9f)
        }
    }

    /** A pine twig from [x], [y] toward angle [a], [length] long: a stem with paired needles shortening to its tip. */
    private fun twig(px: IntArray, w: Int, h: Int, x: Float, y: Float, a: Float, length: Float, bark: Int, u: Float, rng: SeededRandom) {
        val ex = x + cos(a) * length
        val ey = y + sin(a) * length
        DeckTextures.segment(px, w, h, x, y, ex, ey, u * STEM_HALF, bark, 1f)
        for (i in 1 until NEEDLE_PAIRS) {
            val t = i / NEEDLE_PAIRS.toFloat()
            val nx = x + (ex - x) * t
            val ny = y + (ey - y) * t
            val nl = u * NEEDLE * (1.05f - 0.6f * t)
            val ink = if (rng.next() < NEEDLE_GREEN) NEEDLE_INK else DRY_NEEDLE
            for (side in intArrayOf(-1, 1)) {
                val b = a + side * NEEDLE_ANGLE
                DeckTextures.segment(px, w, h, nx, ny, nx + cos(b) * nl, ny + sin(b) * nl, u * NEEDLE_HALF, ink, 1f)
            }
        }
    }

    /** A soft-edged oval of [ink] at [share] of its alpha. */
    private fun oval(px: IntArray, w: Int, h: Int, cx: Float, cy: Float, rx: Float, ry: Float, ink: Int, share: Float) {
        val x0 = max(0, (cx - rx - 1f).toInt()); val x1 = min(w - 1, (cx + rx + 1f).toInt())
        val y0 = max(0, (cy - ry - 1f).toInt()); val y1 = min(h - 1, (cy + ry + 1f).toInt())
        for (y in y0..y1) for (x in x0..x1) {
            val dx = (x + 0.5f - cx) / rx
            val dy = (y + 0.5f - cy) / ry
            val d = dx * dx + dy * dy
            if (d < 1f) DeckTextures.blendAt(px, y * w + x, ink, share * (1f - d))
        }
    }

    // Weave: a thread as a share of the wear's size; the weave's, the wear's and the grain's shares.
    private const val THREAD = 0.032f
    private const val FINE = 0.06f
    private const val WEAVE_SHARE = 0.25f
    private const val WEAR_SHARE = 0.5f
    private const val GRAIN_SHARE = 0.25f

    // Scuffs: about one per this many mottling squares; their lengths in mottling sizes, half width in px.
    private const val SCRATCH_SPACING = 2.5f
    private const val SCRATCH_MIN = 0.16f
    private const val SCRATCH_MAX = 0.6f
    private const val SCRATCH_HALF = 0.5f
    private const val SCRATCH_ALPHA = 0.3f
    private const val SCRATCH_LIGHT = 0.65f
    private const val SCRATCH_DARK = 0.45f
    private const val BLACK = 0xFF000000.toInt()

    /**
     * The cushions: where (shares of the deck's width and height, then dp off that), their half width and
     * height in dp, the way their twigs reach (radians, 0 right, clockwise) and how many twigs.
     */
    private val CUSHIONS = arrayOf(
        floatArrayOf(0f, 0f, -4f, -6f, 30f, 14f, 0.6f, 1f),
        floatArrayOf(1f, 0f, 4f, -6f, 24f, 12f, 2.54f, 1f),
        floatArrayOf(0f, 1f, -5f, 4f, 52f, 22f, -0.7f, 2f),
        floatArrayOf(1f, 1f, 5f, 5f, 56f, 21f, 3.84f, 2f),
        floatArrayOf(0.48f, 1f, 0f, 7f, 40f, 11f, -0.1f, 1f),
    )
    private const val SHADOW = 0xFF000000.toInt()
    private const val SHADOW_RINGS = 4
    private const val SHADOW_ALPHA = 0.6f
    private const val SHADOW_DROP = 2f
    /** The tufts: about one per this many square dp of the cushion, their radius range in dp, how they gather. */
    private const val TUFT_AREA = 0.8f
    private const val TUFT_MIN = 0.75f
    private const val TUFT_MAX = 1.75f
    private const val TUFT_SPREAD = 0.55f
    private const val TIP_EVERY = 6
    private const val TIP_SPREAD = 0.8f
    /** Moss greens from shade to light, and the bright tips. */
    private val MOSS = intArrayOf(0xFF263612.toInt(), 0xFF3A5218.toInt(), 0xFF547020.toInt(), 0xFF768E2C.toInt(), 0xFF9CAA40.toInt())
    private const val TIP = 0xFFC4CE60.toInt()
    /** Twigs: their root inside the cushion, spread, length in the cushion's radius, stem and needles in dp. */
    private const val TWIG_ROOT = 0.4f
    private const val TWIG_SPREAD = 1.4f
    private const val TWIG_MIN = 0.95f
    private const val TWIG_MAX = 1.25f
    private const val STEM_HALF = 0.3f
    private const val NEEDLE_PAIRS = 16
    private const val NEEDLE = 5f
    private const val NEEDLE_HALF = 0.27f
    private const val NEEDLE_ANGLE = 0.9f
    private const val NEEDLE_GREEN = 0.85f
    private const val NEEDLE_INK = 0xFF22461E.toInt()
    private const val DRY_NEEDLE = 0xFF7C602C.toInt()
}
