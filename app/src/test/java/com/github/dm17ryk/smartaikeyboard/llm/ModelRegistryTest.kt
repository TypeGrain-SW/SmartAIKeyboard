package com.github.dm17ryk.smartaikeyboard.llm

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The model list (#327): the default first, the user's models, the chosen one, reset and fallback. */
@RunWith(RobolectricTestRunner::class)
class ModelRegistryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var registry: ModelRegistry

    @Before
    fun setUp() {
        context.getSharedPreferences(ModelStore.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        registry = ModelRegistry(context)
    }

    private fun addUser(sha: String = "ab".repeat(32), size: Int = 16): ModelEntry {
        val entry = ModelEntry(
            id = ModelEntry.userId(sha), name = "Qwen2.5 0.5B", fileName = "${ModelEntry.userId(sha)}.gguf",
            sizeBytes = size.toLong(), quantisation = "Q4_K_M", contextLength = 32768, architecture = "qwen2",
            source = "qwen.gguf", sha256 = sha, format = ChatFormat.CHATML,
        )
        registry.userDir.mkdirs()
        registry.file(entry).writeBytes(ByteArray(size))
        registry.add(entry)
        return entry
    }

    @Test
    fun `adding on one registry while deleting on another loses no change`() {
        // Distinct hashes from the first character on: a model's id is its hash's start.
        fun sha(i: Int) = "%012x".format(i).reversed() + "0".repeat(52)
        val old = (1..40).map { addUser(sha = sha(it)) }
        val fresh = (101..140).map(::sha)
        val other = ModelRegistry(context)
        val adder = Thread {
            fresh.forEach { s ->
                val id = ModelEntry.userId(s)
                registry.add(old.first().copy(id = id, fileName = "$id.gguf", sha256 = s))
            }
        }
        val deleter = Thread { old.forEach { other.delete(it.id) } }
        adder.start(); deleter.start(); adder.join(); deleter.join()
        assertEquals(fresh, registry.users().map { it.sha256 })
    }

    @Test
    fun `the default comes first and is chosen when nothing else is`() {
        assertEquals(listOf(ModelEntry.DEFAULT), registry.all())
        assertEquals(ModelEntry.DEFAULT, registry.active())
        assertTrue(ModelEntry.DEFAULT.builtIn)
        assertEquals(ChatFormat.GEMMA4, ModelEntry.DEFAULT.format)
    }

    @Test
    fun `an added model is kept, with all it says about itself`() {
        val entry = addUser()
        val again = ModelRegistry(context)
        assertEquals(listOf(ModelEntry.DEFAULT, entry), again.all())
        assertEquals(entry, again.byId(entry.id))
        assertTrue(again.hasFile(entry.sha256))
        assertTrue(again.ready(entry))
        assertEquals("abababababab", entry.shaPrefix)
    }

    @Test
    fun `choosing a model makes it the active one, and reset brings the default back`() {
        val entry = addUser()
        assertTrue(registry.choose(entry.id))
        assertEquals(entry, ModelRegistry(context).active())
        registry.resetToDefault()
        assertEquals(ModelEntry.DEFAULT, registry.active())
        assertFalse(registry.choose("nothing-like-it"))
    }

    @Test
    fun `deleting the chosen model removes its file and brings the default back`() {
        val entry = addUser()
        registry.choose(entry.id)
        registry.delete(entry.id)
        assertEquals(listOf(ModelEntry.DEFAULT), registry.all())
        assertEquals(ModelEntry.DEFAULT, registry.active())
        assertFalse(registry.file(entry).exists())
    }

    @Test
    fun `a chosen model whose file is gone or incomplete runs the default`() {
        val entry = addUser(size = 16)
        registry.choose(entry.id)
        registry.file(entry).writeBytes(ByteArray(3))
        assertEquals(ModelEntry.DEFAULT, registry.active())
    }

    @Test
    fun `a model that failed falls back to the default and says why, once chosen again it is quiet`() {
        val entry = addUser()
        registry.choose(entry.id)
        val why = LlmFailure.notLoaded("No such device.")
        val notice = registry.fallBack(entry, why)
        assertNotNull(notice)
        assertEquals(ModelEntry.DEFAULT, registry.active())
        // The keyboard's English sentence; the page gets the values, to word them in its language (#775).
        assertTrue(notice!!.contains(entry.name) && notice.contains(ModelEntry.DEFAULT.name) && notice.contains(why.english))
        assertEquals(ModelRegistry.Notice(entry.displayName, why), ModelRegistry(context).notice)
        // Still listed: the user may try it again.
        assertEquals(entry, registry.byId(entry.id))
        registry.choose(entry.id)
        assertNull(registry.notice)
    }

    @Test
    fun `the default failing, or a model no longer chosen, changes nothing`() {
        val entry = addUser()
        assertNull(registry.fallBack(ModelEntry.DEFAULT, LlmFailure.processStopped()))
        assertNull(registry.fallBack(entry, LlmFailure.processStopped()))
        assertNull(registry.notice)
    }

    @Test
    fun `a notice an older build saved as a sentence still shows, as it is, until cleared`() {
        val old = "Qwen could not run, so the keyboard is back on Gemma 4 E4B. The model did not load."
        context.getSharedPreferences(ModelStore.PREFS, Context.MODE_PRIVATE).edit().putString("fallback_notice", old).commit()
        assertEquals(ModelRegistry.Notice(legacy = old), registry.notice)
        // A JSON value without a name is not one of ours either: shown as it is, not lost.
        context.getSharedPreferences(ModelStore.PREFS, Context.MODE_PRIVATE).edit().putString("fallback_notice", "{\"x\":1}").commit()
        assertEquals(ModelRegistry.Notice(legacy = "{\"x\":1}"), registry.notice)
        registry.clearNotice()
        assertNull(registry.notice)
    }

    @Test
    fun `a damaged list reads as empty`() {
        context.getSharedPreferences(ModelStore.PREFS, Context.MODE_PRIVATE).edit().putString("user_models", "{not json").commit()
        assertEquals(listOf(ModelEntry.DEFAULT), registry.all())
    }
}
