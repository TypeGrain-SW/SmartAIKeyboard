package com.github.dm17ryk.smartaikeyboard.sound

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.settings.SoundPrefs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.random.Random

/**
 * The user's own sound packs (#542): written and read in the #529 format with a name, letters in turn and
 * the function keys lower; renamed, edited, deleted; and chosen like a built-in pack.
 */
@RunWith(RobolectricTestRunner::class) // org.json is Android's
class UserPacksTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root: File get() = tmp.root

    private fun tone(ms: Int, amp: Float) = FloatArray(48 * ms) { (amp * kotlin.math.sin(it * 0.13)).toFloat() }

    private val pieces = listOf(
        tone(40, 0.3f) to PieceGroup.LETTERS,
        tone(50, 0.4f) to PieceGroup.LETTERS,
        tone(60, 0.5f) to PieceGroup.SPACE,
        tone(30, 0.2f) to PieceGroup.LETTERS,
        tone(70, 0.6f) to PieceGroup.DELETE,
    )

    @Test
    fun `an own pack's manifest goes there and back with its name, turns and pitch`() {
        val pack = UserPacks.manifest("mine_1", "  My   desk ", pieces.map { it.second })!!
        assertEquals("My desk", pack.name)
        assertTrue(pack.inTurn)
        assertEquals(listOf("letter_0.wav", "letter_1.wav", "letter_2.wav"), pack.sounds.getValue(KeySound.LETTER).files)
        assertEquals(listOf("space_0.wav"), pack.sounds.getValue(KeySound.SPACE).files)
        assertEquals(listOf("delete_0.wav"), pack.sounds.getValue(KeySound.DELETE).files)
        assertNull("no Enter sound: Enter plays a letter's", pack.sounds[KeySound.ENTER])
        val function = pack.sounds.getValue(KeySound.FUNCTION)
        assertEquals(pack.sounds.getValue(KeySound.LETTER).files, function.files)
        assertEquals(UserPacks.FUNCTION_PITCH, function.pitch)
        assertEquals(pack, SoundPack.fromJson(pack.toJson()))
        val json = JSONObject(pack.toJson())
        assertEquals("My desk", json.getString("name"))
        assertTrue(json.getBoolean("in_turn"))
    }

    @Test
    fun `built-in manifests stay as they were, without the new keys`() {
        for (p in SoundProfile.entries.mapNotNull(BuiltInPacks::manifest)) {
            val json = p.toJson()
            for (key in listOf("\"name\"", "\"in_turn\"", "\"pitch\"")) assertFalse("$key in ${p.id}", key in json)
        }
    }

    @Test
    fun `a pitch out of bounds is kept in bounds, and a name too long is cut`() {
        val p = SoundPack.fromJson(
            """{"format":1,"id":"mine_2","name":"${"x".repeat(60)}","sounds":{"letter":{"files":["l.wav"],"pitch":9}}}""",
        )
        assertEquals(SoundPack.MAX_PITCH, p.sounds.getValue(KeySound.LETTER).pitch)
        assertEquals(SoundPack.MAX_NAME, p.name!!.length)
        assertNull(SoundPack.cleanName("   "))
    }

    @Test
    fun `no letter sound, no pack`() {
        assertNull(UserPacks.manifest("mine_1", "x", listOf(PieceGroup.SPACE, PieceGroup.ENTER)))
        assertNull(UserPacks.write(root, "mine_1", "x", 48_000, listOf(tone(30, 0.3f) to PieceGroup.SPACE)))
        assertTrue(UserPacks.list(root).isEmpty())
    }

    @Test
    fun `a pack is written, listed, renamed, read back to edit, saved again and deleted`() {
        assertEquals("mine_1", UserPacks.newId(root))
        val written = UserPacks.write(root, "mine_1", "Desk", 48_000, pieces)
        assertNotNull(written)
        assertTrue(UserPacks.exists(root, "mine_1"))
        assertEquals("mine_2", UserPacks.newId(root))
        assertEquals(written, SoundPack.read(UserPacks.dir(root, "mine_1")))
        // Only the pack's own files: a manifest and the cut sounds.
        assertEquals(
            setOf(SoundPack.MANIFEST, "letter_0.wav", "letter_1.wav", "letter_2.wav", "space_0.wav", "delete_0.wav"),
            UserPacks.dir(root, "mine_1").list()!!.toSet(),
        )
        assertEquals(listOf("mine_1"), UserPacks.list(root).map { it.id })

        assertEquals("Sofa", UserPacks.rename(root, "mine_1", "Sofa")?.name)
        assertEquals("Sofa", UserPacks.list(root).single().name)

        val (rate, back) = UserPacks.pieces(root, "mine_1")!!
        assertEquals(48_000, rate)
        // Grouped in the order of the groups: the letters, then Space, then Delete.
        assertEquals(
            listOf(PieceGroup.LETTERS, PieceGroup.LETTERS, PieceGroup.LETTERS, PieceGroup.SPACE, PieceGroup.DELETE),
            back.map { it.second },
        )
        assertEquals(pieces[3].first.size, back[2].first.size)
        assertEquals(pieces[3].first[100], back[2].first[100], 1f / 32_000)

        // Saved again as the same pack, with one sound less: in place, nothing left over.
        val edited = SoundDraft.ofSaved("mine_1", "Sofa", rate, back).without(4)
        assertNotNull(UserPacks.write(root, "mine_1", "Sofa", rate, edited.pieces.map { it.samples to it.group }))
        assertNull(SoundPack.read(UserPacks.dir(root, "mine_1"))!!.sounds[KeySound.DELETE])
        assertEquals(setOf("mine_1"), root.list()!!.toSet())

        UserPacks.write(root, UserPacks.newId(root), null, rate, back)
        assertEquals(listOf("mine_1", "mine_2"), UserPacks.list(root).map { it.id })
        assertTrue(UserPacks.delete(root, "mine_1"))
        assertFalse(UserPacks.exists(root, "mine_1"))
        assertEquals(listOf("mine_2"), UserPacks.list(root).map { it.id })
        assertNull(UserPacks.pieces(root, "mine_1"))
        // A new pack never takes the number of one there.
        assertEquals("mine_3", UserPacks.newId(root))
    }

    @Test
    fun `a save the system cut off is finished on the next read (#577 review)`() {
        assertNotNull(UserPacks.write(root, "mine_1", "Desk", 48_000, pieces))
        assertNotNull(UserPacks.write(root, "mine_2", "Sofa", 48_000, pieces))
        assertNotNull(UserPacks.write(root, "mine_3", "Car", 48_000, pieces))
        // mine_1: cut off after the saved pack was moved aside, before the new one was put in place.
        assertTrue(UserPacks.dir(root, "mine_1").renameTo(File(root, "mine_1.old")))
        File(root, "mine_1.part").mkdirs()
        // mine_2: cut off after the new pack was put in place, before the old one was deleted.
        File(root, "mine_2.old").mkdirs()
        // A half-written new pack.
        File(root, "mine_4.part/letter_0.wav").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(10)) }

        UserPacks.recover(root)

        assertEquals(listOf("mine_1", "mine_2", "mine_3"), UserPacks.list(root).map { it.id })
        assertEquals("Desk", SoundPack.read(UserPacks.dir(root, "mine_1"))!!.name)
        assertEquals(setOf("mine_1", "mine_2", "mine_3"), root.list()!!.toSet())
    }

    @Test
    fun `own pack ids are mine_ and a number`() {
        assertTrue(UserPacks.isId("mine_1"))
        assertTrue(UserPacks.isId("mine_123"))
        for (id in listOf(null, "mine_", "mine_x", "mine_1/..", "wood", "mine_1234567890", "follow_skin")) {
            assertFalse(id.toString(), UserPacks.isId(id))
        }
    }

    @Test
    fun `an own pack's letters play in turn, the function keys a little lower`() {
        val pack = UserPacks.manifest("mine_1", null, pieces.map { it.second })!!
        val letter = pack.soundFor(KeySound.LETTER)!!
        var last = -1
        val takes = List(7) { SoundRules.press(Random(it), pack, letter, last, 1f).take.also { t -> last = t } }
        assertEquals(listOf(0, 1, 2, 0, 1, 2, 0), takes)
        val function = SoundRules.press(Random(1), pack, pack.soundFor(KeySound.FUNCTION)!!, -1, 1f)
        val spread = pack.pitchSpread
        assertTrue("rate ${function.rate}", function.rate in UserPacks.FUNCTION_PITCH * (1 - spread)..UserPacks.FUNCTION_PITCH * (1 + spread))
        val press = SoundRules.press(Random(2), pack, letter, -1, 1f)
        assertTrue("a small pitch variation: ${press.rate}", press.rate in (1 - spread)..(1 + spread))
        // Enter, which the pack has no sound for, plays a letter's.
        assertEquals(letter, pack.soundFor(KeySound.ENTER))
    }

    @Test
    fun `a WAV goes there and back`() {
        val samples = tone(20, 0.5f)
        val pcm = Wav.decode(Wav.encode(samples, 44_100))!!
        assertEquals(44_100, pcm.rate)
        assertEquals(samples.size, pcm.samples.size)
        samples.indices.forEach { assertEquals(samples[it], pcm.samples[it], 1f / 32_000) }
        assertNull(Wav.decode(ByteArray(10)))
        assertNull(Wav.decode("RIFF0000WAVEjunk".toByteArray() + ByteArray(40)))
    }

    @Test
    fun `an own pack is a sound choice, and a missing one falls back`() {
        val app: Context = ApplicationProvider.getApplicationContext()
        assertEquals("mine_3", SoundChoice.parse("mine_3"))
        assertEquals("mine_3", SoundChoice.mine("mine_3"))
        assertNull(SoundChoice.mine("wood"))
        val prefs = SoundPrefs(app)
        prefs.choice = "mine_3"
        assertEquals("not on this phone (a backup from another)", SoundChoice.DEFAULT, prefs.choice)
        UserPacks.root(app).mkdirs()
        assertNotNull(UserPacks.write(UserPacks.root(app), "mine_3", "Desk", 48_000, pieces))
        assertEquals("mine_3", SoundPrefs(app).choice)
        UserPacks.delete(UserPacks.root(app), "mine_3")
        assertEquals(SoundChoice.DEFAULT, SoundPrefs(app).choice)
    }
}
