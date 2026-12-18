package com.github.dm17ryk.smartaikeyboard.sound

import kotlin.math.PI
import kotlin.math.sin

// Sounds of things knocked together (#529, phase 2), after the demos the owner approved: stone, gold and
// steel, playing cards and mahjong tiles. Each sound is the layers SoundSynth mixes.

internal object MaterialSounds {

    fun layers(profile: SoundProfile, kind: KeySound, d: Dsp): List<Layer> = when (profile) {
        SoundProfile.STONE -> stone(kind, d)
        SoundProfile.GOLD -> metal(GOLD, kind, d)
        SoundProfile.STEEL -> metal(STEEL, kind, d)
        SoundProfile.CARDS -> cards(kind, d)
        SoundProfile.MAHJONG -> mahjong(kind, d)
        else -> emptyList()
    }

    // ---------- stone: pebbles clicking, a slab grinding for Space, a heavy thud for Enter ----------

    /** A pebble knocked on a pebble: high, short, uneven partials ([k] scales them) and a dry crack. */
    private fun pebble(d: Dsp, k: Double, atMs: Double = 0.0, gain: Double = 1.0): List<Layer> {
        val partials = listOf(Mode(2600 * k, 1.0, 10.0), Mode(3900 * k, 0.8, 7.0), Mode(5600 * k, 0.5, 4.0))
        return listOf(
            part(d.ring(partials, PEBBLE_MS, detune = 0.08), gain, atMs),
            part(envelope(band(d.noise(PEBBLE_MS), 1500.0, 7000.0), 0.2, 4.0), gain * 0.9, atMs),
        )
    }

    /** A slab dragged over stone: low noise that swells and fades, trembling 23 times a second. */
    private fun grind(d: Dsp): List<Layer> {
        val x = envelope(band(d.noise(GRIND_MS), 120.0, 1400.0), 30.0, 120.0)
        val rate = d.vary(23.0, 0.1)
        val phase = d.between(0.0, 6.0)
        for (i in x.indices) x[i] *= (0.6 + 0.4 * sin(2 * PI * rate * i / SAMPLE_RATE + phase)).toFloat()
        return listOf(part(x))
    }

    private fun stone(kind: KeySound, d: Dsp): List<Layer> = when (kind) {
        KeySound.LETTER -> pebble(d, d.vary(1.0, 0.04))
        KeySound.FUNCTION -> pebble(d, d.vary(0.9, 0.04))
        KeySound.DELETE -> pebble(d, d.vary(0.8, 0.04))
        KeySound.SNAP -> pebble(d, d.vary(1.3, 0.04))
        KeySound.SPACE -> grind(d)
        // A block set down: its low body and the knock of its edge.
        KeySound.ENTER -> listOf(part(d.ring(listOf(Mode(95.0, 1.0, 50.0), Mode(180.0, 0.5, 30.0)), THUD_MS))) +
            pebble(d, 0.55, gain = 0.6)
        KeySound.RELEASE -> emptyList()
    }

    // ---------- metal: a struck bar, warm gold or bright steel ----------

    /** A metal's ring: its lowest partial, the others' ratios to it, how long it rings and how bright its strike is. */
    private class Metal(val hz: Double, val ratios: List<Double>, val decayMs: Double, val brightHz: Double)

    private val GOLD = Metal(1150.0, listOf(1.0, 2.76, 5.4, 8.9), 180.0, 6000.0)
    private val STEEL = Metal(1900.0, listOf(1.0, 2.4, 4.6, 7.3), 300.0, 12_000.0)

    /** The bar struck at [k] times its pitch: higher partials ring shorter and softer, over a bright tick. */
    private fun ping(m: Metal, d: Dsp, k: Double, atMs: Double = 0.0, gain: Double = 1.0): List<Layer> {
        val partials = m.ratios.mapIndexed { i, r -> Mode(m.hz * k * r, 1 / (1 + 0.8 * i), m.decayMs / (1 + 0.6 * i)) }
        return listOf(
            part(d.ring(partials, m.decayMs * RING_LENGTH, detune = 0.01), gain, atMs),
            part(envelope(band(d.noise(TICK_MS), 2000.0, m.brightHz), 0.2, 2.0), gain * 0.6, atMs),
        )
    }

    private fun metal(m: Metal, kind: KeySound, d: Dsp): List<Layer> = when (kind) {
        KeySound.LETTER -> ping(m, d, d.between(0.97, 1.03))
        KeySound.FUNCTION -> ping(m, d, d.vary(1.06, 0.01))
        KeySound.DELETE -> ping(m, d, d.vary(1.12, 0.01))
        KeySound.SPACE -> ping(m, d, d.vary(0.5, 0.01))
        // Two notes, the second a fifth up.
        KeySound.ENTER -> ping(m, d, 1.0) + ping(m, d, 1.5, atMs = 90.0, gain = 0.7)
        KeySound.SNAP -> ping(m, d, d.vary(1.4, 0.01), gain = 0.8)
        KeySound.RELEASE -> emptyList()
    }

    // ---------- playing cards: a flick, a riffle shuffle for Space, a slap on the table for Enter ----------

    /** A card flicked: the paper's bright rustle and the dull tap of its edge, [lo] to [hi] Hz. */
    private fun flick(d: Dsp, lo: Double = 1800.0, hi: Double = 7000.0, atMs: Double = 0.0, gain: Double = 1.0): List<Layer> = listOf(
        part(envelope(band(d.noise(FLICK_MS), lo, hi), 1.5, 8.0), gain, atMs),
        part(envelope(band(d.noise(FLICK_MS), 400.0, 1500.0), 1.0, 4.0), gain * 0.5, atMs),
    )

    /** The deck riffled: flicks of the thick deck (lower than one card), coming faster as it runs, swelling and fading. */
    private fun riffle(d: Dsp): List<Layer> {
        val flicks = mutableListOf<Layer>()
        var t = 0.0
        while (t < RIFFLE_MS) {
            flicks += flick(d, 900.0, 4500.0, atMs = t, gain = d.between(0.35, 0.7))
            t += 12.0 * (1 - 0.5 * t / RIFFLE_MS) + d.between(0.0, 4.0)
        }
        return listOf(Layer(0, envelope(sum(flicks), 20.0, 500.0)))
    }

    private fun cards(kind: KeySound, d: Dsp): List<Layer> = when (kind) {
        KeySound.LETTER -> flick(d)
        KeySound.FUNCTION -> flick(d, 1500.0, 6000.0)
        KeySound.DELETE -> flick(d, 1200.0, 5000.0)
        KeySound.SNAP -> flick(d, 2500.0, 9000.0)
        KeySound.SPACE -> riffle(d)
        KeySound.ENTER -> listOf(
            part(envelope(band(d.noise(SLAP_MS), 500.0, 8000.0), 0.5, 20.0)),
            part(d.ring(listOf(Mode(110.0, 0.9, 40.0), Mode(210.0, 0.5, 30.0)), SLAP_MS), 0.8),
        )
        KeySound.RELEASE -> emptyList()
    }

    // ---------- mahjong tiles: a clack, a wash of the whole set for Enter ----------

    /** Two tiles knocked: hard, high partials ([k] scales them) and a crack, then the tile's bounce. */
    private fun clack(d: Dsp, k: Double, atMs: Double = 0.0, gain: Double = 1.0): List<Layer> {
        val partials = listOf(Mode(1850 * k, 1.0, 30.0), Mode(2950 * k, 0.7, 20.0), Mode(4300 * k, 0.5, 12.0), Mode(6100 * k, 0.3, 8.0))
        val hit = listOf(
            part(d.ring(partials, CLACK_MS, detune = 0.04), gain),
            part(envelope(band(d.noise(CLACK_MS), 2000.0, 9000.0), 0.2, 3.0), gain * 0.8),
        )
        val bounce = d.between(6.0, 12.0)
        return hit.map { Layer(it.start + Dsp.ms(atMs), it.samples) } +
            hit.map { l -> Layer(l.start + Dsp.ms(atMs + bounce), FloatArray(l.samples.size) { l.samples[it] * 0.45f }) }
    }

    /** The tiles washed on the table: many clacks of all sizes, scattered. */
    private fun wash(d: Dsp): List<Layer> = (0 until WASH_CLACKS).flatMap {
        clack(d, d.between(0.8, 1.2), atMs = d.between(0.0, WASH_MS), gain = d.between(0.15, 0.4))
    }

    private fun mahjong(kind: KeySound, d: Dsp): List<Layer> = when (kind) {
        KeySound.LETTER -> clack(d, d.vary(1.0, 0.02))
        KeySound.FUNCTION -> clack(d, d.vary(0.9, 0.02))
        KeySound.DELETE -> clack(d, d.vary(1.15, 0.02))
        KeySound.SPACE -> clack(d, d.vary(0.75, 0.02))
        KeySound.SNAP -> clack(d, d.vary(1.3, 0.02), gain = 0.8)
        KeySound.ENTER -> wash(d)
        KeySound.RELEASE -> emptyList()
    }

    private const val PEBBLE_MS = 80.0
    private const val GRIND_MS = 320.0
    private const val THUD_MS = 160.0
    /** A metal rings for this many of its ringing times, then fades. */
    private const val RING_LENGTH = 2.2
    private const val TICK_MS = 20.0
    private const val FLICK_MS = 60.0
    private const val RIFFLE_MS = 340.0
    private const val SLAP_MS = 150.0
    private const val CLACK_MS = 120.0
    private const val WASH_CLACKS = 18
    private const val WASH_MS = 380.0
}
