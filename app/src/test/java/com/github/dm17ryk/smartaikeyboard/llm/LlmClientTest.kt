package com.github.dm17ryk.smartaikeyboard.llm

import android.app.Application
import android.content.ComponentName
import android.os.Handler
import android.os.Looper
import android.os.Messenger
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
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

    @Before
    fun fakeService() {
        val service = Messenger(Handler(Looper.getMainLooper()) {
            received += it.what
            whys += it.data.getString(LlmProtocol.KEY_WHY)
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
}
