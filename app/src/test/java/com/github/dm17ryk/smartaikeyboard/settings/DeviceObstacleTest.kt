package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.panelText
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm.Obstacle
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Why a device cannot run the model (#1126): each reason has its own sentence, and no download is offered. */
@RunWith(RobolectricTestRunner::class)
class DeviceObstacleTest {
    private fun ctx(): Context = ContextThemeWrapper(
        ApplicationProvider.getApplicationContext(), com.google.android.material.R.style.Theme_Material3_DayNight,
    )

    @After
    fun reset() {
        NativeLlm.obstacleSource = null
    }

    private val arm = arrayOf("arm64-v8a", "armeabi-v7a")
    private fun cpu(features: Collection<String>) = "processor\t: 0\nFeatures\t: ${features.joinToString(" ")}\n"
    private val whole = cpu(NativeLlm.REQUIRED_CPU_FEATURES)

    /** The tablet of the issue: dot product, no i8mm. */
    private val tablet = cpu(NativeLlm.REQUIRED_CPU_FEATURES - "i8mm")

    @Test
    fun `the obstacle is the first condition the device fails`() {
        assertNull(NativeLlm.obstacle(34, arm, whole))
        assertEquals(Obstacle.OLD_ANDROID, NativeLlm.obstacle(33, arm, whole))
        assertEquals(Obstacle.NOT_ARM64, NativeLlm.obstacle(37, arrayOf("x86_64"), whole))
        assertTrue("asimddp" in NativeLlm.REQUIRED_CPU_FEATURES)
        assertEquals(Obstacle.OLD_CPU, NativeLlm.obstacle(37, arm, tablet))
    }

    @Test
    fun `a processor that cannot be read is not called too old`() {
        assertNull(NativeLlm.obstacle(37, arm, ""))
        assertFalse(NativeLlm.cpuSupported("")) // the libraries are still not loaded there
    }

    @Test
    fun `each reason has its own sentence in each language, on the panel and in Settings`() {
        val expected = mapOf(
            "en" to listOf(
                "This device cannot run the on-device model: it needs Android 14 or newer.",
                "This device cannot run the on-device model: it needs a 64-bit ARM processor.",
                "The processor of this device is too old for the model.",
                "The on-device model engine could not be loaded on this device.",
            ),
            "ru" to listOf(
                "Это устройство не может запускать модель: нужен Android 14 или новее.",
                "Это устройство не может запускать модель: нужен 64-битный процессор ARM.",
                "Процессор этого устройства слишком старый для модели.",
                "На этом устройстве не удалось загрузить движок модели.",
            ),
            "iw" to listOf(
                "המכשיר הזה לא יכול להריץ את המודל: נדרש Android 14 ומעלה.",
                "המכשיר הזה לא יכול להריץ את המודל: נדרש מעבד ARM של 64 ביט.",
                "המעבד של המכשיר הזה ישן מדי בשביל המודל.",
                "לא ניתן היה לטעון את מנוע המודל במכשיר הזה.",
            ),
        )
        val reasons = listOf(Obstacle.OLD_ANDROID, Obstacle.NOT_ARM64, Obstacle.OLD_CPU, null)
        expected.forEach { (language, sentences) ->
            RuntimeEnvironment.setQualifiers(language)
            val ctx = ctx()
            val failures = reasons.map { LlmFailure.unsupported(it) }
            assertEquals(sentences, failures.map { it.text(ctx) })
            assertEquals(sentences, failures.map { it.panelText(ctx) })
            // A saved notice keeps its reason.
            assertEquals(failures, failures.map { LlmFailure.fromJson(it.toJson()) })
        }
    }

    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    /** The texts of [page] as it is shown, buttons marked. */
    private fun shown(page: SettingsPage): List<String> {
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        return Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            shadowOf(Looper.getMainLooper()).idle()
            all(activity.window.decorView).filterIsInstance<TextView>().map { (if (it is Button) "button:" else "") + it.text }
        }
    }

    @Test
    fun `Models and Downloads say why and offer no download`() {
        listOf(SettingsPage.MODELS, SettingsPage.DOWNLOADS).forEach { page ->
            NativeLlm.obstacleSource = { null }
            val able = shown(page)
            assertTrue("$page offers the default: $able", able.any { it.startsWith("button:Download ") })
            NativeLlm.obstacleSource = { Obstacle.OLD_CPU }
            val unable = shown(page)
            assertFalse("$page: $unable", unable.any { it.startsWith("button:Download") })
            assertTrue("$page: $unable", unable.contains("The processor of this device is too old for the model."))
        }
    }

    @Test
    fun `For this phone is left out, and a link cannot be added`() {
        NativeLlm.obstacleSource = { Obstacle.OLD_CPU }
        val picks = ctx().getString(com.github.dm17ryk.smartaikeyboard.R.string.catalog_for_phone)
        assertFalse(shown(SettingsPage.MODELS).any { it.equals(picks, ignoreCase = true) })
        assertEquals(1, addChoices(ctx()).size)
        NativeLlm.obstacleSource = { null }
        assertTrue(shown(SettingsPage.MODELS).any { it.equals(picks, ignoreCase = true) })
        assertEquals(2, addChoices(ctx()).size)
    }

    @Test
    fun `a stopped download cannot be taken up again, only cancelled`() {
        listOf(DownloadItem.State.PAUSED, DownloadItem.State.FAILED).forEach { state ->
            val item = DownloadItem(id = "1", name = "m", url = "https://example.org/m.gguf", fileName = "m.gguf", totalBytes = 1, state = state)
            assertEquals(listOf(DownloadAction.CANCEL), downloadActions(item, canRun = false))
            assertEquals(2, downloadActions(item).size)
        }
    }
}
