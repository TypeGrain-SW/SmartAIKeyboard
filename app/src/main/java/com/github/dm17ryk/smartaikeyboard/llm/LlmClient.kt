package com.github.dm17ryk.smartaikeyboard.llm

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog

/**
 * Talks to LlmService in the ":llm" process. Callbacks arrive on the main thread. Requests sent before
 * the service is connected wait for it. If the model process dies (a driver fault, a memory kill), the
 * running request ends with an error and the next one starts the process again.
 */
class LlmClient(context: Context) {
    /** What the phone can run: whether the libraries loaded, and the devices they found (NPU HTP0, GPU…). */
    data class Status(val available: Boolean, val devices: List<String>, val loadedDevice: String)

    /** One request's progress. Every request ends with exactly one of onDone, onError or onHot. */
    interface Listener {
        fun onLoading() {}
        fun onLoaded(device: String, millis: Long) {}
        fun onPiece(text: String) {}
        fun onDone(stats: NativeLlm.Stats?) {}

        /**
         * The answer is complete; [slowed] when the phone's heat held the run below full speed, as the
         * service applied it (LlmProtocol.KEY_SLOWED). By default it is [onDone] without it.
         */
        fun onDone(stats: NativeLlm.Stats?, slowed: Boolean) = onDone(stats)

        /**
         * As above; [cutOff] when the answer stopped at its length limit, not at its end
         * (LlmProtocol.KEY_CUT_OFF): it is incomplete. By default it is [onDone] without it.
         */
        fun onDone(stats: NativeLlm.Stats?, slowed: Boolean, cutOff: Boolean) = onDone(stats, slowed)
        fun onError(message: String) {}

        /**
         * The model itself failed (#327): it did not load, or the model process stopped while running it
         * (a driver fault, a memory kill, a damaged file). By default it is [onError].
         */
        fun onModelFailed(message: String) = onError(message)

        /** [onError] with why as a value (#775), for a screen that words it itself; by default its English sentence. */
        fun onError(failure: LlmFailure) = onError(failure.english)

        /** [onModelFailed] with why as a value (#775); by default its English sentence. */
        fun onModelFailed(failure: LlmFailure) = onModelFailed(failure.english)

        /**
         * The phone was too hot (#148): the run did not start, or the heat stopped it (what was written so
         * far stays). The service sends this as a flag, not as text, so the screen chooses the words; by
         * default it is an error with ThermalPolicy.HOT_MESSAGE.
         */
        fun onHot() = onError(ThermalPolicy.HOT_MESSAGE)
    }

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val replies = Messenger(Handler(Looper.getMainLooper()) { onReply(it); true })
    private val listeners = HashMap<Int, Listener>()
    private val statusCallbacks = HashMap<Int, (Status) -> Unit>()
    private val pending = ArrayList<Message>()
    private var service: Messenger? = null
    private var bound = false

    /** Closed while an unload waits for the service: unbind once it is sent. */
    private var closing = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = Messenger(binder)
            pending.forEach { sendNow(it) }
            pending.clear()
            if (closing) unbind()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            failAll(LlmFailure.processStopped(), modelFailed = true)
        }
    }

    fun status(callback: (Status) -> Unit) {
        val id = RequestIds.next()
        statusCallbacks[id] = callback
        send(Message.obtain(null, LlmProtocol.STATUS, id, 0))
    }

    /**
     * Starts an answer to a formatted prompt; returns the request id for cancel(). Ids come from
     * [RequestIds], so no other client's request has the same one.
     */
    fun generate(
        modelPath: String, device: NativeLlm.Device, prompt: String, maxTokens: Int, temperature: Float, listener: Listener,
        contextTokens: Int = 0,
    ): Int {
        val id = RequestIds.next()
        listeners[id] = listener
        send(Message.obtain(null, LlmProtocol.GENERATE, id, 0).apply {
            data = Bundle().apply {
                putString(LlmProtocol.KEY_MODEL_PATH, modelPath)
                putInt(LlmProtocol.KEY_N_CTX, contextTokens)
                putInt(LlmProtocol.KEY_DEVICE_CHOICE, device.ordinal)
                putString(LlmProtocol.KEY_PROMPT, prompt)
                putInt(LlmProtocol.KEY_MAX_TOKENS, maxTokens)
                putFloat(LlmProtocol.KEY_TEMPERATURE, temperature)
            }
        })
        return id
    }

    fun cancel(id: Int) {
        if (listeners.containsKey(id)) send(Message.obtain(null, LlmProtocol.CANCEL, id, 0))
    }

    /**
     * Frees the model's memory now instead of after the idle timeout. [hiddenHot]: the keyboard hid on a
     * hot phone (ThermalPolicy.unloadWhenHidden), which the next load then gives as its reason (#645).
     */
    fun unload(hiddenHot: Boolean = false) = send(Message.obtain(null, LlmProtocol.UNLOAD, 0, 0).apply {
        if (hiddenHot) data = Bundle().apply { putString(LlmProtocol.KEY_WHY, LlmProtocol.WHY_HIDDEN_HOT) }
    })

    /**
     * Lets the service go; requests still waiting for it are dropped. An unload still waiting is not: a
     * page that unloads and reloads at once (Use, Delete) closes before the service connects, and the
     * keyboard's model (several GB) would stay until the idle release. The client then stays bound
     * until it is sent.
     */
    fun close() {
        listeners.clear()
        statusCallbacks.clear()
        val unload = pending.firstOrNull { it.what == LlmProtocol.UNLOAD }
        pending.clear()
        if (unload != null && bound && service == null) {
            pending += unload
            closing = true
            return
        }
        unbind()
    }

    private fun unbind() {
        if (bound) app.unbindService(connection)
        bound = false
        service = null
        closing = false
    }

    private fun send(msg: Message) {
        msg.replyTo = replies
        if (service != null) {
            sendNow(msg)
            return
        }
        pending.add(msg)
        if (!bound) bound = app.bindService(Intent(app, LlmService::class.java), connection, Context.BIND_AUTO_CREATE)
        if (!bound) main.post { failAll(LlmFailure.notStarted()) }
    }

    private fun sendNow(msg: Message) {
        try {
            service?.send(msg)
        } catch (e: RemoteException) {
            failAll(LlmFailure.stopped())
        }
    }

    private fun onReply(msg: Message) {
        val id = msg.arg1
        val data = msg.data
        if (msg.what == LlmProtocol.STATUS_REPLY) {
            statusCallbacks.remove(id)?.invoke(Status(
                data.getBoolean(LlmProtocol.KEY_AVAILABLE),
                data.getString(LlmProtocol.KEY_DEVICES).orEmpty().lines().filter { it.isNotBlank() },
                data.getString(LlmProtocol.KEY_DEVICE).orEmpty(),
            ))
            return
        }
        // Every load is logged, also one whose request has gone (its page closed, the keyboard hid) and
        // one that failed: a failed load's ERROR says why it loaded too.
        val failedLoad = msg.what == LlmProtocol.ERROR && data.containsKey(LlmProtocol.KEY_WHY)
        if (msg.what == LlmProtocol.LOADED || failedLoad) logLoad(data, failedLoad)
        val listener = listeners[id] ?: return
        when (msg.what) {
            LlmProtocol.LOADING -> listener.onLoading()
            LlmProtocol.LOADED -> listener.onLoaded(data.getString(LlmProtocol.KEY_DEVICE).orEmpty(), data.getLong(LlmProtocol.KEY_MILLIS))
            LlmProtocol.PIECE -> listener.onPiece(data.getString(LlmProtocol.KEY_TEXT).orEmpty())
            LlmProtocol.DONE -> {
                listeners.remove(id)
                listener.onDone(
                    NativeLlm.Stats.parse(data.getString(LlmProtocol.KEY_STATS).orEmpty()),
                    data.getBoolean(LlmProtocol.KEY_SLOWED),
                    data.getBoolean(LlmProtocol.KEY_CUT_OFF),
                )
            }
            LlmProtocol.ERROR -> {
                listeners.remove(id)
                val failure = failureOf(data)
                when {
                    data.getBoolean(LlmProtocol.KEY_HOT) -> listener.onHot()
                    data.getBoolean(LlmProtocol.KEY_MODEL_FAILED) -> listener.onModelFailed(failure)
                    else -> listener.onError(failure)
                }
            }
        }
    }

    /**
     * Debug mode: why the model loaded (#645), how long it took, how, whether it [failed], and the free
     * memory above the low-memory threshold after it (MB, coarse; when known); never any text.
     */
    private fun logLoad(data: Bundle, failed: Boolean) {
        val fields = mutableListOf<Pair<String, Any?>>(
            "why" to data.getString(LlmProtocol.KEY_WHY), "ms" to data.getLong(LlmProtocol.KEY_MILLIS),
            "ctx" to data.getInt(LlmProtocol.KEY_N_CTX), "threads" to data.getInt(LlmProtocol.KEY_THREADS), "failed" to failed,
        )
        if (data.containsKey(LlmProtocol.KEY_HEADROOM_MB)) fields += "headroom" to data.getInt(LlmProtocol.KEY_HEADROOM_MB)
        DebugLog.event("llm_load", *fields.toTypedArray())
    }

    /** Why an ERROR ended its request: its reason and the engine's words, and the keyboard's English sentence. */
    private fun failureOf(data: Bundle): LlmFailure {
        val text = data.getString(LlmProtocol.KEY_TEXT).orEmpty().ifBlank { LlmFailure.FAILED_TEXT }
        return LlmFailure(LlmFailure.Kind.of(data.getString(LlmProtocol.KEY_REASON)), text, data.getString(LlmProtocol.KEY_DETAIL).orEmpty())
    }

    /** Ends every open request with [failure]; [modelFailed] when the model process went down with them. */
    private fun failAll(failure: LlmFailure, modelFailed: Boolean = false) {
        val waiting = listeners.values.toList()
        listeners.clear()
        waiting.forEach { if (modelFailed) it.onModelFailed(failure) else it.onError(failure) }
        val statuses = statusCallbacks.values.toList()
        statusCallbacks.clear()
        statuses.forEach { it(Status(false, emptyList(), "")) }
    }
}
