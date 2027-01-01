package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.llm.ModelImport
import com.github.dm17ryk.smartaikeyboard.llm.ModelImporter
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogFixtures
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelDetails
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelFile
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadQueue
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadRun
import com.github.dm17ryk.smartaikeyboard.llm.download.ModelDownloads
import com.github.dm17ryk.smartaikeyboard.llm.download.NetworkRule
import com.github.dm17ryk.smartaikeyboard.llm.download.QueueStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowToast
import java.io.IOException

/** A "For this phone" tap whose files arrive after the screen was recreated (a rotation) (#327). */
@RunWith(RobolectricTestRunner::class)
class QuantPickedTest {
    @get:Rule val folder = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val model = CatalogFixtures.model("bartowski/Qwen2.5-1.5B-Instruct-GGUF")
    private val details = ModelDetails(
        model.repo, "abc123", "apache-2.0", false,
        listOf(ModelFile("q-Q4_K_M.gguf", SIZE, "Q4_K_M", "a".repeat(64)), ModelFile("q-Q8_0.gguf", 2 * SIZE, "Q8_0", null)),
    )

    @Before
    fun setUp() {
        NativeLlm.obstacleSource = { null } // a device that can run the model (#1126)
        ModelImporter.phoneForTests = ModelImport.Phone(freeBytes = 40 * CatalogFixtures.GB, totalRamBytes = 8 * CatalogFixtures.GB)
        ModelDownloads.queueForTests = DownloadQueue(
            store = object : QueueStore {
                override fun load() = emptyList<DownloadItem>()
                override fun save(items: List<DownloadItem>) = Unit
            },
            dir = folder.root,
            engine = DownloadRun({ throw IOException("no network in tests") }, { 0L }, { NetworkRule.Decision.GO }, { 0L }),
            finish = { _, _ -> DownloadQueue.Finished.Listed("M") },
            decide = { NetworkRule.Decision.GO },
            execute = { }, // nothing runs: only what was queued matters
            clock = { 1L },
        )
    }

    @After
    fun tearDown() {
        NativeLlm.obstacleSource = null
        ModelDownloads.queueForTests = null
        ModelImporter.phoneForTests = null
    }

    @Test
    fun `the download is queued even when the screen that asked for it is gone`() {
        val gone = Robolectric.buildActivity(SettingsActivity::class.java).setup().pause().stop().destroy().get()
        quantPicked(gone, model, "Q4_K_M", details)
        val queued = ModelDownloads.queueForTests!!.items().single()
        assertEquals("q-Q4_K_M.gguf", queued.fileName)
        assertEquals(SIZE, queued.totalBytes)
        assertEquals("a".repeat(64), queued.sha256)
        assertTrue(ShadowToast.getTextOfLatestToast().startsWith("Downloading"))
    }

    @Test
    fun `a file too big for the phone is not queued, and a toast says why`() {
        ModelImporter.phoneForTests = ModelImport.Phone(freeBytes = SIZE / 2, totalRamBytes = 8 * CatalogFixtures.GB)
        val gone = Robolectric.buildActivity(SettingsActivity::class.java).setup().pause().stop().destroy().get()
        quantPicked(gone, model, "Q4_K_M", details)
        assertTrue(ModelDownloads.queueForTests!!.items().isEmpty())
        assertTrue(!ShadowToast.getTextOfLatestToast().startsWith("Downloading"))
    }

    private companion object {
        const val SIZE = 1_000_000_000L
    }
}
