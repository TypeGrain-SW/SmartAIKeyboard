package com.github.dm17ryk.smartaikeyboard.llm

import android.app.ActivityManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat

/**
 * Runs the model in its own process (":llm", see the manifest): the model takes gigabytes and a GPU
 * or NPU driver fault kills the process it runs in, which must never be the keyboard's.
 *
 * Clients talk to it through LlmClient with the messages in LlmProtocol. One request runs at a time on
 * the worker thread; a cancel is handled at once on the main thread. The model stays loaded between
 * requests of every feature, and across keyboard hides below a severe status, and is released
 * ThermalPolicy.idleMs after the last one (15 minutes; 5 on a warm phone), at once when the phone runs
 * low on memory or gets too hot (#645). ModelKeeper decides when it loads again, and why.
 *
 * While a model is loaded, a check runs at the end of each request, every [WATCH_MS] and when the
 * screen comes on: free memory (ModelKeeper.lowOnMemory; Android 14 sends no low-memory trim level to
 * a bound process) and the idle time by the clock that counts deep sleep (the idle timer counts uptime,
 * which stops in deep sleep).
 *
 * The phone's temperature (#148, ThermalPolicy) sets each run's threads and answer limit; when the phone is
 * too hot, no run starts and a running one stops with ThermalPolicy.HOT_MESSAGE. Clients ask for the answer
 * length they want and this service alone applies the limits, read when the model has loaded; a DONE says
 * whether they slowed the run (LlmProtocol.KEY_SLOWED). A new thread count is set on the loaded model.
 */
class LlmService : Service() {
    private val worker = HandlerThread("llm-worker").apply { start() }
    private val work = Handler(worker.looper)
    private val incoming = Messenger(Handler(Looper.getMainLooper()) { onMessage(it); true })

    /** The engine; a fake in tests, set before onCreate. */
    @VisibleForTesting internal var native: LlmNative = LlmNative.REAL
    /** The phone's memory now, or null when unknown; a fake in tests. */
    @VisibleForTesting internal var memory: () -> ModelKeeper.Memory? = { readMemory() }
    /** The thermal status source; a fake in tests, set before onCreate. */
    @VisibleForTesting internal var thermalSource: (Context) -> ThermalWatch = ThermalWatch::create
    /** The clock of the idle time: it must count deep sleep. A fake in tests. */
    @VisibleForTesting internal var clock: () -> Long = SystemClock::elapsedRealtime
    /** The worker's looper, for the tests; kept, as the thread gives it only while it runs. */
    @VisibleForTesting internal val workLooper: Looper = worker.looper

    /**
     * Guards [handle] and the start of a request: a cancel or a heat stop on the main thread sets the
     * native engine's stop flag only while holding it, and only while a request runs; a request start
     * clears that flag while holding it. The keeper's engine clears the handle while holding it before
     * freeing the engine, so a cancel never touches a freed engine. The end of a request does not take it: it is
     * atomic on its own (see RunningRequest).
     */
    private val lock = Any()
    private var handle = 0L
    /** The request in the engine and whether the heat stopped it; started and ended in generate(). */
    private val running = RunningRequest()
    /**
     * The requests received and not yet ended, and which of them the client cancelled: a cancel can come
     * while a request waits or loads. A cancel for one that has already ended is dropped (#186).
     */
    private val requests = OpenRequests()
    private var loadedDevice = ""
    private val idleRelease = Runnable { releaseIfIdle() }
    /** The check every [WATCH_MS] while a model is loaded (see the class). */
    private val watch: Runnable = object : Runnable {
        override fun run() {
            recheck()
            if (keeper.handle != 0L) work.postDelayed(this, WATCH_MS)
        }
    }
    /** The screen came on: the phone may have slept through the idle time (see the class). */
    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = recheck()
    }
    /** Guards [screenWatched] and [destroyed]: the worker registers [screenOn], onDestroy unregisters it. */
    private val screenLock = Any()
    private var screenWatched = false
    private var destroyed = false
    /** Whether NativeLlm.nativeSetThreads is in the library (it is from version 5 on). */
    private var canSetThreads = true
    private lateinit var thermal: ThermalWatch

    /**
     * Loads, keeps and releases the model (worker thread only). Its engine sets [handle] under [lock]
     * once a model has loaded, and clears it there before the engine is freed.
     */
    private val keeper = ModelKeeper(object : ModelKeeper.Engine {
        override fun load(path: String, device: Int, nCtx: Int, threads: Int): Long {
            val h = native.load(path, device, nCtx, threads)
            if (h != 0L) synchronized(lock) { handle = h }
            return h
        }

        override fun setThreads(handle: Long, threads: Int): Boolean {
            if (!canSetThreads) return false
            return try {
                native.setThreads(handle, threads)
                true
            } catch (e: UnsatisfiedLinkError) {
                Log.w(TAG, "The native library cannot set the threads; the model loads again instead", e)
                canSetThreads = false
                false
            }
        }

        override fun release(handle: Long) {
            synchronized(lock) { this@LlmService.handle = 0L }
            native.release(handle)
        }
    })

    override fun onCreate() {
        super.onCreate()
        thermal = thermalSource(this).also { it.start(::onThermal) }
    }

    override fun onBind(intent: Intent?): IBinder = incoming.binder

    override fun onDestroy() {
        thermal.stop()
        synchronized(screenLock) { destroyed = true }
        watchScreen(false)
        work.post { releaseModel(ModelKeeper.Why.UNLOAD) }
        worker.quitSafely()
        super.onDestroy()
    }

    /**
     * The process is in the cached list: the model's gigabytes go back at once (#645). Low memory while
     * a keyboard is bound is caught by [recheck] instead (see ModelKeeper.releasesOnTrim).
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (ModelKeeper.releasesOnTrim(level)) work.post { releaseModel(ModelKeeper.Why.MEMORY) }
    }

    private fun onMessage(msg: Message) {
        val replyTo = msg.replyTo ?: return
        // The message is recycled once this returns, so everything the worker needs is copied now.
        val id = msg.arg1
        val data = Bundle(msg.data)
        when (msg.what) {
            LlmProtocol.STATUS -> work.post { replyStatus(replyTo, id) }
            LlmProtocol.GENERATE -> {
                requests.open(replyTo.binder, id)
                work.post { generate(replyTo, id, data) }
            }
            LlmProtocol.CANCEL -> cancel(replyTo, id)
            LlmProtocol.UNLOAD -> {
                val why = if (data.getString(LlmProtocol.KEY_WHY) == LlmProtocol.WHY_HIDDEN_HOT) ModelKeeper.Why.HIDDEN_HOT else ModelKeeper.Why.UNLOAD
                work.post { releaseModel(why) }
            }
        }
    }

    /** Stops [to]'s request [id] while it is open; a cancel that crossed its DONE in flight is dropped. */
    private fun cancel(to: Messenger, id: Int) {
        if (!requests.cancel(to.binder, id)) return
        synchronized(lock) {
            if (running.isRunning(id) && handle != 0L) native.cancel(handle)
        }
    }

    /**
     * The phone's heat changed. The idle release follows it on the worker, after a running answer: at
     * once on a hot phone, sooner on a warm one (ThermalPolicy.idleMs). When the phone got too hot, the
     * running answer stops cleanly (what is written so far stays with the client). Only a request still
     * in the engine is marked: one whose engine call has returned is not.
     */
    private fun onThermal(status: Int) {
        work.post { if (ThermalPolicy.tooHot(thermal.status())) releaseModel(ModelKeeper.Why.HOT) else scheduleIdleRelease() }
        if (!ThermalPolicy.tooHot(status)) return
        synchronized(lock) {
            if (handle == 0L) return
            val id = running.overheat() ?: return
            Log.i(TAG, "Stopping request $id: thermal status ${ThermalPolicy.name(status)}")
            native.cancel(handle)
        }
    }

    private fun replyStatus(to: Messenger, id: Int) {
        val available = native.ensureLoaded(this)
        send(to, LlmProtocol.STATUS_REPLY, id, Bundle().apply {
            putBoolean(LlmProtocol.KEY_AVAILABLE, available)
            putString(LlmProtocol.KEY_DEVICES, if (available) native.devices() else "")
            putString(LlmProtocol.KEY_DEVICE, loadedDevice)
        })
    }

    private fun generate(to: Messenger, id: Int, data: Bundle) {
        work.removeCallbacks(idleRelease)
        // The idle timer counts uptime, which stops in deep sleep: a request after a long sleep finds the
        // idle time over, and the model goes as idle before it loads again (#645).
        keeper.releaseIfIdle(clock(), thermal.status())?.let(::released)
        try {
            if (!native.ensureLoaded(this)) {
                error(to, id, LlmFailure.unsupported(NativeLlm.obstacle()))
                return
            }
            val path = data.getString(LlmProtocol.KEY_MODEL_PATH).orEmpty()
            val device = data.getInt(LlmProtocol.KEY_DEVICE_CHOICE)
            val nCtx = contextFor(data.getInt(LlmProtocol.KEY_N_CTX, 0))
            if (requests.isCancelled(to.binder, id)) return done(to, id, NOTHING_DONE)
            // The limits are read again after loading, which takes seconds (the phone may have warmed up).
            // They are the same for every model (#327): the heat, the answer length and the idle release.
            val limits = ThermalPolicy.prepare(thermal::status, data.getInt(LlmProtocol.KEY_MAX_TOKENS, 256)) { threads ->
                loadUnlessCancelled(to, id, path, device, threads, nCtx)
            } ?: return
            if (!limits.allowed) return hot(to, id)
            // This is the only place a request starts running, and it starts only if Stop was not pressed
            // (while loading, or just now). The check, the reset of the engine's stop flag and the start are
            // one step under the lock cancel() and onThermal() take to set that flag, so a stop lands either
            // before (nothing starts; a heat change is caught by the check below) or after: then the flag
            // stays set (only the next start clears it) and the engine stops at its next check, also while
            // it reads the prompt.
            val started = synchronized(lock) {
                running.startUnlessCancelled(id, cancelled = { requests.isCancelled(to.binder, it) }, resetEngineStop = { native.resetCancel(handle) })
            }
            if (!started) return done(to, id, NOTHING_DONE)
            // After the start on purpose: a change to severe just before the start is seen here, one just
            // after it by onThermal(). Returning here ends the request in finally; a stop flag set
            // meanwhile only stays set until the next start clears it.
            if (ThermalPolicy.tooHot(thermal.status())) return hot(to, id)
            val stats = run(to, id, data, limits.maxTokens, nCtx)
            // The engine returned: the request ends at once, without waiting for the lock, in one atomic
            // step with onThermal()'s mark (see RunningRequest). A heat stop from here on finds nothing,
            // so it cannot turn a finished answer into a hot one; if it set the engine's stop flag just
            // before, the flag stays set only until the next start clears it.
            val hot = running.finish()
            when {
                hot -> hot(to, id)
                stats == null -> error(to, id, LlmFailure.failed(native.lastError()))
                else -> done(
                    to, id, stats, slowed = limits.slowed,
                    cutOff = NativeLlm.Stats.parse(stats)?.cutOff(limits.maxTokens, nCtx) == true,
                )
            }
        } finally {
            running.finish()
            requests.close(to.binder, id)
            // The idle time counts from the end of the last request, of any feature (#645).
            keeper.finished(clock())
            releaseIfLowOnMemory()
            scheduleIdleRelease()
        }
    }

    /** (Re)starts the idle release for the heat now (ThermalPolicy.idleMs); nothing when no model is loaded. */
    private fun scheduleIdleRelease() {
        work.removeCallbacks(idleRelease)
        val delay = keeper.idleDelay(clock(), thermal.status()) ?: return
        work.postDelayed(idleRelease, delay)
    }

    /**
     * The idle timer fired, or a check runs: the model goes unless the idle time for the heat now is not
     * over yet (the phone cooled down since the timer was set, so it is longer); then the timer waits on.
     */
    private fun releaseIfIdle() {
        val why = keeper.releaseIfIdle(clock(), thermal.status())
        if (why != null) released(why) else scheduleIdleRelease()
    }

    /** The model goes when the phone is low on memory (ModelKeeper.lowOnMemory); nothing when none is loaded. */
    private fun releaseIfLowOnMemory() {
        if (keeper.handle == 0L) return
        val now = memory() ?: return
        if (ModelKeeper.lowOnMemory(now)) releaseModel(ModelKeeper.Why.MEMORY)
    }

    /** The check of the class doc: the idle time by the clock that counts deep sleep, then the memory. */
    private fun recheck() {
        if (keeper.handle == 0L) return
        releaseIfIdle()
        releaseIfLowOnMemory()
    }

    /** A model is loaded: the check runs every [WATCH_MS] and when the screen comes on, until it is released. */
    private fun startWatching() {
        work.removeCallbacks(watch)
        work.postDelayed(watch, WATCH_MS)
        watchScreen(true)
    }

    private fun stopWatching() {
        work.removeCallbacks(watch)
        watchScreen(false)
    }

    /**
     * Registers [screenOn] (delivered on the worker) or unregisters it. Under [screenLock], so onDestroy
     * unregisters it before the service context goes, and the worker never registers it after that.
     */
    private fun watchScreen(on: Boolean) {
        synchronized(screenLock) {
            if (on == screenWatched || (on && destroyed)) return
            if (on) {
                ContextCompat.registerReceiver(
                    this, screenOn, IntentFilter(Intent.ACTION_SCREEN_ON), null, work, ContextCompat.RECEIVER_NOT_EXPORTED,
                )
            } else {
                unregisterReceiver(screenOn)
            }
            screenWatched = on
        }
    }

    private fun readMemory(): ModelKeeper.Memory? {
        val am = getSystemService(ActivityManager::class.java) ?: return null
        val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return ModelKeeper.Memory(info.availMem, info.threshold, info.lowMemory)
    }

    /**
     * The run ended; [slowed] when the phone's heat held the run below full speed, [cutOff] when the
     * answer stopped at its length limit rather than at its end (the engine reports both as success).
     */
    private fun done(to: Messenger, id: Int, stats: String, slowed: Boolean = false, cutOff: Boolean = false) {
        send(to, LlmProtocol.DONE, id, Bundle().apply {
            putString(LlmProtocol.KEY_STATS, stats)
            putBoolean(LlmProtocol.KEY_SLOWED, slowed)
            putBoolean(LlmProtocol.KEY_CUT_OFF, cutOff)
        })
    }

    /**
     * One load for ThermalPolicy.prepare(): checked before each one, so a request cancelled during an
     * earlier load (Stop, or the keyboard hid) gets the empty DONE and loads nothing more. False after
     * reporting the DONE or the error, which ends the preparation.
     */
    private fun loadUnlessCancelled(to: Messenger, id: Int, path: String, device: Int, threads: Int, nCtx: Int): Boolean {
        if (requests.isCancelled(to.binder, id)) {
            done(to, id, NOTHING_DONE)
            return false
        }
        return ensureModel(to, id, path, device, threads, nCtx)
    }

    /**
     * Readies the model for this request (ModelKeeper.ensure): loads it only when nothing is loaded, it is
     * another model or device, or the request needs more context; a new [threads] is set on the loaded
     * model. LOADING, LOADED and a failed load's ERROR say why it loaded (LlmProtocol.KEY_WHY). False after
     * reporting the error: a model that does not load is reported as failed (LlmProtocol.KEY_MODEL_FAILED),
     * so the client goes back to the default (#327).
     */
    private fun ensureModel(to: Messenger, id: Int, path: String, device: Int, threads: Int, nCtx: Int): Boolean {
        var start = 0L
        val result = keeper.ensure(path, device, nCtx, threads) { why ->
            loadedDevice = ""
            send(to, LlmProtocol.LOADING, id, Bundle().apply { putString(LlmProtocol.KEY_WHY, why.logName) })
            start = SystemClock.elapsedRealtime()
        }
        val load = { why: ModelKeeper.Why ->
            Bundle().apply {
                putLong(LlmProtocol.KEY_MILLIS, SystemClock.elapsedRealtime() - start)
                putString(LlmProtocol.KEY_WHY, why.logName)
                putInt(LlmProtocol.KEY_N_CTX, nCtx)
                putInt(LlmProtocol.KEY_THREADS, threads)
                memory()?.let { putInt(LlmProtocol.KEY_HEADROOM_MB, ModelKeeper.headroomMb(it)) }
            }
        }
        when (result) {
            ModelKeeper.Result.Kept -> return true
            is ModelKeeper.Result.Failed -> {
                stopWatching()
                send(to, LlmProtocol.ERROR, id, load(result.why).apply {
                    putFailure(LlmFailure.notLoaded(native.lastError()))
                    putBoolean(LlmProtocol.KEY_MODEL_FAILED, true)
                })
                return false
            }
            is ModelKeeper.Result.Loaded -> {
                val reply = load(result.why)
                val ms = reply.getLong(LlmProtocol.KEY_MILLIS)
                loadedDevice = native.usedDevice(keeper.handle)
                Log.i(TAG, "Loaded the model (${result.why.logName}) with $threads threads, context $nCtx, in $ms ms")
                startWatching()
                send(to, LlmProtocol.LOADED, id, reply.apply { putString(LlmProtocol.KEY_DEVICE, loadedDevice) })
                return true
            }
        }
    }

    /**
     * Streams one answer of at most [maxTokens] to the client, in the request's own [nCtx] (the loaded
     * model may have more): the stats line, or null when the engine failed or was stopped (generate()
     * reports which). [id] is already running (see generate()).
     */
    private fun run(to: Messenger, id: Int, data: Bundle, maxTokens: Int, nCtx: Int): String? {
        val prompt = data.getString(LlmProtocol.KEY_PROMPT).orEmpty().toByteArray(Charsets.UTF_8)
        val h = synchronized(lock) { handle }
        return native.generate(
            h, prompt,
            maxTokens,
            nCtx,
            data.getFloat(LlmProtocol.KEY_TEMPERATURE, 0.7f),
            0.95f,
            SystemClock.elapsedRealtime().toInt(),
        ) { utf8 ->
            // The engine's own flag stops it (see generate()); this also stops the stream on a cancel or a
            // heat stop and when the client went away. stoppedByHeat() is a lock-free read (see
            // RunningRequest), so streaming never waits for the lock.
            !requests.isCancelled(to.binder, id) && !running.stoppedByHeat(id) &&
                send(to, LlmProtocol.PIECE, id, Bundle().apply { putString(LlmProtocol.KEY_TEXT, String(utf8, Charsets.UTF_8)) })
        }
    }

    /** Frees the model now, for [why]; nothing when none is loaded. Worker thread only. */
    private fun releaseModel(why: ModelKeeper.Why) {
        if (keeper.release(why)) released(why)
    }

    /** The model was freed: no idle timer or check for it, and the log says why. */
    private fun released(why: ModelKeeper.Why) {
        work.removeCallbacks(idleRelease)
        stopWatching()
        loadedDevice = ""
        Log.i(TAG, "Released the model (${why.logName})")
    }

    /** The phone is too hot: an ERROR flagged hot, with no text (the client says it; see LlmProtocol.KEY_HOT). */
    private fun hot(to: Messenger, id: Int) {
        send(to, LlmProtocol.ERROR, id, Bundle().apply { putBoolean(LlmProtocol.KEY_HOT, true) })
    }

    private fun error(to: Messenger, id: Int, failure: LlmFailure) {
        send(to, LlmProtocol.ERROR, id, Bundle().apply { putFailure(failure) })
    }

    /** [failure] in an ERROR: the keyboard's English sentence, and its reason and detail for Settings (#775). */
    private fun Bundle.putFailure(failure: LlmFailure) {
        putString(LlmProtocol.KEY_TEXT, failure.english)
        putString(LlmProtocol.KEY_REASON, failure.kind.code)
        putString(LlmProtocol.KEY_DETAIL, failure.detail)
    }

    private fun send(to: Messenger, what: Int, id: Int, data: Bundle): Boolean = try {
        to.send(Message.obtain(null, what, id, 0).apply { this.data = data })
        true
    } catch (e: RemoteException) {
        false
    }

    internal companion object {
        const val TAG = "TypegrainLlm"
        /**
         * The context every model runs with; a model trained for less gets its own (#327). Every feature
         * asks for its model's context, so they all share one loaded model (#645); its KV cache at this
         * size is about 70-90 MB for Gemma 4 E4B, against 4.8 GB of weights.
         */
        const val N_CTX = 2048
        /** The least context a request may ask for: the prompts alone take a few hundred tokens. */
        const val MIN_CTX = 512
        /**
         * How often the memory and idle check runs while a model is loaded (see the class): often enough
         * to free the memory before the system starts killing apps, rarely enough to cost nothing.
         */
        const val WATCH_MS = 60_000L

        /** The context for a request that asked for [requested] (0: no wish): at most [N_CTX]. */
        fun contextFor(requested: Int) = if (requested <= 0) N_CTX else requested.coerceIn(MIN_CTX, N_CTX)
        /** Stats for a request stopped before the model wrote anything (see NativeLlm.Stats.parse). */
        const val NOTHING_DONE = "0 0 0 0"
    }
}
