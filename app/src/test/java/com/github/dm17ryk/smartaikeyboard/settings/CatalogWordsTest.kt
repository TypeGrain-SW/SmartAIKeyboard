package com.github.dm17ryk.smartaikeyboard.settings

import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogFilters
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogModel
import com.github.dm17ryk.smartaikeyboard.llm.catalog.FilterDimension
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelCatalog
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelKind
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem.State
import com.github.dm17ryk.smartaikeyboard.llm.download.Failure
import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

/**
 * What the Models, model and Downloads pages say (#327): the list's state, a model's line, a download's
 * state. The words come from the app's strings (#604), read here in English.
 */
@RunWith(RobolectricTestRunner::class)
class CatalogWordsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val minute = 60_000L
    private val now = 1_000 * 24 * 60 * minute
    private val model = CatalogModel(
        repo = "lmstudio-community/Qwen2.5-1.5B-Instruct-GGUF", downloads = 1_234_567, likes = 340, createdAt = 0,
        parameters = 1_543_714_304, architecture = "qwen2", contextLength = 32_768, hasChatTemplate = true,
        quants = listOf("Q4_K_M", "Q8_0"), maker = "Qwen", license = "apache-2.0", gated = true, kind = ModelKind.TEXT,
        tags = listOf("tools"),
    )

    @Test
    fun `ages read naturally, with singulars`() {
        assertEquals("just now", ageText(ctx, now, now - 30_000))
        assertEquals("1 minute ago", ageText(ctx, now, now - minute))
        assertEquals("5 minutes ago", ageText(ctx, now, now - 5 * minute))
        assertEquals("2 hours ago", ageText(ctx, now, now - 121 * minute))
        assertEquals("1 day ago", ageText(ctx, now, now - 24 * 60 * minute))
        assertEquals("just now", ageText(ctx, now, now + minute))
    }

    @Test
    fun `the list says whether it is new, loading, offline or unreachable`() {
        val fresh = ModelCatalog.View(listOf(model), now - 2 * 60 * minute)
        assertEquals("Loading the list from Hugging Face…", catalogStatus(ctx, null, loading = true, now = now))
        assertEquals("Public GGUF text models from Hugging Face, updated 2 hours ago.", catalogStatus(ctx, fresh, loading = false, now = now))
        assertEquals("Updating the list from Hugging Face…", catalogStatus(ctx, fresh, loading = true, now = now))
        assertEquals("Offline: this is the list saved 2 hours ago.", catalogStatus(ctx, fresh.copy(problem = ModelCatalog.Problem.OFFLINE), false, now))
        assertEquals("Offline. Connect to the internet to see the models on Hugging Face.",
            catalogStatus(ctx, ModelCatalog.View(emptyList(), 0, ModelCatalog.Problem.OFFLINE), false, now))
        assertEquals("Hugging Face did not answer: this is the list saved 2 hours ago. Tap ⟳ to try again.",
            catalogStatus(ctx, fresh.copy(problem = ModelCatalog.Problem.UNREACHABLE), false, now))
    }

    @Test
    fun `a model's lines give its maker, size, counts and marks`() {
        assertEquals("Qwen · 1.5B parameters · qwen2 · 32K context", catalogDescription(ctx, model))
        assertEquals("about 944 MB · Q4_K_M · 1.2M downloads · 340 likes", catalogFacts(ctx, model, "Q4_K_M"))
        assertEquals("LM Studio · tools · needs a Hugging Face token", catalogMarks(ctx, model))
        assertEquals("360M", parametersLabel(360_000_000))
        assertEquals("2B", parametersLabel(2_000_000_000))
        assertEquals("", parametersLabel(0))
        assertEquals("980", countLabel(980))
        assertEquals("34K", countLabel(34_500))
        assertEquals("3M", countLabel(3_000_000))
    }

    @Test
    fun `in Hebrew each piece of a model's line is a unit of its own`() {
        val hebrew = Configuration(ctx.resources.configuration).apply { setLocale(Locale("iw")) }
        val he = ctx.createConfigurationContext(hebrew)
        for (line in listOf(catalogDescription(he, model), catalogFacts(he, model, "Q4_K_M"), catalogMarks(he, model))) {
            val parts = line.split(" · ")
            assertTrue(line, parts.size > 1)
            parts.forEach { assertTrue(line, it.startsWith("\u2068") && it.endsWith("\u2069")) }
        }
        // A number keeps its own left-to-right order inside the Hebrew words: "340", "1.2M", "32K".
        val facts = catalogFacts(he, model, "Q4_K_M")
        assertTrue(facts, "\u2066340\u2069" in facts && "\u20661.2M\u2069" in facts)
        assertTrue("\u206632K\u2069" in catalogDescription(he, model))
    }

    @Test
    fun `each filter button opens its chips, All first, and a chip sets or toggles its filter`() {
        val none = CatalogFilters()
        assertEquals(listOf("All types", "Text", "Vision", "Code"), choices(ctx, FilterDimension.TYPE, none, listOf(model)).map { it.label })
        assertEquals(listOf("All", "LM Studio", "Official", "Verified", "Community"), choices(ctx, FilterDimension.SOURCE, none, listOf(model)).map { it.label })
        assertEquals(listOf("All sizes", "< 1B", "1-3B", "3-8B", "8B+"), choices(ctx, FilterDimension.SIZE, none, listOf(model)).map { it.label })
        assertEquals(listOf("All", "Q4_K_M", "Q8_0"), choices(ctx, FilterDimension.QUANT, none, listOf(model)).map { it.label })
        val orgs = choices(ctx, FilterDimension.ORG, none, listOf(model))
        assertEquals(listOf("All", "Qwen"), orgs.map { it.label })
        assertEquals(listOf(true, false), orgs.map { it.chosen })
        val qwen = orgs[1].apply(none)
        assertEquals(setOf("Qwen"), qwen.orgs)
        assertEquals(listOf(false, true), choices(ctx, FilterDimension.ORG, qwen, listOf(model)).map { it.chosen })
        assertEquals(none, choices(ctx, FilterDimension.ORG, qwen, listOf(model))[1].apply(qwen))
        val vision = choices(ctx, FilterDimension.TYPE, none, listOf(model))[2].apply(qwen)
        assertEquals(CatalogFilters(orgs = setOf("Qwen"), type = ModelKind.VISION), vision)
        assertEquals(qwen, choices(ctx, FilterDimension.TYPE, vision, listOf(model))[0].apply(vision))
    }

    @Test
    fun `each download state has its words and its buttons`() {
        val item = DownloadItem("a", "A", "a.gguf", "https://example.com/a.gguf", 10)
        val pause = DownloadAction.PAUSE
        val cancel = DownloadAction.CANCEL
        assertEquals(listOf(pause, cancel), downloadActions(item.copy(state = State.RUNNING)))
        assertEquals(listOf(pause, cancel), downloadActions(item.copy(state = State.WAITING_WIFI)))
        assertEquals(listOf(DownloadAction.RESUME, cancel), downloadActions(item.copy(state = State.PAUSED)))
        assertEquals(listOf(DownloadAction.RETRY, cancel), downloadActions(item.copy(state = State.FAILED)))
        assertEquals(emptyList<DownloadAction>(), downloadActions(item.copy(state = State.CHECKING)))
        // The buttons read in English: Pause, Resume, Retry, Cancel.
        assertEquals(listOf("Pause", "Resume", "Retry", "Cancel"), DownloadAction.entries.map { ctx.getString(it.label) })
        assertEquals("Waiting for Wi-Fi. Allow mobile data below to download now.", downloadStateText(ctx, item.copy(state = State.WAITING_WIFI)))
        assertEquals(
            "Not enough space on the phone. Free some room, then tap Retry.",
            downloadStateText(ctx, item.copy(state = State.FAILED, failure = Failure.NO_SPACE)),
        )
        // A refused file says why from its problem (#775); a sentence an older build saved shows as it is.
        val refused = item.copy(state = State.FAILED, failure = Failure.REFUSED)
        assertEquals(ModelProblem.NoTemplate.text(ctx), downloadStateText(ctx, refused.copy(problem = ModelProblem.NoTemplate)))
        assertEquals("No template.", downloadStateText(ctx, refused.copy(message = "No template.")))
        assertEquals("The file is not a model the keyboard can run.", downloadStateText(ctx, refused))
        assertEquals("Added as Qwen", downloadStateText(ctx, item.copy(state = State.DONE, message = "Qwen")))
    }
}
