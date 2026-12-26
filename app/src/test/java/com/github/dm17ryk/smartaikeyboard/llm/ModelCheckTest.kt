package com.github.dm17ryk.smartaikeyboard.llm

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The default model's check (#327): whichever page sees the download finished (Models, Downloads, AI)
 * starts it, off the main thread, and a second start while it runs never reads the gigabytes again.
 */
class ModelCheckTest {
    private val pending = ArrayList<Runnable>()
    private var reads = 0

    @Before
    fun setUp() {
        ModelCheck.runForTests = { pending += it }
    }

    @After
    fun tearDown() {
        pending.forEach { it.run() } // nothing left running for the next test
        ModelCheck.runForTests = null
    }

    private fun verify(result: Boolean): () -> Boolean = { reads++; result }

    @Test
    fun `the check runs off the caller's thread and reports its result`() {
        val results = ArrayList<Boolean>()
        assertFalse(ModelCheck.running(LlmModel.GEMMA4_E4B))
        assertTrue(ModelCheck.start(LlmModel.GEMMA4_E4B, verify(true)) { results += it })
        assertTrue(ModelCheck.running(LlmModel.GEMMA4_E4B))
        assertEquals(0, reads) // queued for the worker, not read here
        pending.removeAt(0).run()
        assertEquals(1, reads)
        assertEquals(listOf(true), results)
        assertFalse(ModelCheck.running(LlmModel.GEMMA4_E4B))
    }

    @Test
    fun `a second page asking while it runs waits for the same check`() {
        val models = ArrayList<Boolean>()
        val downloads = ArrayList<Boolean>()
        assertTrue(ModelCheck.start(LlmModel.GEMMA4_E4B, verify(false)) { models += it })
        assertFalse(ModelCheck.start(LlmModel.GEMMA4_E4B, verify(false)) { downloads += it })
        assertEquals(1, pending.size)
        pending.removeAt(0).run()
        assertEquals(1, reads)
        assertEquals(listOf(false), models)
        assertEquals(listOf(false), downloads)
    }

    @Test
    fun `once a check ended, a new one can start`() {
        ModelCheck.start(LlmModel.GEMMA4_E4B, verify(true)) {}
        pending.removeAt(0).run()
        assertTrue(ModelCheck.start(LlmModel.GEMMA4_E4B, verify(true)) {})
        pending.removeAt(0).run()
        assertEquals(2, reads)
    }

    @Test
    fun `a page that polls checks a whole download once, and nothing else`() {
        // Models, Downloads and the AI page call this every poll with the default's state.
        val results = ArrayList<Boolean>()
        listOf(ModelStore.State.Missing, ModelStore.State.Downloading(1, 2), ModelStore.State.Ready, ModelStore.State.Failed(ModelProblem.DownloadFailed(1)))
            .forEach { assertFalse(it.toString(), ModelCheck.whenChecking(it, LlmModel.GEMMA4_E4B, verify(true)) { results += it }) }
        assertTrue(pending.isEmpty())
        assertTrue(ModelCheck.whenChecking(ModelStore.State.Checking, LlmModel.GEMMA4_E4B, verify(true)) { results += it })
        repeat(3) { assertFalse(ModelCheck.whenChecking(ModelStore.State.Checking, LlmModel.GEMMA4_E4B, verify(true)) { results += it }) }
        pending.removeAt(0).run()
        assertEquals(1, reads)
        assertEquals(listOf(true), results) // one redraw, not one per poll
    }

    @Test
    fun `a check that crashes reports a damaged file and frees the next one`() {
        val results = ArrayList<Boolean>()
        ModelCheck.start(LlmModel.GEMMA4_E4B, { throw IllegalStateException("unreadable") }) { results += it }
        pending.removeAt(0).run()
        assertEquals(listOf(false), results)
        assertTrue(ModelCheck.start(LlmModel.GEMMA4_E4B, verify(true)) {})
    }
}
