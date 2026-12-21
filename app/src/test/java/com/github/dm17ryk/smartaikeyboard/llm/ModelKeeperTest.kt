package com.github.dm17ryk.smartaikeyboard.llm

import android.content.ComponentCallbacks2
import com.github.dm17ryk.smartaikeyboard.llm.ModelKeeper.Why
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the model loads again (#645): once for a chat that switches between Translate and the one-tap
 * check with the keyboard hiding in between, at a cool and a warm phone; again only after the idle time,
 * low memory or a hot phone. A fake engine counts the loads.
 */
class ModelKeeperTest {
    private class FakeEngine : ModelKeeper.Engine {
        data class Load(val path: String, val nCtx: Int, val threads: Int)

        val loads = mutableListOf<Load>()
        val threadSets = mutableListOf<Int>()
        val released = mutableListOf<Long>()
        var fails = false
        /** False: a library without nativeSetThreads. */
        var canSetThreads = true
        private var next = 1L

        override fun load(path: String, device: Int, nCtx: Int, threads: Int): Long {
            if (fails) return 0L
            loads += Load(path, nCtx, threads)
            return next++
        }

        override fun setThreads(handle: Long, threads: Int): Boolean {
            if (canSetThreads) threadSets += threads
            return canSetThreads
        }

        override fun release(handle: Long) {
            released += handle
        }
    }

    /**
     * The keyboard, the model process and the phone, wired as LlmService wires the keeper: each request
     * readies the model through ThermalPolicy.prepare at the heat now and ends with [ModelKeeper.finished];
     * the idle timer fires once its time is over; a keyboard hide unloads by ThermalPolicy.unloadWhenHidden.
     */
    private class Phone {
        val engine = FakeEngine()
        val keeper = ModelKeeper(engine)
        var status = ThermalPolicy.NONE
        var now = 0L
        val whys = mutableListOf<Why>()

        /**
         * A request of a feature asking for [contextTokens] (0: the service's own); false when it did not
         * run. Like LlmService.generate, it first releases the model when its idle time is over.
         */
        fun request(contextTokens: Int = 0, path: String = GEMMA, device: Int = AUTO): Boolean {
            idleTimer()
            val nCtx = LlmService.contextFor(contextTokens)
            val limits = ThermalPolicy.prepare({ status }, 256) { threads ->
                when (val r = keeper.ensure(path, device, nCtx, threads)) {
                    is ModelKeeper.Result.Loaded -> whys += r.why
                    is ModelKeeper.Result.Failed -> return@prepare false
                    ModelKeeper.Result.Kept -> Unit
                }
                true
            }
            now += RUN_MS
            keeper.finished(now)
            return limits?.allowed == true
        }

        fun translate() = request(TRANSLATE_CTX)
        fun check() = request(CHECK_CTX)

        fun hideAndShowKeyboard() {
            if (ThermalPolicy.unloadWhenHidden(status)) keeper.release(Why.HIDDEN_HOT)
        }

        /** Time passes; the service's idle timer fires if its time is over. */
        fun pass(ms: Long) {
            now += ms
            idleTimer()
        }

        fun idleTimer() {
            keeper.releaseIfIdle(now, status)
        }

        /** LlmService.onTrimMemory. */
        fun trimMemory(level: Int) {
            if (ModelKeeper.releasesOnTrim(level)) keeper.release(Why.MEMORY)
        }

        /** LlmService.onThermal: a hot phone frees the model at once. */
        fun heat(to: Int) {
            status = to
            if (ThermalPolicy.tooHot(to)) keeper.release(Why.HOT)
        }

        val loads get() = engine.loads.size
    }

    @Test
    fun `translate, check, translate with the keyboard hiding between them loads once on a cool phone`() {
        val phone = Phone()
        phone.translate()
        phone.hideAndShowKeyboard()
        phone.pass(MINUTE)
        phone.check()
        phone.hideAndShowKeyboard()
        phone.pass(MINUTE)
        phone.translate()
        assertEquals(1, phone.loads)
        assertEquals(listOf(Why.FIRST), phone.whys)
        assertTrue(phone.engine.released.isEmpty())
    }

    @Test
    fun `the same chat on a warm phone loads once too and only sets the threads`() {
        val phone = Phone()
        phone.translate()
        phone.heat(ThermalPolicy.MODERATE)
        phone.hideAndShowKeyboard()
        phone.check()
        phone.hideAndShowKeyboard()
        phone.heat(ThermalPolicy.NONE)
        phone.translate()
        assertEquals(1, phone.loads)
        assertEquals(listOf(ThermalPolicy.WARM_THREADS, ThermalPolicy.FULL_THREADS), phone.engine.threadSets)
        assertTrue(phone.engine.released.isEmpty())
    }

    @Test
    fun `a thread change sets the threads on the loaded model with no reload`() {
        val phone = Phone()
        phone.request()
        assertEquals(ThermalPolicy.FULL_THREADS, phone.engine.loads.single().threads)
        phone.heat(ThermalPolicy.MODERATE)
        phone.request()
        phone.request() // still warm: nothing to change
        assertEquals(1, phone.loads)
        assertEquals(listOf(ThermalPolicy.WARM_THREADS), phone.engine.threadSets)
    }

    @Test
    fun `a request asking for less context runs on the loaded model, one asking for more loads it again once`() {
        val phone = Phone()
        phone.check() // the smaller context first
        phone.translate() // needs more: loaded again, with the larger context
        phone.check()
        phone.translate()
        assertEquals(listOf(CHECK_CTX, TRANSLATE_CTX), phone.engine.loads.map { it.nCtx })
        assertEquals(listOf(Why.FIRST, Why.CTX), phone.whys)
        assertEquals(TRANSLATE_CTX, phone.keeper.context)
    }

    @Test
    fun `a request 10 minutes after the last one does not reload, one after 16 minutes does`() {
        val phone = Phone()
        phone.translate()
        phone.pass(10 * MINUTE)
        phone.check()
        assertEquals(1, phone.loads)
        phone.pass(16 * MINUTE)
        phone.translate()
        assertEquals(2, phone.loads)
        assertEquals(listOf(Why.FIRST, Why.IDLE), phone.whys)
    }

    @Test
    fun `the idle time counts from the end of the last request of any feature`() {
        val phone = Phone()
        phone.translate()
        repeat(4) {
            phone.pass(12 * MINUTE) // 48 minutes in all, never 15 without a request
            if (it % 2 == 0) phone.check() else phone.translate()
        }
        assertEquals(1, phone.loads)
        assertEquals(ThermalPolicy.IDLE_MS, phone.keeper.idleDelay(phone.now, ThermalPolicy.NONE))
    }

    @Test
    fun `a warm phone releases the model after the shorter idle time`() {
        val phone = Phone()
        phone.translate()
        phone.heat(ThermalPolicy.MODERATE)
        assertEquals(ThermalPolicy.WARM_IDLE_MS, phone.keeper.idleDelay(phone.now, ThermalPolicy.MODERATE))
        phone.pass(4 * MINUTE)
        phone.check()
        assertEquals(1, phone.loads)
        phone.pass(6 * MINUTE)
        assertEquals(1, phone.engine.released.size)
        phone.translate()
        assertEquals(listOf(Why.FIRST, Why.IDLE), phone.whys)
    }

    @Test
    fun `the process going to the cached list releases the model at once`() {
        val phone = Phone()
        phone.translate()
        phone.trimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        assertEquals(1, phone.engine.released.size)
        phone.check()
        assertEquals(listOf(Why.FIRST, Why.MEMORY), phone.whys)
    }

    @Suppress("DEPRECATION")
    @Test
    fun `the trim levels that free the model`() {
        val frees = listOf(
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
        )
        val keeps = listOf(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        frees.forEach { assertTrue("level $it", ModelKeeper.releasesOnTrim(it)) }
        keeps.forEach { assertFalse("level $it", ModelKeeper.releasesOnTrim(it)) }
    }

    @Test
    fun `a hot phone releases the model, runs nothing, and loads again once cool`() {
        val phone = Phone()
        phone.translate()
        phone.heat(ThermalPolicy.SEVERE)
        assertEquals(1, phone.engine.released.size)
        assertFalse(phone.check())
        assertEquals(1, phone.loads)
        phone.heat(ThermalPolicy.LIGHT)
        assertTrue(phone.translate())
        assertEquals(listOf(Why.FIRST, Why.HOT), phone.whys)
    }

    @Test
    fun `the keyboard hiding on a hot phone unloads the model`() {
        val phone = Phone()
        phone.translate()
        phone.status = ThermalPolicy.SEVERE // no heat callback yet: the hide comes first
        phone.hideAndShowKeyboard()
        assertEquals(1, phone.engine.released.size)
        phone.status = ThermalPolicy.NONE
        phone.check()
        assertEquals(listOf(Why.FIRST, Why.HIDDEN_HOT), phone.whys)
    }

    @Test
    fun `the idle timer on a hot phone releases at once and says hot`() {
        val phone = Phone()
        phone.translate()
        assertEquals(0L, phone.keeper.idleDelay(phone.now, ThermalPolicy.SEVERE))
        assertEquals(Why.HOT, phone.keeper.releaseIfIdle(phone.now, ThermalPolicy.SEVERE))
        assertNull(phone.keeper.releaseIfIdle(phone.now, ThermalPolicy.SEVERE)) // nothing left to release
        assertNull(phone.keeper.idleDelay(phone.now, ThermalPolicy.NONE))
    }

    @Test
    fun `another model or device loads again and says why`() {
        val phone = Phone()
        phone.request()
        phone.request(path = OTHER)
        phone.request(path = OTHER, device = NativeLlm.Device.CPU.ordinal)
        assertEquals(listOf(Why.FIRST, Why.MODEL, Why.DEVICE), phone.whys)
        assertEquals(2, phone.engine.released.size)
    }

    @Test
    fun `a model that does not load is tried again by the next request, which says retry`() {
        val phone = Phone()
        phone.request()
        phone.engine.fails = true
        val failed = phone.keeper.ensure(OTHER, AUTO, LlmService.N_CTX, ThermalPolicy.FULL_THREADS)
        assertEquals(ModelKeeper.Result.Failed(Why.MODEL), failed) // the failed load says what it was for
        assertEquals(0L, phone.keeper.handle)
        phone.engine.fails = false
        assertTrue(phone.request(path = OTHER))
        assertEquals(listOf(Why.FIRST, Why.RETRY), phone.whys) // not the stale "model"
    }

    @Test
    fun `an engine that cannot set the threads loads the model again and says threads`() {
        val phone = Phone()
        phone.engine.canSetThreads = false
        phone.request()
        phone.heat(ThermalPolicy.MODERATE)
        phone.request()
        phone.request() // still warm: nothing to change
        assertEquals(listOf(ThermalPolicy.FULL_THREADS, ThermalPolicy.WARM_THREADS), phone.engine.loads.map { it.threads })
        assertEquals(listOf(Why.FIRST, Why.THREADS), phone.whys)
    }

    @Test
    fun `a request after the idle time, the timer not having fired in deep sleep, releases as idle first`() {
        val phone = Phone()
        phone.translate()
        phone.now += 16 * MINUTE // asleep: no timer ran
        phone.check() // the request's own check (LlmService.generate) finds the idle time over
        assertEquals(listOf(Why.FIRST, Why.IDLE), phone.whys)
    }

    @Test
    fun `low memory is free memory within the margin of the threshold, or the system's own flag`() {
        val threshold = 512L * MB
        fun memory(availableMb: Long, low: Boolean = false) = ModelKeeper.Memory(availableMb * MB, threshold, low)
        assertFalse(ModelKeeper.lowOnMemory(memory(3000)))
        assertFalse(ModelKeeper.lowOnMemory(memory(512 + 256)))
        assertTrue(ModelKeeper.lowOnMemory(memory(512 + 255)))
        assertTrue(ModelKeeper.lowOnMemory(memory(3000, low = true)))
    }

    @Test
    fun `the memory headroom for the log is coarse, never negative, and capped`() {
        fun headroom(availableMb: Long) = ModelKeeper.headroomMb(ModelKeeper.Memory(availableMb * MB, 512L * MB, low = false))
        assertEquals(0, headroom(300)) // under the threshold
        assertEquals(0, headroom(512 + 255))
        assertEquals(256, headroom(512 + 256))
        assertEquals(1536, headroom(512 + 1700))
        assertEquals(ModelKeeper.HEADROOM_MAX_MB, headroom(512 + 4096))
        assertEquals(ModelKeeper.HEADROOM_MAX_MB, headroom(64_000))
    }

    @Test
    fun `every reason has a debug log name and reads back`() {
        Why.entries.forEach { assertEquals(it, Why.ofLogName(it.logName)) }
        assertEquals("hidden_hot", Why.HIDDEN_HOT.logName)
        assertNull(Why.ofLogName("warm")) // not a reason
    }

    private companion object {
        const val MINUTE = 60_000L
        const val MB = 1024L * 1024
        const val RUN_MS = 3_000L
        const val GEMMA = "/models/gemma.gguf"
        const val OTHER = "/models/user/other.gguf"
        val AUTO = NativeLlm.Device.AUTO.ordinal
        /** Translate asks for the service's own context; the one-tap check, in this test, for less. */
        const val TRANSLATE_CTX = LlmService.N_CTX
        const val CHECK_CTX = 1024
    }
}
