package com.github.dm17ryk.smartaikeyboard.sound

import kotlin.math.PI
import kotlin.math.sign
import kotlin.math.sin

// Playful sounds (#529, phase 2), after the demos the owner approved: 8-bit pixel blips, cartoon toots,
// polite boops, and a steam typewriter. Each sound is the layers SoundSynth mixes.

internal object FunSounds {

    fun layers(profile: SoundProfile, kind: KeySound, d: Dsp): List<Layer> = when (profile) {
        SoundProfile.PIXEL -> pixel(kind, d)
        SoundProfile.TOOTS -> toots(kind, d)
        SoundProfile.BOOPS -> boops(kind, d)
        SoundProfile.STEAM_TYPEWRITER -> steam(kind, d)
        else -> emptyList()
    }

    // ---------- pixel: an old game console's blips, a crunch of dirt for Space, a jingle for Enter ----------

    private fun blip(hz: Double, lengthMs: Double = 50.0): FloatArray =
        bitcrush(envelope(sweep(lengthMs, hz, hz * 1.5, square = true), 1.0, 20.0))

    /**
     * A spade in dirt: low noise, short (crushed by its caller, at its full height, into coarse steps of half
     * a millisecond, so it stays deeper than a blip).
     */
    private fun crunch(d: Dsp): FloatArray = envelope(band(d.noise(120.0), 120.0, 1000.0), 1.0, 40.0)

    private fun pixel(kind: KeySound, d: Dsp): List<Layer> = when (kind) {
        KeySound.LETTER -> listOf(part(blip(d.vary(pick(d, BLIP_HZ), 0.01))))
        KeySound.FUNCTION -> listOf(part(blip(d.vary(550.0, 0.01))))
        KeySound.SNAP -> listOf(part(blip(d.vary(1320.0, 0.01), 30.0)))
        KeySound.SPACE -> listOf(part(bitcrush(part(crunch(d)).samples, 16, 24)))
        KeySound.DELETE -> listOf(part(bitcrush(envelope(sweep(70.0, 700.0, 300.0, square = true), 1.0, 30.0))))
        // A rising arpeggio, C E G C.
        KeySound.ENTER -> ARPEGGIO_HZ.mapIndexed { i, hz ->
            part(bitcrush(envelope(sweep(NOTE_MS, hz, hz, square = true), 1.0, 50.0)), atMs = i * NOTE_MS)
        }
        KeySound.RELEASE -> emptyList()
    }

    // ---------- toots: a cartoon animal's little toots, a squeak for Delete, a long one for Enter ----------

    /**
     * A toot [lengthMs] long from [hz], its pitch falling by [fall] of 40% as it goes: a buzz wobbling a little
     * and fluttering on and off, through a soft band that ends at [topHz], with some breath.
     */
    private fun toot(
        d: Dsp,
        lengthMs: Double,
        hz: Double,
        fall: Double = 0.6,
        topHz: Double = d.between(700.0, 1100.0),
    ): List<Layer> {
        val n = Dsp.ms(lengthMs)
        val wobble = d.between(5.0, 9.0)
        val flutter = d.between(22.0, 38.0)
        var cycles = 0.0
        val buzz = FloatArray(n) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val f = hz * (1 - fall * 0.4 * i / n) * (1 + 0.08 * sin(2 * PI * wobble * t)) + d.between(-10.0, 10.0)
            cycles += f / SAMPLE_RATE
            ((2 * (cycles % 1.0) - 1) * (0.65 + 0.35 * sign(sin(2 * PI * flutter * t)))).toFloat()
        }
        band(buzz, 90.0, topHz)
        val breath = band(d.noise(lengthMs), 300.0, 2000.0)
        val out = sum(listOf(part(buzz), part(breath, 0.12)))
        return listOf(part(envelope(out, 8.0, lengthMs * 0.6, 0.6)))
    }

    /** A rubber squeak: a whistle rising and falling once, with a quick trill. */
    private fun squeak(lengthMs: Double = 180.0, hz: Double = 1300.0): FloatArray {
        val n = Dsp.ms(lengthMs)
        var phase = 0.0
        val x = FloatArray(n) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            phase += 2 * PI * (hz + hz * 0.54 * sin(PI * i / n) + 60 * sin(2 * PI * 30 * t)) / SAMPLE_RATE
            sin(phase).toFloat()
        }
        return envelope(x, 10.0, lengthMs * 0.45)
    }

    private fun toots(kind: KeySound, d: Dsp): List<Layer> = when (kind) {
        KeySound.LETTER -> toot(d, d.between(120.0, 240.0), d.between(80.0, 150.0))
        KeySound.FUNCTION -> toot(d, d.between(90.0, 130.0), d.between(130.0, 160.0))
        // The space toot is low and muffled, so it sits under the letters.
        KeySound.SPACE -> toot(d, 300.0, d.vary(70.0, 0.05), topHz = d.between(380.0, 480.0))
        KeySound.DELETE -> listOf(part(squeak(hz = d.vary(1300.0, 0.05))))
        KeySound.ENTER -> toot(d, 760.0, d.vary(95.0, 0.05), fall = 1.0)
        KeySound.SNAP -> listOf(part(squeak(80.0, d.vary(1600.0, 0.05))))
        KeySound.RELEASE -> emptyList()
    }

    // ---------- boops: the polite toots, soft notes ----------

    private fun boop(hz: Double, lengthMs: Double = 80.0, atMs: Double = 0.0, gain: Double = 1.0): Layer =
        part(envelope(sweep(lengthMs, hz, hz * 0.85), 4.0, lengthMs * 0.4), gain, atMs)

    private fun boops(kind: KeySound, d: Dsp): List<Layer> = when (kind) {
        KeySound.LETTER -> listOf(boop(d.vary(pick(d, BOOP_HZ), 0.01)))
        KeySound.FUNCTION -> listOf(boop(d.vary(392.0, 0.01)))
        KeySound.SPACE -> listOf(boop(d.vary(330.0, 0.01), 120.0))
        KeySound.DELETE -> listOf(boop(d.vary(700.0, 0.01), 60.0))
        // Two notes up, a fifth apart.
        KeySound.ENTER -> d.vary(523.0, 0.01).let { hz -> listOf(boop(hz, 120.0), boop(hz * 1.5, 160.0, atMs = 90.0)) }
        KeySound.SNAP -> listOf(boop(d.vary(880.0, 0.01), 40.0, gain = 0.8))
        KeySound.RELEASE -> emptyList()
    }

    // ---------- steam typewriter: a heavy strike; Enter runs the ratchet, rings the bell and lets off steam ----------

    /** A type bar's strike: a crack and the ring of the heavy frame ([k] scales them: a bigger key, lower). */
    private fun strike(d: Dsp, k: Double, atMs: Double = 0.0, gain: Double = 1.0): List<Layer> = listOf(
        part(envelope(band(d.noise(STRIKE_MS), 600.0 * k, 8000.0 * k), 0.2, 6.0), gain, atMs),
        part(d.ring(listOf(Mode(140 * k, 0.9, 30.0), Mode(1900.0 * k, 0.4, 10.0), Mode(3300.0 * k, 0.3, 6.0)), STRIKE_MS), gain * 0.8, atMs),
    )

    private fun steamReturn(d: Dsp): List<Layer> {
        val ratchet = (0 until RATCHET_TEETH).flatMap { strike(d, 1.4, atMs = 20.0 + it * 35.0, gain = 0.35) }
        val bell = part(d.ring(listOf(Mode(2093.0, 1.0, 350.0), Mode(5270.0, 0.4, 120.0), Mode(7100.0, 0.2, 60.0)), 1000.0, 0.002), 0.55, 360.0)
        val steam = part(envelope(band(d.noise(600.0), 3000.0, 12_000.0), 50.0, 200.0), 0.35, 450.0)
        return ratchet + bell + steam
    }

    private fun steam(kind: KeySound, d: Dsp): List<Layer> = when (kind) {
        KeySound.LETTER -> strike(d, d.vary(1.0, 0.04))
        KeySound.FUNCTION -> strike(d, d.vary(0.9, 0.04))
        KeySound.SPACE -> strike(d, d.vary(0.7, 0.04))
        KeySound.DELETE -> strike(d, d.vary(1.2, 0.04))
        KeySound.SNAP -> strike(d, d.vary(1.5, 0.04), gain = 0.8)
        KeySound.ENTER -> steamReturn(d)
        KeySound.RELEASE -> emptyList()
    }

    /** One of [options], at random. */
    private fun pick(d: Dsp, options: List<Double>): Double = options[(d.between(0.0, options.size.toDouble()).toInt()).coerceAtMost(options.lastIndex)]

    private val BLIP_HZ = listOf(660.0, 740.0, 880.0, 990.0)
    private val ARPEGGIO_HZ = listOf(523.0, 659.0, 784.0, 1046.0)
    private const val NOTE_MS = 60.0
    private val BOOP_HZ = listOf(440.0, 494.0, 523.0, 587.0)
    private const val STRIKE_MS = 120.0
    private const val RATCHET_TEETH = 9
}
