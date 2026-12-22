package com.github.dm17ryk.smartaikeyboard.llm

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The client of the model service: what it still sends when its page goes away. */
@RunWith(RobolectricTestRunner::class)
class LlmClientTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val received = ArrayList<Int>()
    private val whys = ArrayList<String?>()
    /** Where the fake service replies: the client's reply messenger. */
    private var replyTo: Messenger? = null

    @Before
    fun fakeService() {
        val service = Messenger(Handler(Looper.getMainLooper()) {
            received += it.what
            whys += it.data.getString(LlmProtocol.KEY_WHY)
            replyTo = it.replyTo
            true
        })
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, LlmService::class.java), service.binder)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `an unload asked for just before the page closes still reaches the service`() {
        val client = LlmClient(app)
        client.unload() // the service is not connected yet: the unload waits for it
        client.close() // the page reloads at once
        idle()
        assertEquals(listOf(LlmProtocol.UNLOAD), received)
        assertEquals(1, shadowOf(app).unboundServiceConnections.size) // and then lets the service go
    }

    @Test
    fun `other requests waiting when the page closes are dropped`() {
        val client = LlmClient(app)
        client.status { }
        client.close()
        idle()
        assertEquals(emptyList<Int>(), received)
        assertEquals(1, shadowOf(app).unboundServiceConnections.size)
    }

    @Test
    fun `a connected client sends the unload and closes at once`() {
        val client = LlmClient(app)
        client.status { }
        idle()
        client.unload()
        client.close()
        idle()
        assertEquals(listOf(LlmProtocol.STATUS, LlmProtocol.UNLOAD), received)
        assertEquals(1, shadowOf(app).unboundServiceConnections.size)
    }

    @Test
    fun `an unload for a keyboard hidden on a hot phone says so, a page's says nothing`() {
        val client = LlmClient(app)
        client.unload(hiddenHot = true)
        client.unload()
        idle()
        assertEquals(listOf(LlmProtocol.UNLOAD, LlmProtocol.UNLOAD), received)
        assertEquals(listOf(LlmProtocol.WHY_HIDDEN_HOT, null), whys)
        client.close()
    }

    @Test
    fun `every load is logged, also one whose page has closed and one that failed`() {
        // Read through Debug mode's log, which the Play build does not have (#180).
        Assume.assumeTrue(Distribution.DEBUG_MODE)
        val wasPaused = DebugLog.paused // a keyboard test before this one may have left a private field's pause
        DebugLog.paused = false
        DebugLog.setEnabled(app, true)
        try {
            val client = LlmClient(app)
            val id = client.generate("/models/gemma.gguf", NativeLlm.Device.AUTO, "prompt", 16, 0.7f, object : LlmClient.Listener {})
            idle()
            val service = replyTo!!
            client.close() // the page closed while the model loads: no listener is left
            service.send(load(LlmProtocol.LOADED, id, "ctx"))
            service.send(load(LlmProtocol.ERROR, id, "retry").apply { data.putBoolean(LlmProtocol.KEY_MODEL_FAILED, true) })
            idle()

            val loads = DebugLog.recentEvents().map(::JSONObject).filter { it.getString("e") == "llm_load" }.takeLast(2)
            assertEquals(listOf("ctx" to false, "retry" to true), loads.map { it.getString("why") to it.getBoolean("failed") })
            assertEquals(listOf(4210L, 4210L), loads.map { it.getLong("ms") })
            assertEquals(listOf(1536, 1536), loads.map { it.getInt("headroom") })
        } finally {
            DebugLog.setEnabled(app, false)
            DebugLog.paused = wasPaused
        }
    }

    /** A LOADED, or a failed load's ERROR, as LlmService sends it. */
    private fun load(what: Int, id: Int, why: String) = Message.obtain(null, what, id, 0).apply {
        data = Bundle().apply {
            putString(LlmProtocol.KEY_WHY, why)
            putLong(LlmProtocol.KEY_MILLIS, 4210L)
            putInt(LlmProtocol.KEY_N_CTX, LlmService.N_CTX)
            putInt(LlmProtocol.KEY_THREADS, ThermalPolicy.FULL_THREADS)
            putInt(LlmProtocol.KEY_HEADROOM_MB, 1536)
        }
    }
}
