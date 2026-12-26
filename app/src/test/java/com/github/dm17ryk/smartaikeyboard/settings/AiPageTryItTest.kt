package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.llm.ChatFormat
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.llm.LlmProtocol
import com.github.dm17ryk.smartaikeyboard.llm.LlmService
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Try it is an experiment (#341, review of #342): a model that fails there, on a forced backend or on
 * Auto, never changes the model the keyboard runs. The page says why, and for a forced backend that
 * Auto may work.
 */
@RunWith(RobolectricTestRunner::class)
class AiPageTryItTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val registry by lazy { ModelRegistry(app) }
    private lateinit var entry: ModelEntry

    /** The device choice of each GENERATE the model process got. */
    private val asked = mutableListOf<Int>()

    @Before
    fun setUp() {
        app.getSharedPreferences(ModelStore.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        val sha = "cd".repeat(32)
        entry = ModelEntry(
            id = ModelEntry.userId(sha), name = "MiniCPM5-15B-A2.5B-job1616654-iter000164", fileName = "${ModelEntry.userId(sha)}.gguf",
            sizeBytes = 16, quantisation = "Q4_K_M", contextLength = 32_768, architecture = "minicpm",
            source = "https://huggingface.co/openbmb/MiniCPM5-15B-A2.5B-GGUF/resolve/main/MiniCPM5-15B-A2.5B-Q4_K_M.gguf",
            sha256 = sha, format = ChatFormat.CHATML,
        )
        registry.userDir.mkdirs()
        registry.file(entry).writeBytes(ByteArray(16))
        registry.add(entry)
        registry.choose(entry.id)
        failingModelService()
    }

    /** A model process where every model fails to load, as on a phone without the backend asked for. */
    private fun failingModelService() {
        val service = Messenger(Handler(Looper.getMainLooper()) { msg ->
            val reply = when (msg.what) {
                LlmProtocol.STATUS -> Message.obtain(null, LlmProtocol.STATUS_REPLY, msg.arg1, 0).apply {
                    data = Bundle().apply { putBoolean(LlmProtocol.KEY_AVAILABLE, true) }
                }
                LlmProtocol.GENERATE -> {
                    asked += msg.data.getInt(LlmProtocol.KEY_DEVICE_CHOICE)
                    Message.obtain(null, LlmProtocol.ERROR, msg.arg1, 0).apply {
                        data = Bundle().apply {
                            // As LlmService sends it (#775): the English sentence, and the kind and the engine's words.
                            putString(LlmProtocol.KEY_TEXT, FAILURE)
                            putString(LlmProtocol.KEY_REASON, LlmFailure.Kind.NOT_LOADED.code)
                            putString(LlmProtocol.KEY_DETAIL, DETAIL)
                            putBoolean(LlmProtocol.KEY_MODEL_FAILED, true)
                        }
                    }
                }
                else -> null
            }
            reply?.let { msg.replyTo.send(it) }
            true
        })
        shadowOf(app as Application).setComponentNameAndServiceForBindService(ComponentName(app, LlmService::class.java), service.binder)
    }

    private fun views(root: View): List<View> =
        listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()

    /** Opens On-device AI, picks [runOn] in Run on (null: Auto, as it opens) and taps Run; the texts shown after. */
    private fun tryIt(runOn: String?): List<String> {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.AI.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val root = controller.setup().get().window.decorView
            shadowOf(Looper.getMainLooper()).idle()
            fun button(text: String) = views(root).filterIsInstance<Button>().first { it.text == text }
            runOn?.let { button(it).performClick() }
            button("Run").performClick()
            shadowOf(Looper.getMainLooper()).idle()
            return views(root).filterIsInstance<TextView>().map { it.text.toString() }
        }
    }

    @Test
    fun `a forced backend that fails keeps the keyboard's model and says Auto may work`() {
        val shown = tryIt("NPU")
        assertEquals(listOf(NativeLlm.Device.NPU.ordinal), asked)
        assertEquals(entry.id, registry.active().id)
        assertNull(registry.notice)
        assertTrue(shown.toString(), tryItFailure(app, entry, NativeLlm.Device.NPU, FAILURE) in shown)
    }

    @Test
    fun `a failure on Auto also keeps the keyboard's model and shows the error`() {
        val shown = tryIt(null)
        assertEquals(listOf(NativeLlm.Device.AUTO.ordinal), asked)
        assertEquals(entry.id, registry.active().id)
        assertNull(registry.notice)
        assertTrue(shown.toString(), FAILURE in shown)
    }

    @Test
    fun `the message names the model and the backend, and points to Auto`() {
        assertEquals(
            "MiniCPM5 15B A2.5B · Q4_K_M did not run on the GPU; it may run on Auto. $FAILURE",
            tryItFailure(app, entry, NativeLlm.Device.GPU, FAILURE),
        )
        assertEquals(FAILURE, tryItFailure(app, entry, NativeLlm.Device.AUTO, FAILURE))
    }

    private companion object {
        const val DETAIL = "No such device."
        const val FAILURE = "The model did not load. $DETAIL"
    }
}
