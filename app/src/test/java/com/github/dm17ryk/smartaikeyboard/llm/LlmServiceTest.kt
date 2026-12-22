package com.github.dm17ryk.smartaikeyboard.llm

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowLog

/**
 * LlmService itself (#645), with a fake engine, heat and memory: the request's context reaches the
 * engine, the idle release counts from the end of the last request and survives deep sleep, and the
 * model goes on low memory, on a hot phone and when the process is cached.
 */
@RunWith(RobolectricTestRunner::class)
class LlmServiceTest {
    private class FakeNative : LlmNative {
        val loads = mutableListOf<Int>()
        val runs = mutableListOf<Int>()
        val threadSets = mutableListOf<Int>()
        val released = mutableListOf<Long>()
        /** True: a library without nativeSetThreads. */
        var noSetThreads = false
        private var next = 1L

        override fun ensureLoaded(context: Context) = true
        override fun devices() = "CPU"
        override fun load(path: String, device: Int, nCtx: Int, threads: Int): Long {
            loads += nCtx
            return next++
        }
        override fun lastError() = ""
        override fun usedDevice(handle: Long) = "CPU"
        override fun generate(
            handle: Long, prompt: ByteArray, maxTokens: Int, nCtx: Int, temperature: Float, topP: Float, seed: Int,
            callback: NativeLlm.PieceCallback,
        ): String {
            runs += nCtx
            return "10 5 100 200"
        }
        override fun setThreads(handle: Long, threads: Int) {
            if (noSetThreads) throw UnsatisfiedLinkError("nativeSetThreads")
            threadSets += threads
        }
        override fun cancel(handle: Long) = Unit
        override fun resetCancel(handle: Long) = Unit
        override fun release(handle: Long) {
            released += handle
        }
    }

    private class FakeThermal : ThermalWatch {
        var status = ThermalPolicy.NONE
        private var onChange: ((Int) -> Unit)? = null
        override fun status() = status
        override fun start(onChange: (Int) -> Unit) {
            this.onChange = onChange
        }
        override fun stop() {
            onChange = null
        }

        /** The phone's heat changed (PowerManager calls on the main thread). */
        fun change(to: Int) {
            status = to
            onChange?.invoke(to)
        }
    }

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val native = FakeNative()
    private val thermal = FakeThermal()
    private var lowMemory = false
    private var memoryReads = 0
    /** Deep sleep: time the clock that counts it has gone on, while the uptime timers stood still. */
    private var slept = 0L
    private val replies = mutableListOf<Pair<Int, Bundle>>()
    private val replyTo = Messenger(Handler(Looper.getMainLooper()) { replies += it.what to Bundle(it.data); true })
    private lateinit var controller: ServiceController<LlmService>
    private lateinit var service: LlmService
    private lateinit var messenger: Messenger
    private var ids = 0

    @Before
    fun start() {
        controller = Robolectric.buildService(LlmService::class.java)
        service = controller.get()
        service.native = native
        service.thermalSource = { thermal }
        service.clock = { SystemClock.uptimeMillis() + slept }
        service.memory = {
            memoryReads++
            val available = if (lowMemory) 600L * MB else 4096L * MB
            ModelKeeper.Memory(available, threshold = 512L * MB, low = false)
        }
        controller.create()
        messenger = Messenger(service.onBind(Intent()))
    }

    @After
    fun stop() {
        if (!destroyed) destroy()
    }

    private var destroyed = false

    /** The system destroys the service; waits for its worker to finish and stop. */
    private fun destroy() {
        destroyed = true
        val worker = service.workLooper.thread
        controller.destroy()
        worker.join(5_000)
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Runs what is due on the main thread and the worker, until both are idle. */
    private fun settle() {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            shadowOf(service.workLooper).idle()
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Time passes with the phone awake: the timers run. */
    private fun pass(ms: Long) {
        shadowOf(service.workLooper).idleFor(Duration.ofMillis(ms))
        settle()
    }

    private fun request(contextTokens: Int = 0) {
        messenger.send(Message.obtain(null, LlmProtocol.GENERATE, ++ids, 0).apply {
            replyTo = this@LlmServiceTest.replyTo
            data = Bundle().apply {
                putString(LlmProtocol.KEY_MODEL_PATH, "/models/gemma.gguf")
                putInt(LlmProtocol.KEY_N_CTX, contextTokens)
                putInt(LlmProtocol.KEY_DEVICE_CHOICE, NativeLlm.Device.AUTO.ordinal)
                putString(LlmProtocol.KEY_PROMPT, "prompt")
                putInt(LlmProtocol.KEY_MAX_TOKENS, 64)
            }
        })
        settle()
    }

    /** Why each load was, as LOADING said. */
    private val loadWhys get() = replies.filter { it.first == LlmProtocol.LOADING }.map { it.second.getString(LlmProtocol.KEY_WHY) }

    /** Why the model was released each time, from the service's log. */
    private val releases get() = ShadowLog.getLogsForTag(LlmService.TAG).map { it.msg }
        .filter { it.startsWith("Released the model") }.map { it.substringAfter('(').substringBefore(')') }

    private val screenReceivers get() = shadowOf(app).registeredReceivers.count { it.intentFilter.hasAction(Intent.ACTION_SCREEN_ON) }

    @Test
    fun `each request's own context reaches the engine, and only more context loads again`() {
        request(1024)
        request() // the service's own, larger
        request(1024) // runs on the loaded model, held to its own context
        assertEquals(listOf(1024, LlmService.N_CTX), native.loads)
        assertEquals(listOf(1024, LlmService.N_CTX, 1024), native.runs)
        assertEquals(listOf("first", "ctx"), loadWhys)
        assertEquals(listOf(1L), native.released)
    }

    @Test
    fun `a load reports the memory headroom, coarse`() {
        request()
        val loaded = replies.single { it.first == LlmProtocol.LOADED }.second
        assertEquals(4096 - 512, loaded.getInt(LlmProtocol.KEY_HEADROOM_MB)) // free 4096 MB, threshold 512 MB
    }

    @Test
    fun `a destroyed service frees the model, leaves no screen receiver and reads memory no more`() {
        request()
        assertEquals(1, screenReceivers)
        destroy()
        assertEquals(listOf(1L), native.released)
        assertEquals(0, screenReceivers)
        val reads = memoryReads
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(10))
        assertEquals(reads, memoryReads)
    }

    @Test
    fun `the idle release counts from the end of the last request`() {
        request()
        pass(14 * MINUTE)
        request() // the timer starts again from this request's end
        pass(14 * MINUTE)
        assertTrue(native.released.isEmpty())
        pass(2 * MINUTE)
        assertEquals(listOf("idle"), releases)
        assertEquals(0, screenReceivers) // nothing loaded: no check left
    }

    @Test
    fun `a phone that slept through the idle time releases the model when the screen comes on`() {
        request()
        assertEquals(1, screenReceivers)
        slept += 16 * MINUTE // the uptime timer did not run
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        settle()
        assertEquals(listOf("idle"), releases)
        assertEquals(0, screenReceivers)
    }

    @Test
    fun `a request after a sleep through the idle time releases as idle, then loads`() {
        request()
        slept += 16 * MINUTE
        request()
        assertEquals(listOf("idle"), releases)
        assertEquals(listOf("first", "idle"), loadWhys)
    }

    @Test
    fun `the minute check catches the idle time a sleep ran through`() {
        request()
        slept += 16 * MINUTE
        pass(LlmService.WATCH_MS)
        assertEquals(listOf("idle"), releases)
    }

    @Test
    fun `low memory at the end of a request releases the model`() {
        lowMemory = true
        request()
        assertEquals(listOf("memory"), releases)
        lowMemory = false
        request()
        assertEquals(listOf("first", "memory"), loadWhys)
    }

    @Test
    fun `low memory found by the minute check releases the model, and the check stops with it`() {
        request()
        pass(LlmService.WATCH_MS)
        assertTrue(native.released.isEmpty()) // normal memory keeps it
        lowMemory = true
        pass(LlmService.WATCH_MS)
        assertEquals(listOf("memory"), releases)
        val reads = memoryReads
        repeat(5) { pass(LlmService.WATCH_MS) }
        assertEquals(reads, memoryReads) // nothing loaded: no more checks
    }

    @Test
    fun `a hot phone releases the model at once, a warm one after the shorter idle time`() {
        request()
        thermal.change(ThermalPolicy.MODERATE)
        settle()
        pass(4 * MINUTE)
        assertTrue(native.released.isEmpty())
        pass(2 * MINUTE)
        assertEquals(listOf("idle"), releases)

        thermal.change(ThermalPolicy.NONE)
        request()
        thermal.change(ThermalPolicy.SEVERE)
        settle()
        assertEquals(listOf("idle", "hot"), releases)
    }

    @Test
    fun `the process going to the cached list releases the model, a hidden UI does not`() {
        request()
        service.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        settle()
        assertTrue(native.released.isEmpty())
        service.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        settle()
        assertEquals(listOf("memory"), releases)
    }

    @Test
    fun `a heat change sets the threads on the loaded model`() {
        request()
        thermal.change(ThermalPolicy.MODERATE)
        settle()
        request()
        assertEquals(1, native.loads.size)
        assertEquals(listOf(ThermalPolicy.WARM_THREADS), native.threadSets)
    }

    @Test
    fun `a library without nativeSetThreads loads the model again for a heat change`() {
        native.noSetThreads = true
        request()
        thermal.change(ThermalPolicy.MODERATE)
        settle()
        request()
        thermal.change(ThermalPolicy.NONE)
        settle()
        request()
        assertEquals(listOf("first", "threads", "threads"), loadWhys)
    }

    private companion object {
        const val MINUTE = 60_000L
        const val MB = 1024L * 1024
    }
}
