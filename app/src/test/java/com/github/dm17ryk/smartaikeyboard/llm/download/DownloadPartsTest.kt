package com.github.dm17ryk.smartaikeyboard.llm.download

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpResponse
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem.State
import com.github.dm17ryk.smartaikeyboard.llm.download.NetworkRule.Decision
import com.github.dm17ryk.smartaikeyboard.settings.progressText
import com.github.dm17ryk.smartaikeyboard.settings.speed
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.IOException

/** The downloader's smaller parts (#327): the Wi-Fi rule, saved items, the notification, links. */
@RunWith(RobolectricTestRunner::class)
class DownloadPartsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val item = DownloadItem(
        id = "dl-1", name = "Qwen2.5 1.5B Instruct", fileName = "q-Q4_K_M.gguf", url = "https://huggingface.co/a/b/resolve/r/q-Q4_K_M.gguf",
        totalBytes = 2_000_000_000, sha256 = "f".repeat(64), quant = "Q4_K_M", tags = listOf("tools"), state = State.RUNNING,
        doneBytes = 1_200_000_000, bytesPerSecond = 8_500_000, validator = "\"v1\"", finishedAt = 5,
    )

    @After
    fun tearDown() {
        Connectivity.stateForTests = null
        context.getSharedPreferences(ModelStore.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `Wi-Fi only unless mobile data is allowed, and nothing offline`() {
        val wifi = NetworkState(connected = true, metered = false)
        val mobile = NetworkState(connected = true, metered = true)
        val none = NetworkState(connected = false, metered = false)
        assertEquals(Decision.GO, NetworkRule.decide(wifi, allowMobileData = false))
        assertEquals(Decision.WAIT_FOR_WIFI, NetworkRule.decide(mobile, allowMobileData = false))
        assertEquals(Decision.GO, NetworkRule.decide(mobile, allowMobileData = true))
        assertEquals(Decision.OFFLINE, NetworkRule.decide(none, allowMobileData = true))
    }

    @Test
    fun `the mobile data setting is off until the user turns it on`() {
        Connectivity.stateForTests = NetworkState(connected = true, metered = true)
        assertFalse(DownloadPrefs.allowMobileData(context))
        assertEquals(Decision.WAIT_FOR_WIFI, DownloadPrefs.decide(context))
        DownloadPrefs.setAllowMobileData(context, true)
        assertEquals(Decision.GO, DownloadPrefs.decide(context))
    }

    @Test
    fun `an item is saved and read back, without its speed`() {
        val back = DownloadItem.fromJson(JSONObject(item.toJson().toString()))
        assertEquals(item.copy(bytesPerSecond = 0), back)
        val failed = item.copy(state = State.FAILED, failure = Failure.NO_SPACE, sha256 = null, validator = null)
        assertEquals(failed.copy(bytesPerSecond = 0), DownloadItem.fromJson(failed.toJson()))
        assertNull(DownloadItem.fromJson(JSONObject().put("id", "x")))
        assertNull(DownloadItem.fromJson(JSONObject(item.toJson().toString()).put("state", "EXPLODED")))
    }

    @Test
    fun `the queue's store keeps the list in the models' prefs`() {
        val prefs = context.getSharedPreferences(ModelStore.PREFS, Context.MODE_PRIVATE)
        PrefsQueueStore(prefs).save(listOf(item))
        assertEquals(listOf(item.copy(bytesPerSecond = 0)), PrefsQueueStore(prefs).load())
        prefs.edit().putString("downloads", "{not a list").commit()
        assertTrue(PrefsQueueStore(prefs).load().isEmpty())
    }

    @Test
    fun `progress shows done, total, percent and speed`() {
        assertEquals(60, item.percent)
        assertEquals("1.2 GB of 2.0 GB · 60 % · 8.5 MB/s", context.progressText(item))
        assertEquals("386 MB", context.progressText(item.copy(totalBytes = -1, doneBytes = 386_000_000, bytesPerSecond = 0)))
        assertEquals(-1, item.copy(totalBytes = -1).percent)
        assertEquals("300 KB/s", context.speed(300_000))
    }

    @Test
    fun `the notification names the running download and how many more there are`() {
        val waiting = item.copy(id = "2", state = State.WAITING_WIFI)
        assertEquals(DownloadNotice("Downloading Qwen2.5 1.5B Instruct", "1.2 GB of 2.0 GB · 60 % · 8.5 MB/s · 1 more", 60),
            DownloadNotice.of(context, listOf(waiting, item)))
        assertEquals("Waiting for Wi-Fi", DownloadNotice.of(context, listOf(waiting)).text)
        assertEquals("Nothing to download", DownloadNotice.of(context, listOf(item.copy(state = State.DONE))).text)
    }

    @Test
    fun `only queued, running, waiting and checking downloads count as active`() {
        val active = setOf(State.QUEUED, State.RUNNING, State.WAITING_WIFI, State.WAITING_NETWORK, State.CHECKING)
        State.entries.forEach { assertEquals(it.name, it in active, item.copy(state = it).active) }
    }

    @Test
    fun `downloads restored after the app was stopped start the download service again`() {
        Connectivity.stateForTests = NetworkState(connected = false, metered = false) // nothing really downloads
        val prefs = context.getSharedPreferences(ModelStore.PREFS, Context.MODE_PRIVATE)
        PrefsQueueStore(prefs).save(listOf(item.copy(state = State.WAITING_WIFI)))
        ModelDownloads.forgetForTests()
        try {
            val queue = ModelDownloads.queue(context)
            assertEquals(State.WAITING_NETWORK, queue.items().single().state) // asked again: now offline
            val started = shadowOf(context as android.app.Application).nextStartedService
            assertEquals(DownloadService::class.java.name, started?.component?.className)
        } finally {
            ModelDownloads.forgetForTests()
        }
    }

    @Test
    fun `no download restored, no service`() {
        ModelDownloads.forgetForTests()
        try {
            ModelDownloads.queue(context)
            assertNull(shadowOf(context as android.app.Application).nextStartedService)
        } finally {
            ModelDownloads.forgetForTests()
        }
    }

    @Test
    fun `a link must be https, and a Hugging Face file page becomes its download link`() {
        assertEquals(LinkDownload.Problem.EMPTY, LinkDownload.problem(" "))
        assertEquals(LinkDownload.Problem.NOT_HTTPS, LinkDownload.problem("http://example.com/m.gguf"))
        assertNull(LinkDownload.problem("https://example.com/m.gguf"))
        assertEquals("https://huggingface.co/a/b/resolve/main/m-Q8_0.gguf", LinkDownload.normalize(" https://huggingface.co/a/b/blob/main/m-Q8_0.gguf "))
        assertEquals("https://example.com/blob/m.gguf", LinkDownload.normalize("https://example.com/blob/m.gguf"))
    }

    @Test
    fun `a link's request takes its name, file and quantisation from the link`() {
        val r = LinkDownload.request("https://example.com/models/My%20Model-Q5_K_M.gguf?download=1", 1234)
        assertEquals("My Model-Q5_K_M.gguf", r.fileName)
        assertEquals("My Model Q5 K M", r.name)
        assertEquals("Q5_K_M", r.quant)
        assertEquals(1234L, r.totalBytes)
    }

    @Test
    fun `a link with a stray percent sign or a plus keeps its file name as written`() {
        // Pasted by the user: a "%" that starts no escape must not stop the app, and "+" in a path is a plus.
        assertEquals("model-100%.gguf", LinkDownload.fileName("https://example.com/model-100%.gguf"))
        assertEquals("phi+v2.gguf", LinkDownload.fileName("https://example.com/phi+v2.gguf"))
    }

    @Test
    fun `a link's size comes from the server before anything downloads`() {
        fun head(code: Int, headers: Map<String, String>) = HttpResponse(code, headers, ByteArrayInputStream(ByteArray(0)))
        assertEquals(5_000L, LinkDownload.size({ head(200, mapOf("x-linked-size" to "5000", "content-length" to "12")) }, "https://huggingface.co/x"))
        assertEquals(12L, LinkDownload.size({ head(200, mapOf("content-length" to "12")) }, "https://example.com/x"))
        assertEquals(-1L, LinkDownload.size({ head(200, emptyMap()) }, "https://example.com/x"))
        try {
            LinkDownload.size({ head(404, emptyMap()) }, "https://example.com/x")
            throw AssertionError("expected an IOException")
        } catch (e: IOException) {
            // expected
        }
    }
}
