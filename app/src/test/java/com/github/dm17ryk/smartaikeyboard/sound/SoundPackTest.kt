package com.github.dm17ryk.smartaikeyboard.sound

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** The sound pack format (#529): a manifest of key kinds to takes and gains, beside short WAV files. */
@RunWith(RobolectricTestRunner::class) // org.json is Android's
class SoundPackTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val pack = SoundPack(
        id = "my_sounds",
        sounds = mapOf(
            KeySound.LETTER to PackSound(listOf("a.wav", "b.wav", "c.wav"), gain = 0.9f),
            KeySound.SPACE to PackSound(listOf("space.wav")),
            KeySound.ENTER to PackSound(listOf("enter.wav"), gain = 0.5f),
            KeySound.RELEASE to PackSound(listOf("up_1.wav", "up_2.wav")),
        ),
        gain = 0.8f,
        pitchSpread = 0.05f,
        gainMin = 0.7f,
    )

    @Test
    fun `a manifest round trip gives the same pack`() {
        assertEquals(pack, SoundPack.fromJson(pack.toJson()))
        for (p in SoundProfile.entries.mapNotNull(BuiltInPacks::manifest)) assertEquals(p, SoundPack.fromJson(p.toJson()))
    }

    @Test
    fun `the manifest names the kinds and their files`() {
        val o = JSONObject(pack.toJson())
        assertEquals(SoundPack.FORMAT, o.getInt("format"))
        assertEquals("my_sounds", o.getString("id"))
        val sounds = o.getJSONObject("sounds")
        assertEquals(setOf("letter", "space", "enter", "release"), sounds.keys().asSequence().toSet())
        assertEquals("b.wav", sounds.getJSONObject("letter").getJSONArray("files").getString(1))
    }

    @Test
    fun `keys a pack leaves out play a letter, but no key-up or snap is made up`() {
        val letter = pack.sounds.getValue(KeySound.LETTER)
        assertSame(letter, pack.soundFor(KeySound.DELETE))
        assertSame(letter, pack.soundFor(KeySound.FUNCTION))
        assertEquals(pack.sounds[KeySound.SPACE], pack.soundFor(KeySound.SPACE))
        assertNull(pack.soundFor(KeySound.SNAP))
        val noUp = pack.copy(sounds = pack.sounds - KeySound.RELEASE)
        assertNull(noUp.soundFor(KeySound.RELEASE))
    }

    @Test
    fun `a minimal manifest takes the defaults`() {
        val p = SoundPack.fromJson("""{"format":1,"id":"x","sounds":{"letter":{"files":["l.wav"]}}}""")
        assertEquals(1f, p.gain)
        assertEquals(SoundRules.PITCH_SPREAD, p.pitchSpread)
        assertEquals(SoundRules.GAIN_MIN, p.gainMin)
        assertEquals(PackSound(listOf("l.wav"), 1f), p.sounds[KeySound.LETTER])
    }

    @Test
    fun `gains and the pitch spread are kept within bounds, unknown kinds are skipped`() {
        val p = SoundPack.fromJson(
            """{"format":1,"id":"x","gain":3,"pitch_spread":0.9,"gain_min":-1,
               "sounds":{"letter":{"files":["l.wav"],"gain":7},"laugh":{"files":["joker.wav"]}}}""",
        )
        assertEquals(1f, p.gain)
        assertEquals(SoundPack.MAX_PITCH_SPREAD, p.pitchSpread)
        assertEquals(0f, p.gainMin)
        assertEquals(1f, p.sounds.getValue(KeySound.LETTER).gain)
        assertEquals(setOf(KeySound.LETTER), p.sounds.keys)
    }

    @Test
    fun `broken or unsafe manifests are refused`() {
        val bad = listOf(
            "not json",
            // A newer format, a bad id, no letter sound.
            """{"format":2,"id":"x","sounds":{"letter":{"files":["l.wav"]}}}""",
            """{"format":1,"id":"../x","sounds":{"letter":{"files":["l.wav"]}}}""",
            """{"format":1,"id":"x","sounds":{"space":{"files":["s.wav"]}}}""",
            // Files only beside the manifest, only WAV, at least one take and not too many.
            """{"format":1,"id":"x","sounds":{"letter":{"files":["../../secret.wav"]}}}""",
            """{"format":1,"id":"x","sounds":{"letter":{"files":["sub/l.wav"]}}}""",
            """{"format":1,"id":"x","sounds":{"letter":{"files":["l.mp3"]}}}""",
            """{"format":1,"id":"x","sounds":{"letter":{"files":[]}}}""",
            """{"format":1,"id":"x","sounds":{"letter":{"files":[${(0..SoundPack.MAX_TAKES).joinToString { "\"t$it.wav\"" }}]}}}""",
        )
        for (json in bad) {
            try {
                SoundPack.fromJson(json)
                fail("accepted: $json")
            } catch (e: IllegalArgumentException) {
                // refused, as it should be
            }
        }
    }

    @Test
    fun `a pack folder is read through its manifest, and only when every file is there`() {
        val dir = tmp.newFolder("pack")
        File(dir, SoundPack.MANIFEST).writeText(pack.toJson())
        val files = pack.sounds.values.flatMap { it.files }
        files.forEach { File(dir, it).writeBytes(Wav.encode(floatArrayOf(0.1f, -0.1f))) }
        assertEquals(pack, SoundPack.read(dir))
        File(dir, files.last()).delete()
        assertNull("a file is missing", SoundPack.read(dir))
        assertNull("no manifest", SoundPack.read(tmp.newFolder("empty")))
    }

    private val sayLetters = SoundPack(
        id = "say_letters",
        sounds = mapOf(KeySound.LETTER to PackSound(listOf("click_0.wav"))),
        letters = mapOf("а" to "l_0430.wav", "ё" to "l_0435.wav", "е" to "l_0435.wav", "a" to "l_0061.wav"),
    )

    @Test
    fun `a manifest round trip keeps the per-letter map`() {
        assertEquals(sayLetters, SoundPack.fromJson(sayLetters.toJson()))
        val letters = JSONObject(sayLetters.toJson()).getJSONObject("letters")
        assertEquals("l_0430.wav", letters.getString("а"))
        assertEquals(setOf("click_0.wav", "l_0430.wav", "l_0435.wav", "l_0061.wav"), sayLetters.files)
    }

    @Test
    fun `a manifest without letters reads as before and is written as before`() {
        // Phase 1's manifests have no letters: none are read, and none are written back.
        assertEquals(emptyMap<String, String>(), SoundPack.fromJson(pack.toJson()).letters)
        assertTrue(!JSONObject(pack.toJson()).has("letters"))
        assertNull(pack.letterFile("a"))
    }

    @Test
    fun `letters are kept in lower case and looked up in either case`() {
        val p = SoundPack.fromJson(
            """{"format":1,"id":"x","sounds":{"letter":{"files":["c.wav"]}},"letters":{"Ж":"zh.wav","b":"b.wav"}}""",
        )
        assertEquals(mapOf("ж" to "zh.wav", "b" to "b.wav"), p.letters)
        assertEquals("zh.wav", p.letterFile("Ж"))
        assertEquals("zh.wav", p.letterFile("ж"))
        assertEquals("b.wav", p.letterFile("B"))
        assertNull(p.letterFile("c"))
        assertNull(p.letterFile(null))
    }

    @Test
    fun `broken or unsafe letter maps are refused`() {
        val head = """{"format":1,"id":"x","sounds":{"letter":{"files":["c.wav"]}},"letters":"""
        val bad = listOf(
            """$head{"ab":"ab.wav"}}""",
            """$head{"":"e.wav"}}""",
            """$head{"a":"../a.wav"}}""",
            """$head{"a":"a.mp3"}}""",
            head + (0..SoundPack.MAX_LETTERS).joinToString(",", "{", "}}") { "\"${Character.toChars(0x4E00 + it).concatToString()}\":\"x.wav\"" },
        )
        for (json in bad) {
            try {
                SoundPack.fromJson(json)
                fail("accepted: ${json.take(120)}")
            } catch (e: IllegalArgumentException) {
                // refused, as it should be
            }
        }
    }

    @Test
    fun `a letter pack's folder needs its letters' files too`() {
        val dir = tmp.newFolder("letters")
        File(dir, SoundPack.MANIFEST).writeText(sayLetters.toJson())
        sayLetters.files.forEach { File(dir, it).writeBytes(Wav.encode(floatArrayOf(0.1f, -0.1f))) }
        assertEquals(sayLetters, SoundPack.read(dir))
        File(dir, "l_0061.wav").delete()
        assertNull("a letter's file is missing", SoundPack.read(dir))
    }

    @Test
    fun `every built-in pack has a letter sound and three takes of each kind`() {
        for (p in SoundProfile.entries.filter { it.synthesized }) {
            val m = BuiltInPacks.manifest(p)!!
            assertTrue(p.name, KeySound.LETTER in m.sounds)
            assertTrue(p.name, m.sounds.values.all { it.files.size == SoundRules.VARIANTS })
            assertEquals(p.name, p.hasRelease, KeySound.RELEASE in m.sounds)
        }
        assertNull(BuiltInPacks.manifest(SoundProfile.NONE))
        assertNull(BuiltInPacks.manifest(SoundProfile.SYSTEM))
    }
}
