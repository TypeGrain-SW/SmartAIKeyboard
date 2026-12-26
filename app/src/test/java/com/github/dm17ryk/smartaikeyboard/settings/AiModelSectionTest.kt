package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.llm.ChatFormat
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The On-device AI page's Model section (#341): it names the model in use, the default or one of the
 * user's own, says whether it is ready and where it last ran, and which panels run it. Its words come
 * from the app's strings (#604), read here in English.
 */
@RunWith(RobolectricTestRunner::class)
class AiModelSectionTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val usedBy = "Used by Fix & style and the one-tap tools, and by Translate when AI is picked"

    private val miniCpm = ModelEntry(
        id = "user-cdcdcdcdcdcd", name = "MiniCPM5-15B-A2.5B-job1616654-iter000164", fileName = "user-cdcdcdcdcdcd.gguf",
        sizeBytes = 9_120_000_000, quantisation = "Q4_K_M", contextLength = 32_768, architecture = "minicpm",
        source = "https://huggingface.co/openbmb/MiniCPM5-15B-A2.5B-GGUF/resolve/main/MiniCPM5-15B-A2.5B-Q4_K_M.gguf",
        sha256 = "cd".repeat(32), format = ChatFormat.CHATML_NO_THINK,
    )

    @Test
    fun `the default in use, its name, details, Default, where it ran and the panels`() {
        assertEquals(
            listOf(
                "Gemma 4 E4B",
                "4.8 GB · Q4_0 · Gemma 4 · Apache 2.0 · Default",
                "Ready · last ran on the NPU",
                usedBy,
            ),
            modelInUseLines(ctx, ModelEntry.DEFAULT, readiness = "Ready", device = "HTP0"),
        )
    }

    @Test
    fun `a model of the user's own is titled by its repository, Your own, the name in its file kept`() {
        assertEquals(
            listOf(
                "MiniCPM5 15B A2.5B · Q4_K_M",
                "9.1 GB · Q4_K_M · ChatML, thinking off · Your own",
                "Name in the file: MiniCPM5-15B-A2.5B-job1616654-iter000164",
                "Ready · last ran on the GPU",
                usedBy,
            ),
            modelInUseLines(ctx, miniCpm, readiness = "Ready", device = "GPUOpenCL"),
        )
    }

    @Test
    fun `where it ran is left out until the model has loaded`() {
        assertEquals("Ready", modelInUseLines(ctx, miniCpm, readiness = "Ready", device = "")[3])
        assertEquals("Ready · last ran on the CPU", modelInUseLines(ctx, miniCpm, readiness = "Ready", device = "CPU")[3])
    }

    @Test
    fun `the panels that run it`() {
        assertEquals(usedBy, ctx.getString(com.github.dm17ryk.smartaikeyboard.R.string.ai_model_used_by))
    }

    @Test
    fun `readiness is the Models page's check, else where the default's download stands`() {
        assertEquals("Ready", modelReadiness(ctx, miniCpm, ready = true, defaultState = ModelStore.State.Missing))
        assertEquals("The file is missing", modelReadiness(ctx, miniCpm, ready = false, defaultState = ModelStore.State.Ready))
        val default = ModelEntry.DEFAULT
        assertEquals("Ready", modelReadiness(ctx, default, ready = true, defaultState = ModelStore.State.Ready))
        assertEquals("Not downloaded: download it on Models", modelReadiness(ctx, default, ready = false, defaultState = ModelStore.State.Missing))
        assertEquals(
            "Downloading: 1.2 GB of 4.8 GB",
            modelReadiness(ctx, default, ready = false, defaultState = ModelStore.State.Downloading(1_200_000_000, 4_836_002_944)),
        )
        assertEquals("Checking the download…", modelReadiness(ctx, default, ready = false, defaultState = ModelStore.State.Checking))
        assertEquals(
            "The download failed (code 1008). Try again.",
            modelReadiness(ctx, default, ready = false, defaultState = ModelStore.State.Failed(ModelProblem.DownloadFailed(1008))),
        )
    }

    @Test
    fun `Try it's info line names the model that answered`() {
        assertEquals("MiniCPM5 15B A2.5B · Q4_K_M · GPU · loaded in 2.0 s", tryItInfo(ctx, miniCpm, "GPUOpenCL", " · loaded in 2.0 s"))
        assertEquals("Gemma 4 E4B · Done", tryItInfo(ctx, ModelEntry.DEFAULT, "", ""))
    }
}
