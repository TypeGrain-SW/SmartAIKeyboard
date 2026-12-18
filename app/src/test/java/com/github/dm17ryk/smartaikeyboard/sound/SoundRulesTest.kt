package com.github.dm17ryk.smartaikeyboard.sound

import android.media.AudioAttributes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SoundRulesTest {

    @Test
    fun `keys sound on the system stream only while silent mode may mute them`() {
        // Assistance sonification plays on the system stream, which silent and vibrate mode mute;
        // a game sound plays on the media stream, which the ringer mode leaves alone (review of #167).
        assertEquals(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION, KeySoundPlayer.usageFor(muteWhenSilent = true))
        assertEquals(AudioAttributes.USAGE_GAME, KeySoundPlayer.usageFor(muteWhenSilent = false))
    }

    @Test
    fun `None makes no sound for any key`() {
        for (kind in KeySound.entries) {
            assertNull(SoundRules.soundFor(SoundProfile.NONE, kind, down = true))
            assertNull(SoundRules.soundFor(SoundProfile.NONE, kind, down = false))
        }
    }

    @Test
    fun `a pressed key sounds as its own kind`() {
        for (p in SoundProfile.entries - SoundProfile.NONE) {
            for (kind in KeySound.entries) assertEquals("$p $kind", kind, SoundRules.soundFor(p, kind, down = true))
        }
    }

    @Test
    fun `only mechanical switches sound when a key comes up`() {
        // The owner's recorded keyboard has its key-up takes too (#529).
        val mechanical = setOf(SoundProfile.CLICKY, SoundProfile.TACTILE, SoundProfile.LINEAR, SoundProfile.THOCK, SoundProfile.REAL_KEYBOARD)
        for (p in SoundProfile.entries) {
            val up = SoundRules.soundFor(p, KeySound.LETTER, down = false)
            if (p in mechanical) assertEquals(p.name, KeySound.RELEASE, up) else assertNull(p.name, up)
        }
    }

    @Test
    fun `silent phone mutes the keys only while mute in silent is on`() {
        assertFalse(SoundRules.mayPlay(SoundProfile.CLICKY, 50, muteWhenSilent = true, phoneSilent = true))
        assertTrue(SoundRules.mayPlay(SoundProfile.CLICKY, 50, muteWhenSilent = false, phoneSilent = true))
        assertTrue(SoundRules.mayPlay(SoundProfile.CLICKY, 50, muteWhenSilent = true, phoneSilent = false))
    }

    @Test
    fun `a spoken letter plays at the pack's spread and gain`() {
        val pack = SoundPack("say", mapOf(KeySound.LETTER to PackSound(listOf("c.wav"), gain = 0.2f)), gain = 0.5f, pitchSpread = 0.02f, gainMin = 0.8f)
        val random = Random(7)
        repeat(50) {
            val press = SoundRules.letterPress(random, pack, 1f)
            assertEquals(0, press.take)
            assertTrue("${press.rate}", press.rate in 0.979f..1.021f)
            // The pack's gain and spread; the click's own gain is not the voice's.
            assertTrue("${press.volume}", press.volume in 0.399f..0.501f)
        }
    }

    @Test
    fun `no sound at volume 0 or with None`() {
        assertFalse(SoundRules.mayPlay(SoundProfile.TYPEWRITER, 0, muteWhenSilent = false, phoneSilent = false))
        assertFalse(SoundRules.mayPlay(SoundProfile.NONE, 100, muteWhenSilent = false, phoneSilent = false))
    }

    @Test
    fun `volume grows with the slider from 0 to 1`() {
        assertEquals(0f, SoundRules.volume(0), 0f)
        assertEquals(1f, SoundRules.volume(100), 0f)
        assertEquals(1f, SoundRules.volume(150), 0f)
        assertEquals(0f, SoundRules.volume(-5), 0f)
        val steps = (0..100).map { SoundRules.volume(it) }
        assertTrue(steps.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    fun `pitch and loudness stay within their bounds`() {
        val random = Random(7)
        repeat(10_000) {
            val rate = SoundRules.rate(random)
            assertTrue("rate $rate", rate in (1 - SoundRules.PITCH_SPREAD)..(1 + SoundRules.PITCH_SPREAD))
            val gain = SoundRules.gain(random)
            assertTrue("gain $gain", gain in SoundRules.GAIN_MIN..1f)
        }
    }

    @Test
    fun `the same take never plays twice in a row and every take is used`() {
        val random = Random(3)
        var last = -1
        val seen = mutableSetOf<Int>()
        repeat(1000) {
            val v = SoundRules.variant(random, SoundRules.VARIANTS, last)
            assertTrue(v in 0 until SoundRules.VARIANTS)
            assertNotEquals(last, v)
            seen += v
            last = v
        }
        assertEquals(SoundRules.VARIANTS, seen.size)
        assertEquals(0, SoundRules.variant(random, 1, 0))
    }

    @Test
    fun `a press picks a different take each time, within the pack's pitch and loudness bounds`() {
        val sound = PackSound(listOf("a.wav", "b.wav", "c.wav", "d.wav"), gain = 0.5f)
        val pack = SoundPack("p", mapOf(KeySound.LETTER to sound), gain = 0.8f, pitchSpread = 0.06f, gainMin = 0.6f)
        val random = Random(11)
        var last = -1
        val takes = mutableSetOf<Int>()
        val rates = mutableSetOf<Float>()
        val volumes = mutableSetOf<Float>()
        repeat(2000) {
            val press = SoundRules.press(random, pack, sound, last, volume = 0.9f)
            assertTrue(press.take in sound.files.indices)
            assertNotEquals("the same take twice in a row", last, press.take)
            assertTrue("rate ${press.rate}", press.rate in 0.94f..1.06f)
            // The slider's 0.9, the pack's 0.8 and the sound's 0.5, times 0.6 to 1 at random.
            assertTrue("volume ${press.volume}", press.volume in (0.9f * 0.8f * 0.5f * 0.6f - 1e-6f)..(0.9f * 0.8f * 0.5f + 1e-6f))
            takes += press.take
            rates += press.rate
            volumes += press.volume
            last = press.take
        }
        assertEquals("every take is used", sound.files.indices.toSet(), takes)
        assertTrue("the pitch varies", rates.size > 100)
        assertTrue("the loudness varies", volumes.size > 100)
        // Both spreads use their whole range.
        assertTrue(rates.min() < 0.95f && rates.max() > 1.05f)
        assertTrue(volumes.min() < 0.9f * 0.8f * 0.5f * 0.62f)
    }

    @Test
    fun `a built-in pack plays a press exactly as the profile did before packs`() {
        val pack = BuiltInPacks.manifest(SoundProfile.CLICKY)!!
        val sound = pack.sounds.getValue(KeySound.LETTER)
        val a = Random(5)
        val b = Random(5)
        var last = -1
        repeat(500) {
            val press = SoundRules.press(a, pack, sound, last, volume = 0.25f)
            // Before #529: a take, then the loudness, then the pitch, from the same random numbers.
            val take = SoundRules.variant(b, SoundRules.VARIANTS, last)
            val volume = 0.25f * SoundRules.gain(b)
            val rate = SoundRules.rate(b)
            assertEquals(SoundRules.Press(take, rate, volume), press)
            last = press.take
        }
    }

    @Test
    fun `no pitch or loudness change when a pack asks for none`() {
        val sound = PackSound(listOf("a.wav"))
        val pack = SoundPack("steady", mapOf(KeySound.LETTER to sound), pitchSpread = 0f, gainMin = 1f)
        val random = Random(1)
        repeat(100) {
            val press = SoundRules.press(random, pack, sound, 0, volume = 0.5f)
            assertEquals(SoundRules.Press(0, 1f, 0.5f), press)
        }
    }

    @Test
    fun `unknown profile names fall back to None`() {
        assertEquals(SoundProfile.NONE, SoundProfile.byName("LOUD"))
        assertEquals(SoundProfile.NONE, SoundProfile.byName(null))
        assertEquals(SoundProfile.THOCK, SoundProfile.byName("THOCK"))
    }
}
