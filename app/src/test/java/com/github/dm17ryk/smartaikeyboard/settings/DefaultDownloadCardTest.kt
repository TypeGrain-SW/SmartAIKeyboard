package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The default model's own download (#327): its card never offers a second Download while it runs (that
 * would delete it and start over), and the mobile data switch says what it cannot change.
 */
@RunWith(RobolectricTestRunner::class)
class DefaultDownloadCardTest {
    /** Robolectric is no arm64 device: these pages are those of one that can run the model (#1126). */
    @Before
    fun aDeviceThatRunsTheModel() {
        NativeLlm.obstacleSource = { null }
    }

    @After
    fun theRealDevice() {
        NativeLlm.obstacleSource = null
    }

    private val ctx: Context = ContextThemeWrapper(
        ApplicationProvider.getApplicationContext(), com.google.android.material.R.style.Theme_Material3_DayNight,
    )

    private fun card(state: ModelStore.State): View =
        installedCard(ctx, ModelRegistry(ctx), ModelEntry.DEFAULT, inUse = true, onChange = {}, downloadDefault = {}, defaultState = state)

    private fun texts(v: View): List<String> = when (v) {
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        is TextView -> listOf((if (v is Button) "button:" else "") + v.text)
        else -> emptyList()
    }

    @Test
    fun `a default not on the phone offers its download`() {
        assertTrue(texts(card(ModelStore.State.Missing)).any { it.startsWith("button:Download") })
        assertTrue(texts(card(ModelStore.State.Failed(ModelProblem.DownloadFailed(1008)))).any { it.startsWith("button:Download") })
    }

    @Test
    fun `a default downloading or being checked shows that, with no Download to start it again`() {
        listOf(ModelStore.State.Downloading(1, 10), ModelStore.State.Checking).forEach { state ->
            val shown = texts(card(state))
            assertFalse(state.toString(), shown.any { it.startsWith("button:") })
            assertTrue(state.toString(), shown.contains(defaultDownloadNote(ctx, state)))
        }
    }

    @Test
    fun `the note says where the default's download stands`() {
        assertEquals("Downloading now. Its progress, and Cancel, are on the Downloads page.", defaultDownloadNote(ctx, ModelStore.State.Downloading(1, 10)))
        assertEquals("Downloaded. Checking the file before it is used…", defaultDownloadNote(ctx, ModelStore.State.Checking))
        assertNull(defaultDownloadNote(ctx, ModelStore.State.Missing))
        assertNull(defaultDownloadNote(ctx, ModelStore.State.Ready))
    }

    @Test
    fun `the mobile data switch says the default's running download keeps its choice`() {
        val idle = mobileDataNote(ctx, defaultDownloading = false)
        val running = mobileDataNote(ctx, defaultDownloading = true)
        assertTrue(idle, idle.contains("when its download starts"))
        assertTrue(running, running.contains("cancel it on this page and download it again"))
    }
}
