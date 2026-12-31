package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.llm.ChatFormat
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelImport
import com.github.dm17ryk.smartaikeyboard.llm.ModelImporter
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogFixtures
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HfApi
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelDetails
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelFile
import com.github.dm17ryk.smartaikeyboard.llm.catalog.Pick
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadQueue
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadRun
import com.github.dm17ryk.smartaikeyboard.llm.download.ModelDownloads
import com.github.dm17ryk.smartaikeyboard.llm.download.NetworkRule
import com.github.dm17ryk.smartaikeyboard.llm.download.QueueStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * A catalogue file already on the phone (#327) is never downloaded again: it would download whole only
 * to be refused at its check (ModelProblem.Already, by its SHA-256). "For this phone" marks it instead.
 */
@RunWith(RobolectricTestRunner::class)
class CatalogInstalledTest {
    @get:Rule val folder = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val registry by lazy { ModelRegistry(app) }
    private val model = CatalogFixtures.model(REPO)
    private val q4 = ModelFile("q-Q4_K_M.gguf", SIZE, "Q4_K_M", SHA)
    private val details = ModelDetails(REPO, "abc123", "apache-2.0", false, listOf(q4))
    private val queue get() = ModelDownloads.queueForTests!!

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

    /** The model the user has: [sha] from [source]. */
    private fun install(sha: String = SHA, source: String = HfApi.fileUrl(REPO, "abc123", q4.path)) = registry.add(ModelEntry(
        id = ModelEntry.userId(sha), name = "Qwen", fileName = "${ModelEntry.userId(sha)}.gguf", sizeBytes = SIZE,
        quantisation = "Q4_K_M", contextLength = 4096, architecture = "qwen2", source = source, sha256 = sha,
        format = ChatFormat.CHATML,
    ))

    @Test
    fun `a file on the phone already is not queued again from its page`() {
        install(source = "picked from the phone") // the same file (its hash), however it came
        val screen = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        downloadFile(screen, model, details, q4)
        assertTrue(queue.items().isEmpty())
        assertEquals(ModelProblem.Already.text(app), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `nor from For this phone after the screen was recreated`() {
        install()
        val gone = Robolectric.buildActivity(SettingsActivity::class.java).setup().pause().stop().destroy().get()
        quantPicked(gone, model, "Q4_K_M", details)
        assertTrue(queue.items().isEmpty())
        assertEquals(ModelProblem.Already.text(app), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `another file of the model is still queued`() {
        install(sha = "b".repeat(64), source = "picked from the phone")
        val screen = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        downloadFile(screen, model, details, q4)
        assertEquals(listOf(SHA), queue.items().map { it.sha256 })
    }

    @Test
    fun `Retry of a download whose file came meanwhile another way queues nothing`() {
        queue.showForTests(listOf(DownloadItem("d", "Qwen", q4.path, details.url(q4), SIZE, sha256 = SHA, state = DownloadItem.State.FAILED)))
        install(source = "picked from the phone")
        assertFalse(ModelDownloads.resume(app, "d"))
        assertEquals(DownloadItem.State.FAILED, queue.item("d")!!.state)
    }

    @Test
    fun `For this phone shows a pick on the phone as such, with no Download`() {
        install()
        val pick = Pick(Pick.Tier.FAST, model, "Q4_K_M", SIZE)
        val other = Pick(Pick.Tier.BEST, model, "Q8_0", 2 * SIZE)
        assertTrue(onPhone(registry, pick))
        assertFalse(onPhone(registry, other))
        val section = picksSection(app, listOf(pick), ModelImporter.phone(app), empty = false, installed = { onPhone(registry, it) }) { }
        assertTrue(texts(section).contains("On this phone"))
        assertFalse(texts(section).any { it == "Download" })
    }

    private fun texts(view: View): List<String> = when (view) {
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        is Button, is TextView -> listOf((view as TextView).text.toString())
        else -> emptyList()
    }

    private companion object {
        const val REPO = "bartowski/Qwen2.5-1.5B-Instruct-GGUF"
        const val SIZE = 1_000_000_000L
        val SHA = "a".repeat(64)
    }
}
