package com.github.dm17ryk.smartaikeyboard.voice.own

import com.github.dm17ryk.smartaikeyboard.voice.SpeechLibrary
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels.State
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels.Unfit
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The speech models on a phone (#999), with small files in place of the real ones. */
class PhoneSpeechModelsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val list = SpeechModel.entries.associate { model ->
        model.id to model.files(File("x")).files.map { ModelFiles.Expected(it.name, it.name.length.toLong(), "") }
    }
    private var processor: SpeechLibrary.Outcome? = null
    private var memory = OwnSpeech.Memory(total = 7_400, free = 3_000)
    private val tasks = mutableListOf<() -> Unit>()
    private val models by lazy {
        PhoneSpeechModels(folder.root, ModelFiles(list), { processor }, { memory }, { tasks += it }, { it() })
    }

    private fun put(model: SpeechModel) = model.files(folder.root).files.forEach {
        it.parentFile!!.mkdirs()
        it.writeText(it.name)
    }

    @Test
    fun `each keyboard language has its model, and other languages have none`() {
        for (tag in listOf("ru", "en", "ru-RU", "en-GB")) assertEquals(SpeechModel.RUSSIAN_ENGLISH, SpeechModel.of(tag))
        for (tag in listOf("he", "iw", "he-IL")) assertEquals(SpeechModel.HEBREW, SpeechModel.of(tag))
        assertNull(SpeechModel.of("de"))
        assertNull(SpeechModel.of(""))
    }

    @Test
    fun `a model is here only with all its files in the right size`() {
        assertEquals(State.Absent(), models.state(SpeechModel.HEBREW))
        put(SpeechModel.HEBREW)
        assertEquals(State.Installed(), models.state(SpeechModel.HEBREW))
        assertEquals(State.Absent(), models.state(SpeechModel.RUSSIAN_ENGLISH))
        File(folder.root, "${SpeechModel.HEBREW.id}/tokens.txt").appendText("x")
        assertEquals(State.Absent(), models.state(SpeechModel.HEBREW))
    }

    @Test
    fun `nothing is offered while there is no catalogue`() {
        for (model in SpeechModel.entries) {
            assertNull(models.offer(model))
            assertFalse(models.isWithinReach(model))
        }
        put(SpeechModel.HEBREW)
        assertTrue(models.isWithinReach(SpeechModel.HEBREW))
    }

    @Test
    fun `the processor and the memory decide what can run`() {
        for (model in SpeechModel.entries) assertNull(models.unfit(model))
        memory = OwnSpeech.Memory(total = 2_800, free = 1_000) // a phone sold with 3 GB
        assertEquals(Unfit.MEMORY, models.unfit(SpeechModel.RUSSIAN_ENGLISH))
        assertNull(models.unfit(SpeechModel.HEBREW))
        memory = OwnSpeech.Memory(total = 1_800, free = 900)
        assertEquals(Unfit.MEMORY, models.unfit(SpeechModel.HEBREW))
        processor = SpeechLibrary.Outcome.WRONG_PROCESSOR
        for (model in SpeechModel.entries) assertEquals(Unfit.PROCESSOR, models.unfit(model))
    }

    @Test
    fun `the memory named to the user is what the engine asks for`() {
        // Android reports up to about an eighth less than the phone is sold with.
        for (model in SpeechModel.entries) {
            val asked = model.files(folder.root).phoneMb
            assertTrue("$model", asked <= model.phoneGb * 1024 * 7 / 8 && asked > (model.phoneGb - 1) * 1024 * 7 / 8)
        }
    }

    @Test
    fun `removing deletes the model's own files only, after the engine let go of it`() {
        SpeechModel.entries.forEach(::put)
        val told = mutableListOf<State>()
        models.listener = { told += models.state(SpeechModel.HEBREW) }
        models.remove(SpeechModel.HEBREW)
        models.remove(SpeechModel.HEBREW)
        assertEquals("once", 1, tasks.size)
        assertTrue("not before the engine let go of it", File(folder.root, SpeechModel.HEBREW.id).exists())
        tasks.single()()
        assertEquals(listOf(State.Removing, State.Absent()), told)
        assertFalse(File(folder.root, SpeechModel.HEBREW.id).exists())
        assertEquals(State.Installed(), models.state(SpeechModel.RUSSIAN_ENGLISH))
    }
}