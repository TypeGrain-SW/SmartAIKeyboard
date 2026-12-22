package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Relief for #516 in the references' 3 px/dp coordinates. The range of light and shade narrows
 * on the writing surface, so a bright fleck or dark pit cannot swallow a stroke. The shoulders
 * retain the full range. The painter shares samples across keys of about the same size.
 */
internal object MaterialTextures {
    fun render(material: CapEffect.Material, w: Int, h: Int, seed: Int): IntArray {
        val px = IntArray(w * h)
        val rng = SeededRandom(seed)
        val tilt = (rng.next() - 0.5f) * 0.72f
        val step = 1.22f + rng.next() * 0.35f
        val offset = (rng.next() - 0.5f) * 0.24f
        val fired = (rng.next() - 0.5f) * 37f
        val pitch = when (material.finish) {
            Finish.STEEL -> 11
            Finish.COPPER -> 13
            Finish.VERDIGRIS -> 15
            else -> 0
        }
        val strikes = if (pitch > 0) hammer(w, h, pitch, rng) else null
        val base = material.face
        for (y in 0 until h) for (x in 0 until w) {
            val dx = min(x, w - 1 - x)
            val dy = min(y, h - 1 - y)
            val edge = min(dx, dy)
            val shoulder = (1f - edge / min(12f, min(w, h) * 0.12f)).coerceAtLeast(0f)
            val grain = rng.next() * 2 - 1
            val cloud = DeckTextures.cloud(x / 25f, y / 25f, seed) * 2 - 1
            val index = y * w + x
            px[index] = when (material.finish) {
                Finish.BRICK -> {
                    val pit = DeckTextures.noise(x / 2.5f, y / 2.5f, seed)
                    val sand = when {
                        pit < 0.095f -> -36f
                        grain > 0.95f -> 49f
                        else -> 0f
                    }
                    val kiln = (56 + 44 * cloud) * exp(-edge / 7f)
                    val v = 36 * cloud + 19 * grain + 40 * (DeckTextures.noise(x / 6f, y / 6f, seed) - 0.5f) + sand - kiln
                    if (material.enter) tint(base, v) else tint(base, v + fired - 24, (v + fired) * 0.86f - 25, (v + fired) * 0.73f - 20)
                }
                Finish.LIMESTONE -> {
                    val phase = (x + y * tilt + cloud * 1.9f) * step
                    val cuts = (sin(phase) - 0.38f * sin(2 * phase)) *
                        (DeckTextures.noise(x / 15f, y / 15f, seed) * 2 - 0.5f).coerceIn(0f, 1f)
                    val holes = (0.36f - 2 * DeckTextures.noise(x / 3f, y / 3f, seed)).coerceAtLeast(0f)
                    val v = fired * 0.55f + cloud * 31 + cuts * 22 + grain * 12 - holes * 130 - 25 * exp(-edge / 5f)
                    tint(base, v * 0.81f, v, v * 1.12f)
                }
                Finish.ANDESITE -> {
                    // Round the shoulder toward the joint. Upper and left edges catch the light.
                    val roll = (if (x < w / 2) 34f else -74f) * exp(-dx / 12f) +
                        (if (y < h / 2) 42f else -86f) * exp(-dy / 12f)
                    val v = 7 + fired * 0.45f + 33 * cloud + 22 * grain + roll - 9f * y / h
                    tint(base, v.coerceAtMost(17f + shoulder * 32))
                }
                Finish.COPPER, Finish.STEEL, Finish.VERDIGRIS -> {
                    val dents = checkNotNull(strikes)
                    val depth = dents[index]
                    val gx = (dents[if (x == w - 1) index else index + 1] - dents[if (x == 0) index else index - 1]) * pitch / 2
                    val gy = (dents[if (y == h - 1) index else index + w] - dents[if (y == 0) index else index - w]) * pitch / 2
                    val slope = -0.65f * gx - 0.88f * gy
                    val glint = bell((slope - 0.85f) / 0.32f) * bell((gx - gy) * 0.86f)
                    val light = reflection(x, y, w, h, offset)
                    when (material.finish) {
                        Finish.STEEL -> {
                            val v = 26 * light + 16 * cloud + 11 * grain + 29 * slope + 41 * glint - 12 * depth
                            tint(base, v.coerceAtMost(35f + shoulder * 38))
                        }
                        Finish.COPPER -> {
                            val polish = 1f - 0.62f * bell((x - w / 2) / 36f) * bell((y - h / 2) / 31f)
                            val v = 32 * light + 12 * cloud + 7 * grain + (39 * slope + 72 * glint) * polish -
                                17 * depth - 75 * exp(-edge / 5f)
                            // Compress the shadows instead of clipping them to a flat colour.
                            val tone = if (v > 0) v * 0.88f - 3 else 29 * exp(v / 40) - 32 - shoulder * 55
                            tint(base, tone * 0.89f, tone, tone * 0.94f + 7)
                        }
                        else -> {
                            // Water collects both in the hammer marks and at the edge. Enter is all patina.
                            val corrosion = 0.78f * cloud + 0.46f * (2 * DeckTextures.cloud(x / 6f, y / 6f, seed + 1) - 1) + 0.16f * grain
                            val pool = 1.62f * exp(-edge / 12f) + 0.52f * depth + corrosion
                            val wear = if (material.enter) 1f else ((pool - 0.57f) * 2.3f).coerceIn(0f, 1f)
                            val copper = 24 * light + 23 * slope + 43 * glint + 24 * corrosion + 9 * grain - 42 * pool.coerceIn(0f, 1f)
                            val green = 46 * corrosion + 22 * grain + 9 * slope - 50 * exp(-edge / 6f)
                            val salt = tint(0xFF35988A.toInt(), green * 0.76f + 11)
                            val metal = tint(0xFFD17A42.toInt(), copper * 0.9f + 17)
                            val exposed = DeckTextures.mix(metal, salt, wear)
                            // Brighten the blend too. Equally bright red and green can mix to a darker brown.
                            val floor = DeckTextures.mix(0xFFCA6F40.toInt(), 0xFF35988A.toInt(), wear)
                            brighten(exposed, floor, shoulder, 6 + 5 * grain + 5 * slope)
                        }
                    }
                }
                Finish.BRONZE -> {
                    val pit = (0.42f - 2 * DeckTextures.noise(x / 2f, y / 2f, seed)).coerceIn(0f, 0.33f)
                    val rim = bell((edge - 6) / 1.5f) - 0.6f * bell((edge - 8) / 2f)
                    val light = 28 * cloud + 19 * grain + 21 * reflection(x, y, w, h, offset) - 102 * pit + 42 * rim - 22f * y / h
                    val v = light.coerceAtMost(22f + shoulder * 45)
                    tint(base, v * 1.28f, v * 0.98f, v * 0.61f)
                }
                Finish.BRASS -> {
                    val brushing = DeckTextures.noise(x / 22f, y.toFloat(), seed) - 0.5f
                    val v = 46 * reflection(x, y, w, h, offset) + brushing * 32 + grain * 6 - 29 * exp(-edge / 6f) + 5 * cloud
                    tint(base, v, v * 1.05f, v * 1.48f)
                }
            }
        }
        return px
    }

    /** Overlapping ball-peen strikes, each an elliptical bowl. Soften the joins before lighting. */
    private fun hammer(w: Int, h: Int, pitch: Int, rng: SeededRandom): FloatArray {
        val depth = FloatArray(w * h)
        for (j in -pitch..h + pitch step pitch) for (i in -pitch..w + pitch step pitch) {
            val cx = i + (rng.next() - 0.5f) * pitch * 0.96f
            val cy = j + (rng.next() - 0.5f) * pitch * 0.96f
            val rx = (0.62f + rng.next() * 0.46f) * pitch
            val ry = rx * (0.78f + rng.next() * 0.34f)
            val force = 0.56f + rng.next() * 0.44f
            for (y in max(0, (cy - ry).toInt())..min(h - 1, (cy + ry).toInt())) {
                val v = (y - cy) / ry
                for (x in max(0, (cx - rx).toInt())..min(w - 1, (cx + rx).toInt())) {
                    val u = (x - cx) / rx
                    val k = y * w + x
                    depth[k] = max(depth[k], force * (1 - u * u - v * v))
                }
            }
        }
        val blurred = FloatArray(depth.size)
        repeat(2) {
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                blurred[i] = if (x == 0 || x == w - 1) depth[i] else (depth[i - 1] + 2 * depth[i] + depth[i + 1]) / 4
            }
            for (i in depth.indices) {
                depth[i] = if (i < w || i >= depth.size - w) blurred[i] else (blurred[i - w] + 2 * blurred[i] + blurred[i + w]) / 4
            }
        }
        return depth
    }

    private fun bell(x: Float) = exp(-x * x)

    private fun reflection(x: Int, y: Int, w: Int, h: Int, offset: Float): Float {
        val t = x * 0.6f / w + y * 0.74f / h + offset
        return bell((t - 0.34f) / 0.23f) - 0.6f * bell((t - 0.74f) / 0.18f) + 0.56f * bell((t - 1.17f) / 0.15f)
    }

    private fun brighten(color: Int, floor: Int, shoulder: Float, relief: Float): Int {
        fun channel(shift: Int) = max((color ushr shift) and 255, ((floor ushr shift) and 255) + relief.coerceAtLeast(0f).toInt() - (68 * shoulder).toInt())
        return -0x1000000 or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun tint(base: Int, dr: Float, dg: Float = dr, db: Float = dr): Int {
        fun channel(shift: Int, delta: Float) = (((base ushr shift) and 255) + delta.toInt()).coerceIn(0, 255)
        return -0x1000000 or (channel(16, dr) shl 16) or (channel(8, dg) shl 8) or channel(0, db)
    }
}
