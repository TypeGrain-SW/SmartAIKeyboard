package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What a skin draws behind its keys (#494): a vertical blend from [top] to [bottom] (the same color for a
 * solid deck) with a [texture] in [ink] over it. [scaleDp] is the texture's size (line spacing, cell or
 * star spacing), [amount] (0..1) how strong it is, and [seed] picks a grain's or a starfield's own pattern.
 * [layers] are more textures over the first, in order (stars over a nebula); [glow] a soft light on the deck
 * and [frame] a line round it. [bed] is what it shows under each key, where the keys are (see [KeyBedDrawable]).
 * [newYear] draws snowflakes and fir branches over it all (#535).
 */
data class DeckLook(
    val top: Int,
    val bottom: Int = top,
    val texture: DeckTexture = DeckTexture.SOLID,
    val ink: Int = 0,
    val scaleDp: Float = 8f,
    val amount: Float = 0.5f,
    val seed: Int = 1,
    val layers: List<DeckLayer> = emptyList(),
    val glow: DeckGlow? = null,
    val frame: DeckFrame? = null,
    val bed: KeyBed? = null,
    /** A frame round the suggestion strip above the keys, on its own (#478): a HUD's readout. */
    val stripFrame: DeckFrame? = null,
    /** A New Year skin's snowflakes and fir branches over the deck (#535); null for none. */
    val newYear: NewYearDecor? = null,
    /** A key's light spilling over its neighbours, drawn over the keys (#609): a lit key in the dark. */
    val spill: DeckSpill? = null,
) {
    /** The deck's middle color, for what is drawn on a plain deck color (the strip, the panels). */
    val middle: Int get() = DeckTextures.mix(top, bottom, 0.5f)
}

/** One more texture over a deck (see [DeckLook.layers]), with its own [ink], size, strength and seed. */
data class DeckLayer(
    val texture: DeckTexture,
    val ink: Int,
    val scaleDp: Float = 8f,
    val amount: Float = 0.5f,
    val seed: Int = 1,
)

/**
 * A soft light of [color] on the deck, brightest at [x], [y] (shares of its width and height) and fading
 * out over [radius] (a share of its longer side): a nebula's glow, a lamp, a screen's hot spot.
 */
data class DeckGlow(val color: Int, val x: Float = 0.5f, val y: Float = 0.5f, val radius: Float = 0.6f)

/**
 * The light of [color] a lit key at [x], [y] (shares of the deck's width and height) spills over the keys
 * round it (#609), as light in the dark does: drawn over the keys, legends and all, so its alpha is low
 * enough for every legend under it to read. It is strongest just outside a [hole] round the key (a share of
 * [radius]), which keeps the key's own face clear, and fades out over [radius] (a share of the deck's longer side).
 */
data class DeckSpill(val color: Int, val x: Float, val y: Float, val radius: Float, val hole: Float = 0.15f) {
    /** How much of [color]'s alpha shows [d] from the middle (a share of [radius]): none in the hole, all just past it, none at the radius. */
    fun share(d: Float): Float {
        val peak = hole + RISE
        return when {
            d <= hole || d >= 1f -> 0f
            d < peak -> (d - hole) / RISE
            else -> { val t = 1f - (d - peak) / (1f - peak); t * t }
        }
    }

    private companion object {
        /** How far past the hole the light takes to come up full, a share of the radius. */
        const val RISE = 0.1f
    }
}

/** How a [DeckFrame] runs round the deck. */
enum class FrameStyle {
    /** A plain rounded line. */
    LINE,
    /** Cut corners, as a console panel. */
    CHAMFER,
    /** A line with notches cut in its long sides, as a sci-fi screen. */
    NOTCHED,
    /** Only the corners, as a viewfinder's brackets. */
    BRACKETS,
    /** A gently waving line, as a living membrane's edge. */
    WAVY,
    /** A faint chamfered line with ruler ticks along its bottom and bright corner brackets: a HUD readout (#478). */
    HUD,
    /**
     * A gently waving line along the top and the bottom only, beads strung on it, one on each crest and in
     * each trough: a calligrapher's border (#484).
     */
    BEADED,
    /** A straight line along the top edge only: a metal rail between the suggestions and the keys (#522). */
    TOP_RAIL,
    /** A straight line round the deck with square corners: a metal frame (#522). */
    SQUARE,
}

/**
 * A line of [color] round the deck, [insetDp] in from its edge and [widthDp] wide, glowing [glowDp] out when
 * more than 0: a screen's or a panel's frame. [fill] (ARGB, 0 for none) tints the deck inside a closed frame,
 * a lighter plate in its housing (#478); [marginDp] is room kept between the deck's edge and the keys, so the
 * frame shows round them instead of behind them.
 */
data class DeckFrame(
    val style: FrameStyle,
    val color: Int,
    val widthDp: Float = 1.5f,
    val insetDp: Float = 4f,
    val glowDp: Float = 0f,
    val fill: Int = 0,
    val marginDp: Int = 0,
)

/**
 * The textures a deck can have, generated in code (no image files). Each paints over the blend in [paint].
 * A new texture is a new entry here with its own [paint]; stored by name, so never rename one.
 */
enum class DeckTexture {
    SOLID { override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = Unit },
    GRADIENT { override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = Unit },

    /** Thin horizontal lines, [DeckLook.scaleDp] apart: a CRT screen. */
    SCANLINES {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val period = max(2, scalePx.toInt())
            val line = max(1, period / 3)
            for (y in 0 until h) {
                if (y % period >= line) continue
                for (x in 0 until w) DeckTextures.blendAt(px, y * w + x, look.ink, look.amount)
            }
        }
    },

    /** A square grid of thin lines, [DeckLook.scaleDp] apart, every fifth one stronger: graph paper, a blueprint. */
    GRID {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val period = max(3, scalePx.toInt())
            val major = period * MAJOR_EVERY
            for (y in 0 until h) for (x in 0 until w) {
                val strong = x % major == 0 || y % major == 0
                if (strong || x % period == 0 || y % period == 0) {
                    DeckTextures.blendAt(px, y * w + x, look.ink, if (strong) look.amount else look.amount * MINOR_SHARE)
                }
            }
        }
    },

    /** The edges of hexagonal cells [DeckLook.scaleDp] across. */
    HONEYCOMB {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val s = max(3f, scalePx) // a cell's circumradius
            val dx = SQRT3 * s
            val dy = 1.5f * s
            for (y in 0 until h) {
                val row = (y / dy).toInt()
                for (x in 0 until w) {
                    // The nearest and second nearest cell centres: the pixel is on an edge where they are about as far.
                    var d1 = Float.MAX_VALUE
                    var d2 = Float.MAX_VALUE
                    for (r in row - 1..row + 1) {
                        val off = if (r and 1 == 1) dx / 2f else 0f
                        val col = ((x - off) / dx).toInt()
                        for (c in col - 1..col + 1) {
                            val ex = x - (c * dx + off)
                            val ey = y - r * dy
                            val d = sqrt(ex * ex + ey * ey)
                            if (d < d1) { d2 = d1; d1 = d } else if (d < d2) d2 = d
                        }
                    }
                    if (d2 - d1 < EDGE_PX) DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * (1f - (d2 - d1) / EDGE_PX))
                }
            }
        }
    },

    /** Fine noise toward [DeckLook.ink], different in every pixel: brushed or cast metal, concrete. */
    GRAIN {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val rng = SeededRandom(look.seed)
            for (i in px.indices) DeckTextures.blendAt(px, i, look.ink, look.amount * rng.next())
        }
    },

    /** Small dots of [DeckLook.ink] scattered by the seed, about one per [DeckLook.scaleDp] square times 8: a starfield. */
    STARS {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val s = max(2f, scalePx)
            val count = (w * h / (s * s * STAR_SPACING)).toInt()
            val rng = SeededRandom(look.seed)
            repeat(count) {
                val cx = rng.next() * w
                val cy = rng.next() * h
                val r = s * (STAR_MIN + (STAR_MAX - STAR_MIN) * rng.next())
                val a = look.amount * (0.3f + 0.7f * rng.next())
                DeckTextures.disc(px, w, h, cx, cy, r, look.ink, a)
            }
        }
    },

    /**
     * Smooth cloudy noise toward [DeckLook.ink], its blotches [DeckLook.scaleDp] across with finer ones in
     * them: stone, worn paint, a nebula. With [DeckLook.amount] 1, the deck runs from the blend to the ink.
     */
    NOISE {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val s = max(2f, scalePx)
            for (y in 0 until h) for (x in 0 until w) {
                DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * DeckTextures.cloud(x / s, y / s, look.seed))
            }
        }
    },

    /** Round dots of [DeckLook.ink] in a staggered grid, [DeckLook.scaleDp] apart: polka dots, perforated metal. */
    DOTS {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val p = max(4f, scalePx)
            var row = 0
            var y = p / 2f
            while (y < h + p) {
                var x = if (row and 1 == 1) p else p / 2f
                while (x < w + p) { DeckTextures.disc(px, w, h, x, y, p * DOT_SHARE, look.ink, look.amount); x += p }
                y += p * SQRT3 / 2f
                row++
            }
        }
    },

    /** Circuit traces on a [DeckLook.scaleDp] grid: runs that bend at 45 degrees and end in round pads. */
    CIRCUIT {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val g = max(4f, scalePx)
            val rng = SeededRandom(look.seed)
            val line = max(1f, g / 10f)
            for (gy in 0..(h / g).toInt()) for (gx in 0..(w / g).toInt()) {
                if (rng.next() >= TRACE_CHANCE) continue
                var x = gx * g
                var y = gy * g
                val dir = if (rng.next() < 0.5f) 1f else -1f
                val run = 2 + (rng.next() * 4).toInt()
                DeckTextures.disc(px, w, h, x, y, line * 2f, look.ink, look.amount)
                DeckTextures.segment(px, w, h, x, y, x + run * g, y, line, look.ink, look.amount)
                x += run * g
                val bend = 1 + (rng.next() * 2).toInt()
                DeckTextures.segment(px, w, h, x, y, x + bend * g, y + dir * bend * g, line, look.ink, look.amount)
                x += bend * g; y += dir * bend * g
                DeckTextures.disc(px, w, h, x, y, line * 2.2f, look.ink, look.amount)
            }
        }
    },

    /** Small hearts of [DeckLook.ink] scattered by the seed, about [DeckLook.scaleDp] across. */
    HEARTS {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val s = max(4f, scalePx)
            val count = max(1, (w * h / (s * s * HEART_SPACING)).toInt())
            val rng = SeededRandom(look.seed)
            repeat(count) {
                val size = s * (0.6f + 0.4f * rng.next())
                DeckTextures.heart(px, w, h, rng.next() * w, rng.next() * h, size, look.ink, look.amount * (0.5f + 0.5f * rng.next()))
            }
        }
    },

    /** Glitter: bright specks of [DeckLook.ink], a few with a four-pointed glint, about one per [DeckLook.scaleDp] square. */
    GLITTER {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val s = max(2f, scalePx)
            val count = (w * h / (s * s)).toInt()
            val rng = SeededRandom(look.seed)
            repeat(count) {
                val cx = rng.next() * w
                val cy = rng.next() * h
                val a = look.amount * rng.next()
                DeckTextures.disc(px, w, h, cx, cy, 0.4f + rng.next() * s * 0.08f, look.ink, a)
                if (rng.next() < GLINT_CHANCE) {
                    val arm = s * (0.3f + 0.4f * rng.next())
                    DeckTextures.segment(px, w, h, cx - arm, cy, cx + arm, cy, 0.5f, look.ink, a * 0.8f)
                    DeckTextures.segment(px, w, h, cx, cy - arm, cx, cy + arm, 0.5f, look.ink, a * 0.8f)
                }
            }
        }
    },

    /** Long fine streaks along the deck, [DeckLook.scaleDp] tall: brushed metal. */
    BRUSHED {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val s = max(1f, scalePx)
            for (y in 0 until h) for (x in 0 until w) {
                val t = DeckTextures.noise(x / (s * STREAK), y / s * 4f, look.seed)
                DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * t)
            }
        }
    },

    /** Wood grain: wavy rings of [DeckLook.ink] [DeckLook.scaleDp] apart, along the deck. */
    WOOD {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val s = max(2f, scalePx)
            for (y in 0 until h) for (x in 0 until w) {
                val warp = DeckTextures.cloud(x / (s * 8f), y / (s * 2f), look.seed) * 3f
                val ring = 0.5f + 0.5f * sin((y / s + warp) * TAU)
                DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * ring * ring)
            }
        }
    },

    /** Old paper: cloudy stains of [DeckLook.ink] and edges burnt toward it, the burn [DeckLook.scaleDp] deep. */
    PARCHMENT {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val s = max(2f, scalePx)
            for (y in 0 until h) for (x in 0 until w) {
                val edge = min(min(x, w - 1 - x), min(y, h - 1 - y)) / (s * BURN_DEPTH)
                val burn = (1f - edge).coerceIn(0f, 1f)
                val stain = DeckTextures.cloud(x / (s * 3f), y / (s * 3f), look.seed) * STAIN_SHARE
                DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * (stain + burn * burn).coerceAtMost(1f))
            }
        }
    },

    /** Small hearts of [DeckLook.ink] in a staggered grid, [DeckLook.scaleDp] apart: a pattern of hearts (#124). */
    HEART_GRID {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val p = max(4f, scalePx)
            var row = 0
            var y = p * GRID_START
            while (y < h + p) {
                var x = p * GRID_START + if (row and 1 == 1) p / 2f else 0f
                while (x < w + p) { DeckTextures.heart(px, w, h, x, y, p * HEART_SHARE, look.ink, look.amount); x += p }
                y += p
                row++
            }
        }
    },

    /** Thin rings of [DeckLook.ink] up to [DeckLook.scaleDp] across, scattered by the seed: bubbles in a membrane (#483). */
    BUBBLES {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = DeckExtras.bubbles(px, w, h, look, scalePx)
    },

    /** Light through rippling water: thin bright lines of [DeckLook.ink], [DeckLook.scaleDp] apart give or take (#613). */
    CAUSTICS {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = BeautyDecks.caustics(px, w, h, look, scalePx)
    },

    /** Flowing silk, from the blend in its folds to [DeckLook.ink] on its crests, warm in between (#613). */
    SILK {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = BeautyDecks.silk(px, w, h, look, scalePx)
        override val broad: Boolean get() = true
    },

    /** A few soft diagonal sheens of [DeckLook.ink], their edges [DeckLook.scaleDp] soft: lacquer or glass (#613). */
    SHEEN {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = BeautyDecks.sheen(px, w, h, look, scalePx)
    },

    /** Water drops up to [DeckLook.scaleDp] in radius, with a rim, a shadow and a bright dot of [DeckLook.ink] (#613). */
    DROPS {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = BeautyDecks.drops(px, w, h, look, scalePx)
    },

    /** The deck darkened toward [DeckLook.ink] round its edges (#613). */
    VIGNETTE {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = BeautyDecks.vignette(px, w, h, look)
    },

    /** Halftone dots of [DeckLook.ink] in every other ray of a sunburst, [DeckLook.scaleDp] apart: a comic print (#610). */
    HALFTONE {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = RetroDecks.halftone(px, w, h, look, scalePx)
    },

    /** Crushed velvet, from the blend in its pile to [DeckLook.ink] where it catches the light (#610). */
    VELVET {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = RetroDecks.velvet(px, w, h, look, scalePx)
    },

    /** Satin in long soft folds, lit to [DeckLook.ink] on their crests (#610). */
    SATIN {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = RetroDecks.satin(px, w, h, look, scalePx)
    },

    /** Frost ferns of [DeckLook.ink] growing in from the corners and the bottom, about [DeckLook.scaleDp] long (#610). */
    FROST {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = RetroDecks.frost(px, w, h, look, scalePx)
    },

    /** Burl wood: a swirling figure of wavy rings in [DeckLook.ink], its blotches [DeckLook.scaleDp] across, with dark knots (#607). */
    BURL {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = CockpitDecks.burl(px, w, h, look, scalePx)
    },

    /** A teak deck: planks [DeckLook.scaleDp] wide down the deck, laid end to end, caulked in [DeckLook.ink] (#607). */
    TEAK {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = CockpitDecks.teak(px, w, h, look, scalePx)
    },

    /** Woven nylon: a fine plain weave with cloudy wear [DeckLook.scaleDp] across toward [DeckLook.ink] (#609). */
    WEAVE {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = FieldDecks.weave(px, w, h, look, scalePx)
    },

    /** A scuffed moulded case: mottling [DeckLook.scaleDp] across toward [DeckLook.ink] and short scratches (#609). */
    SCUFFS {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = FieldDecks.scuffs(px, w, h, look, scalePx)
    },

    /** Moss cushions with pine twigs (their bark [DeckLook.ink]) in the deck's corners, [DeckLook.scaleDp] their size (#609). */
    MOSS {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = FieldDecks.moss(px, w, h, look, scalePx)
    },

    /** Carbon fibre in a twill weave, its tows [DeckLook.scaleDp] wide and lit toward [DeckLook.ink] (#608). */
    CARBON {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = MotorDecks.carbon(px, w, h, look, scalePx)
    },

    /** Pebbled leather, its grains [DeckLook.scaleDp] across and creased toward [DeckLook.ink] (#608). */
    LEATHER {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = MotorDecks.leather(px, w, h, look, scalePx)
    };

    /** Paints the texture over [px] (a [w] x [h] ARGB image, already the blend), [scalePx] being [DeckLook.scaleDp] in pixels. */
    abstract fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float)

    /**
     * Whether its pattern is broad: bands a good part of a panel wide, with nothing sparse or thin in them
     * (silk's folds). A part of a panel does not show all of it, and its lightest patches are wide enough
     * to carry a whole line of text (see the panels' colors, DeckPanelColors).
     */
    open val broad: Boolean get() = false

    companion object {
        fun byName(name: String?): DeckTexture = entries.firstOrNull { it.name == name } ?: SOLID
        private const val SQRT3 = 1.7320508f
        private const val TAU = (2 * PI).toFloat()
        /** How wide a honeycomb edge is, in px of the difference between the two nearest centres. */
        private const val EDGE_PX = 1.6f
        private const val STAR_SPACING = 8f
        private const val STAR_MIN = 0.03f
        private const val STAR_MAX = 0.09f
        private const val MAJOR_EVERY = 5
        private const val MINOR_SHARE = 0.5f
        private const val DOT_SHARE = 0.18f
        private const val TRACE_CHANCE = 0.18f
        private const val HEART_SPACING = 6f
        private const val GLINT_CHANCE = 0.12f
        /** How much longer a brushed streak is than it is tall. */
        private const val STREAK = 40f
        private const val BURN_DEPTH = 4f
        private const val STAIN_SHARE = 0.45f
        /** A grid heart's size and the first one's place, as shares of the spacing. */
        private const val HEART_SHARE = 0.21f
        private const val GRID_START = 0.3f
    }
}
