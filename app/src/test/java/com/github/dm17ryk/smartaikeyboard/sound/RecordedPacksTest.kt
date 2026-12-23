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

/**
 * Every built-in pack of #529 (phase 2): the synthesized ones and the owner's recordings in the assets. Each
 * loads, plays something for every key kind, and the recorded files are in the app's format.
 */
@RunWith(RobolectricTestRunner::class) // org.json is Android's
class RecordedPacksTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** The app's assets, read from the source folder (unit tests run in the app module). */
    private val assetsRoot = File("src/main/assets")
    private val assets = AssetSource { assetFile(it).inputStream() }

    /** An asset's file: in the main assets, or in the full builds' own (the 18+ pack, #695). */
    private fun assetFile(path: String): File = File(assetsRoot, path).takeIf { it.exists() } ?: File(FULL_ASSETS, path)

    private val recorded = SoundProfile.entries.filter { it.recorded }

    private fun write(p: SoundProfile): SoundPack {
        val dir = tmp.newFolder(BuiltInPacks.id(p))
        val pack = BuiltInPacks.write(dir, p, assets)
        assertNotNull("$p not written", pack)
        assertEquals(p.name, pack, SoundPack.read(dir))
        return pack!!
    }

    @Test
    fun `every built-in pack loads and every key plays something`() {
        for (p in SoundProfile.entries.filter { it.packed }) {
            val pack = write(p)
            assertEquals(BuiltInPacks.id(p), pack.id)
            // Space, Delete, Enter and the function keys a pack leaves out play its letter sound (SoundPack.LIKE_LETTER).
            for (kind in listOf(KeySound.LETTER, KeySound.SPACE, KeySound.DELETE, KeySound.ENTER, KeySound.FUNCTION)) {
                assertNotNull("$p $kind", pack.soundFor(kind))
            }
            // A key comes back up with a sound only on a board that makes one.
            assertEquals(p.name, p.hasRelease, pack.soundFor(KeySound.RELEASE) != null)
        }
    }

    @Test
    fun `the recordings have their own takes for the keys the owner recorded`() {
        val kinds = recorded.associateWith { write(it).sounds.mapValues { (_, s) -> s.files.size } }
        assertEquals(mapOf(KeySound.LETTER to 12, KeySound.SPACE to 3, KeySound.RELEASE to 12), kinds[SoundProfile.REAL_KEYBOARD])
        assertEquals(mapOf(KeySound.LETTER to 13, KeySound.SPACE to 2, KeySound.DELETE to 6, KeySound.ENTER to 1), kinds[SoundProfile.REAL_TOOTS])
        assertEquals(mapOf(KeySound.LETTER to 9, KeySound.SPACE to 3, KeySound.DELETE to 3, KeySound.ENTER to 1), kinds[SoundProfile.PIGGY])
        assertEquals(mapOf(KeySound.LETTER to 8, KeySound.SPACE to 3, KeySound.DELETE to 2, KeySound.ENTER to 1), kinds[SoundProfile.COUGH])
        assertEquals(mapOf(KeySound.LETTER to 24, KeySound.SPACE to 3, KeySound.DELETE to 3, KeySound.ENTER to 1), kinds[SoundProfile.ALIEN])
        assertEquals(mapOf(KeySound.LETTER to 4, KeySound.SPACE to 4, KeySound.DELETE to 3, KeySound.ENTER to 1), kinds[SoundProfile.HUMOR])
        // Say the letter: a soft click for every key without a letter of its own.
        assertEquals(mapOf(KeySound.LETTER to 3), kinds[SoundProfile.SAY_LETTERS])
    }

    @Test
    fun `every recorded file is a 16-bit mono WAV at the app's rate, trimmed and not too loud`() {
        for (p in recorded) {
            val dir = assetFile(BuiltInPacks.assetDir(p))
            val pack = SoundPack.fromJson(File(dir, SoundPack.MANIFEST).readText())
            assertEquals("$p's folder holds only its manifest and its files", pack.files + SoundPack.MANIFEST, dir.list()!!.toSet())
            for (name in pack.files) {
                val wav = File(dir, name).readBytes()
                val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
                assertEquals("$p $name: PCM", 1, b.getShort(20).toInt())
                assertEquals("$p $name: mono", 1, b.getShort(22).toInt())
                assertEquals("$p $name: rate", SAMPLE_RATE, b.getInt(24))
                assertEquals("$p $name: 16-bit", 16, b.getShort(34).toInt())
                val pcm = pcm(wav)
                val peak = pcm.maxOf { kotlin.math.abs(it.toInt()) } / 32768f
                assertTrue("$p $name peaks at $peak", peak in 0.3f..0.81f)
                // Trimmed: the sound starts within a few milliseconds.
                val first = pcm.indexOfFirst { kotlin.math.abs(it.toInt()) > 32768 * 0.01 }
                assertTrue("$p $name starts after ${first * 1000 / SAMPLE_RATE} ms", first < SAMPLE_RATE * 60 / 1000)
            }
        }
    }

    @Test
    fun `the recorded packs keep the APK growth within budget`() {
        val bytes = listOf(assetsRoot, File(FULL_ASSETS)).sumOf { root -> File(root, BuiltInPacks.ASSETS_DIR).walk().filter { it.isFile }.sumOf { it.length() } }
        assertTrue("the recorded packs take ${bytes / 1024} KB", bytes < ASSETS_BUDGET_BYTES)
    }

    @Test
    fun `say the letter maps Russian and English letters to their own takes, others click`() {
        val pack = write(SoundProfile.SAY_LETTERS)
        assertEquals(30 + 1 + 26, pack.letters.size) // 30 Russian letters, yo borrowing ye, 26 English
        assertEquals("l_0430.wav", pack.letterFile("а"))
        assertEquals("l_044f.wav", pack.letterFile("я"))
        assertEquals("l_0061.wav", pack.letterFile("a"))
        assertEquals("l_007a.wav", pack.letterFile("z"))
        // Either case: Shift does not change what the key says.
        assertEquals(pack.letterFile("ж"), pack.letterFile("Ж"))
        assertEquals(pack.letterFile("q"), pack.letterFile("Q"))
        // Yo borrows ye until it has its own recording.
        assertEquals(pack.letterFile("е"), pack.letterFile("ё"))
        // No recording: the hard and soft signs, Hebrew, digits and symbols play the pack's click.
        for (key in listOf("ъ", "ь", "א", "5", ".", null)) assertNull("$key", pack.letterFile(key))
        assertEquals(CLICKS, pack.sounds.getValue(KeySound.LETTER).files)
        assertTrue(pack.letters.values.all { it in pack.files })
    }

    /**
     * Say the letter's click is the soft tap's letter, take by take, so it sounds like the rest of the app.
     * When the synthesis changes, the expected files are written under build/ to copy into the assets.
     */
    @Test
    fun `say the letter clicks are the soft tap's letter takes`() {
        val dir = assetFile(BuiltInPacks.assetDir(SoundProfile.SAY_LETTERS))
        val expected = CLICKS.mapIndexed { take, name -> name to Wav.encode(SoundSynth.render(SoundProfile.SOFT_TAP, KeySound.LETTER, take)!!) }
        val wrong = expected.filter { (name, bytes) -> !File(dir, name).let { it.exists() && it.readBytes().contentEquals(bytes) } }
        wrong.forEach { (name, bytes) -> File("build/sound_packs_expected").apply { mkdirs() }.resolve(name).writeBytes(bytes) }
        assertEquals("copy these from app/build/sound_packs_expected", emptyList<String>(), wrong.map { it.first })
        expected.forEach { (name, bytes) -> assertArrayEquals(name, bytes, File(dir, name).readBytes()) }
    }

    @Test
    fun `a recorded pack is not written without the assets`() {
        assertNull(BuiltInPacks.write(tmp.newFolder("x"), SoundProfile.PIGGY))
        assertNull(BuiltInPacks.manifest(SoundProfile.PIGGY))
        assertEquals("sound_packs/piggy", BuiltInPacks.assetDir(SoundProfile.PIGGY))
    }

    @Test
    fun `a file copied before is kept`() {
        val dir = tmp.newFolder("cough")
        val first = BuiltInPacks.write(dir, SoundProfile.COUGH, assets)!!
        val file = File(dir, first.sounds.getValue(KeySound.LETTER).files[0])
        file.setLastModified(1_000_000L)
        BuiltInPacks.write(dir, SoundProfile.COUGH, assets)
        assertEquals("not copied again", 1_000_000L, file.lastModified())
    }

    private fun pcm(wav: ByteArray): ShortArray {
        val b = ByteBuffer.wrap(wav, Wav.HEADER_BYTES, wav.size - Wav.HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return ShortArray(b.remaining()).also { b.get(it) }
    }

    private companion object {
        val CLICKS = listOf("click_0.wav", "click_1.wav", "click_2.wav")
        const val FULL_ASSETS = "src/full/assets"
        /** The recorded packs may add at most this much to the APK (WAV is stored uncompressed). */
        const val ASSETS_BUDGET_BYTES = 4_600_000L
    }
}
