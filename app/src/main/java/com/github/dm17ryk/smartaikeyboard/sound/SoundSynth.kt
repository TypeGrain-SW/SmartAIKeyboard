package com.github.dm17ryk.smartaikeyboard.sound

import kotlin.random.Random

/**
 * Makes every key sound of the synthesized profiles (#20) from code: the source of the sounds is this
 * package, under the repository's license. Each sound is built from layers: the impact (a short burst
 * of filtered noise), the body it sets ringing (decaying modes) and, for some, more (a bell, a ratchet).
 */
object SoundSynth {

    /**
     * Take [variant] of the [kind] sound of [profile], at [SAMPLE_RATE], peaking below 1; null when the
     * profile has no such sound (None, the phone's click, or a release on a non-mechanical profile).
     * The same arguments always give the same samples.
     */
    fun render(profile: SoundProfile, kind: KeySound, variant: Int): FloatArray? {
        if (!profile.synthesized) return null
        if (kind == KeySound.RELEASE && !profile.hasRelease) return null
        val dsp = Dsp(Random(seed(profile, kind, variant)))
        val layers = when (profile) {
            SoundProfile.CLICKY, SoundProfile.TACTILE, SoundProfile.LINEAR, SoundProfile.THOCK ->
                MechanicalSounds.layers(profile, kind, dsp)
            SoundProfile.TYPEWRITER -> TypewriterSounds.layers(kind, dsp)
            SoundProfile.SOFT_TAP -> softTap(kind, dsp)
            SoundProfile.BUBBLE -> bubble(kind, dsp)
            SoundProfile.WOOD -> wood(kind, dsp)
            SoundProfile.STONE, SoundProfile.GOLD, SoundProfile.STEEL, SoundProfile.CARDS, SoundProfile.MAHJONG ->
                MaterialSounds.layers(profile, kind, dsp)
            SoundProfile.PIXEL, SoundProfile.TOOTS, SoundProfile.BOOPS, SoundProfile.STEAM_TYPEWRITER ->
                FunSounds.layers(profile, kind, dsp)
            // Not synthesized (checked above): the phone's click, and the recorded packs.
            else -> return null
        }
        if (layers.isEmpty()) return null
        return Dsp.mix(layers, (PEAK.getValue(kind) * level(profile)).toFloat())
    }

    private fun seed(profile: SoundProfile, kind: KeySound, variant: Int): Int =
        profile.ordinal * 1000 + kind.ordinal * 10 + variant

    /** How loud each sound peaks: big keys a little louder, a key coming back up much softer. */
    private val PEAK = mapOf(
        KeySound.LETTER to 0.70, KeySound.FUNCTION to 0.62, KeySound.DELETE to 0.70, KeySound.ENTER to 0.80,
        KeySound.SPACE to 0.78, KeySound.RELEASE to 0.40, KeySound.SNAP to 0.50,
    )

    /** Tones (bubbles, wood) sound louder than clicks at the same peak: they are brought down to match. */
    private fun level(profile: SoundProfile): Double = when (profile) {
        SoundProfile.SOFT_TAP -> 0.75
        SoundProfile.BUBBLE -> 0.7
        SoundProfile.WOOD -> 0.85
        // Phase 2 (#529): pure and square tones, and the ringing metals.
        SoundProfile.BOOPS -> 0.7
        SoundProfile.PIXEL -> 0.6
        SoundProfile.GOLD, SoundProfile.STEEL -> 0.8
        SoundProfile.TOOTS -> 0.85
        else -> 1.0
    }

    /** How a bigger key sounds next to a letter: lower ([pitch]) and longer ([decay]). */
    class Size(val pitch: Double, val decay: Double)

    fun size(kind: KeySound): Size = when (kind) {
        KeySound.LETTER -> Size(1.0, 1.0)
        KeySound.FUNCTION -> Size(0.94, 1.05)
        KeySound.DELETE -> Size(0.9, 1.15)
        KeySound.ENTER -> Size(0.86, 1.25)
        KeySound.SPACE -> Size(0.72, 1.5)
        KeySound.RELEASE -> Size(1.05, 0.9)
        KeySound.SNAP -> Size(1.3, 0.6)
    }

    /** A hit placed (by up to 1.5 ms) and struck (by up to 8%) a little differently on each take. */
    fun Dsp.jitter(hit: Hit): Hit {
        val at = if (hit.atMs <= 0.0) 0.0 else hit.atMs + between(-0.12, 0.12) * minOf(hit.atMs, 12.0)
        return hit.copy(atMs = at, gain = vary(hit.gain, 0.08))
    }

    // ---------- soft tap: a fingertip on a padded surface ----------

    private val TAP = Hit(0.0, 1.0, noise = 0.8, noiseDecayMs = 6.0, noiseHz = 1300.0, noiseQ = 0.5,
        modes = listOf(Mode(340.0, 0.35, 14.0), Mode(900.0, 0.15, 8.0)))

    private fun softTap(kind: KeySound, d: Dsp): List<Layer> {
        val s = size(kind)
        val taps = mutableListOf(d.hit(d.jitter(TAP), d.vary(s.pitch, 0.03), s.decay))
        if (kind == KeySound.ENTER) taps += d.hit(d.jitter(TAP.copy(atMs = 60.0, gain = 0.7)), s.pitch * 1.2, s.decay)
        taps.forEach { Biquad.lowPass(SOFT_CUTOFF_HZ).process(it.samples) }
        return taps
    }

    private const val SOFT_CUTOFF_HZ = 2500.0

    // ---------- bubble pop ----------

    private fun bubble(kind: KeySound, d: Dsp): List<Layer> {
        fun b(at: Double, gain: Double, from: Double, to: Double, glide: Double, decay: Double): Layer {
            val k = d.between(0.92, 1.08) // every bubble a slightly different size
            return d.bubble(at, gain, from * k, to * k, glide, decay)
        }
        return when (kind) {
            KeySound.LETTER -> listOf(b(0.0, 1.0, 650.0, 1150.0, 35.0, 28.0))
            KeySound.FUNCTION -> listOf(b(0.0, 1.0, 780.0, 1300.0, 30.0, 24.0))
            KeySound.SPACE -> listOf(b(0.0, 1.0, 420.0, 760.0, 45.0, 40.0))
            // Delete sinks: the glide goes down.
            KeySound.DELETE -> listOf(b(0.0, 1.0, 900.0, 600.0, 40.0, 25.0))
            KeySound.ENTER -> listOf(b(0.0, 1.0, 600.0, 1050.0, 35.0, 30.0), b(70.0, 0.8, 820.0, 1450.0, 30.0, 26.0))
            KeySound.SNAP -> listOf(b(0.0, 1.0, 1200.0, 1900.0, 20.0, 14.0))
            KeySound.RELEASE -> emptyList()
        }
    }

    // ---------- wooden block: a hollow block's modes sit at about 1 : 2.57 : 4.2 ----------

    private fun knock(d: Dsp, at: Double, hz: Double, decay: Double): Layer {
        val f = d.vary(hz, 0.03)
        return d.hit(d.jitter(Hit(at, 1.0, noise = 0.3, noiseDecayMs = 1.2, noiseHz = 2500.0, noiseQ = 0.7,
            modes = listOf(Mode(f, 1.0, 38.0), Mode(f * 2.57, 0.45, 14.0), Mode(f * 4.2, 0.2, 7.0)))), decay = decay)
    }

    private fun wood(kind: KeySound, d: Dsp): List<Layer> = when (kind) {
        KeySound.LETTER -> listOf(knock(d, 0.0, 880.0, 1.0))
        KeySound.FUNCTION -> listOf(knock(d, 0.0, 990.0, 1.0))
        KeySound.DELETE -> listOf(knock(d, 0.0, 740.0, 1.1))
        KeySound.SPACE -> listOf(knock(d, 0.0, 560.0, 1.3))
        KeySound.ENTER -> listOf(knock(d, 0.0, 880.0, 1.0), knock(d, 75.0, 1175.0, 1.2))
        KeySound.SNAP -> listOf(knock(d, 0.0, 1300.0, 0.6))
        KeySound.RELEASE -> emptyList()
    }
}
