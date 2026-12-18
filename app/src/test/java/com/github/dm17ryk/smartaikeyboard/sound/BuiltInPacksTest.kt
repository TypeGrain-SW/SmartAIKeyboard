package com.github.dm17ryk.smartaikeyboard.sound

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * The synthesized profiles of #20 as built-in packs (#529): a pack's files are exactly the samples the
 * profile always played, and its manifest lists them.
 */
@RunWith(RobolectricTestRunner::class) // org.json is Android's
class BuiltInPacksTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val synthesized = SoundProfile.entries.filter { it.synthesized }

    @Test
    fun `a built-in pack's files are the profile's own synthesis, take by take`() {
        for (p in synthesized) {
            val dir = tmp.newFolder(BuiltInPacks.id(p))
            val pack = BuiltInPacks.write(dir, p)
            assertNotNull(p.name, pack)
            assertEquals(p.name, pack, SoundPack.read(dir))
            for ((kind, sound) in pack!!.sounds) {
                sound.files.forEachIndexed { take, name ->
                    val expected = Wav.encode(SoundSynth.render(p, kind, take)!!)
                    assertArrayEquals("$p $kind $take", expected, File(dir, name).readBytes())
                }
            }
            assertEquals(p.name, BuiltInPacks.manifest(p), pack)
        }
    }

    @Test
    fun `None and the phone click have no pack`() {
        assertNull(BuiltInPacks.write(tmp.newFolder("none"), SoundProfile.NONE))
        assertNull(BuiltInPacks.write(tmp.newFolder("system"), SoundProfile.SYSTEM))
    }

    @Test
    fun `the cache of an earlier version keeps its files and gets a manifest`() {
        // Before #529 the cache held the same files with no manifest.
        val dir = tmp.newFolder("typewriter")
        val old = File(dir, BuiltInPacks.fileName(KeySound.LETTER, 0))
        old.writeBytes(Wav.encode(SoundSynth.render(SoundProfile.TYPEWRITER, KeySound.LETTER, 0)!!))
        val stamp = 1_000_000L
        old.setLastModified(stamp)
        assertNull(SoundPack.read(dir))
        BuiltInPacks.write(dir, SoundProfile.TYPEWRITER)
        assertEquals("not made again", stamp, old.lastModified())
        assertEquals(BuiltInPacks.manifest(SoundProfile.TYPEWRITER), SoundPack.read(dir))
    }

    @Test
    fun `ids name the profiles both ways`() {
        for (p in SoundProfile.entries) assertEquals(p, BuiltInPacks.byId(BuiltInPacks.id(p)))
        assertEquals("clicky", BuiltInPacks.id(SoundProfile.CLICKY))
        assertNull(BuiltInPacks.byId(SoundChoice.FOLLOW_SKIN))
        assertNull(BuiltInPacks.byId(null))
    }

    /**
     * The sound of each profile stays as it was before #529: its takes' lengths and loudness, as the
     * synthesis made them then (measured on master before the change), within a hair for floating point.
     */
    @Test
    fun `every profile sounds as before the packs`() {
        // The profiles of #20; those of #529's phase 2 came after the packs.
        val actual = FINGERPRINT.keys.associateWith { p ->
            val dir = tmp.newFolder("fp_" + BuiltInPacks.id(p))
            val pack = BuiltInPacks.write(dir, p)!!
            var samples = 0L
            var level = 0L
            for (sound in pack.sounds.values) for (name in sound.files) {
                val pcm = pcm(File(dir, name).readBytes())
                samples += pcm.size
                level += pcm.sumOf { abs(it.toInt()).toLong() }
            }
            samples to level
        }
        val all = actual.entries.joinToString("\n") { (p, v) -> "SoundProfile.$p to (${v.first}L to ${v.second}L)," }
        for ((p, v) in actual) {
            val (wantSamples, wantLevel) = FINGERPRINT.getValue(p)
            assertEquals("$p length; all now:\n$all", wantSamples, v.first)
            assertTrue("$p level ${v.second} vs $wantLevel; all now:\n$all", abs(v.second - wantLevel) <= wantLevel / 10_000)
        }
    }

    /** The 16-bit samples of a WAV file as [Wav.encode] writes it. */
    private fun pcm(wav: ByteArray): ShortArray {
        val b = ByteBuffer.wrap(wav, Wav.HEADER_BYTES, wav.size - Wav.HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return ShortArray(b.remaining()).also { b.get(it) }
    }

    private companion object {
        /** Per profile: the samples in all its takes, and the sum of their sizes (16-bit), from the synthesis of #20. */
        val FINGERPRINT: Map<SoundProfile, Pair<Long, Long>> = mapOf(
            SoundProfile.CLICKY to (170474L to 164089407L),
            SoundProfile.TACTILE to (183126L to 189758463L),
            SoundProfile.LINEAR to (381607L to 174130229L),
            SoundProfile.THOCK to (258512L to 279557225L),
            SoundProfile.TYPEWRITER to (383878L to 512765539L),
            SoundProfile.SOFT_TAP to (87888L to 68999095L),
            SoundProfile.BUBBLE to (174525L to 266618683L),
            SoundProfile.WOOD to (214307L to 288992824L),
        )
    }
}
