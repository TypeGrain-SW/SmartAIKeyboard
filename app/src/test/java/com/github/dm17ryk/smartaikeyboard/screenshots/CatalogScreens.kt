package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.llm.ChatFormat
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelImport
import com.github.dm17ryk.smartaikeyboard.llm.ModelImporter
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogCache
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogFilters
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogStore
import com.github.dm17ryk.smartaikeyboard.llm.catalog.FilterDimension
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HfApi
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpResponse
import com.github.dm17ryk.smartaikeyboard.llm.download.Connectivity
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadQueue
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadRun
import com.github.dm17ryk.smartaikeyboard.llm.download.Failure
import com.github.dm17ryk.smartaikeyboard.llm.download.ModelDownloads
import com.github.dm17ryk.smartaikeyboard.llm.download.NetworkRule
import com.github.dm17ryk.smartaikeyboard.llm.download.NetworkState
import com.github.dm17ryk.smartaikeyboard.llm.download.QueueStore
import com.github.dm17ryk.smartaikeyboard.settings.CatalogUi
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

/** Which catalogue picture a Settings screenshot shows (#327). */
enum class CatalogShot {
    /** Models: the catalogue, the default, For this phone and the list. */
    LIST,
    /** Models with the Filters row open at Org, Qwen chosen. */
    FILTERS,
    /** A model's page: its files, one on the phone, one downloading. */
    MODEL,
    /** Downloads: one running with its speed, one failed, one finished. */
    DOWNLOADS,
}

/**
 * The catalogue's pictures (#327) without a network: a saved list two hours old, a model's page served
 * by a fake Hugging Face, a fixed phone (8 GB of memory, 40 GB free) and a download list that does
 * not move. Everything here is made up.
 */
internal object CatalogScreens {
    private const val GB = 1L shl 30
    private const val NOW = 1_767_268_800_000L // 2026-01-01 12:00 UTC
    private const val TWO_HOURS_MS = 2 * 60 * 60 * 1000L
    private val revision = "3a".repeat(20)
    private const val QWEN = "Qwen/Qwen2.5-1.5B-Instruct-GGUF"
    private const val Q5_SIZE = 1_285_000_000L

    /** Sets the catalogue up for [shot]; with null, only clears what an earlier picture left. */
    fun prepare(app: Context, shot: CatalogShot?) {
        clear()
        if (shot == null) return
        ModelImporter.phoneForTests = ModelImport.Phone(freeBytes = 40 * GB, totalRamBytes = 8 * GB)
        Connectivity.stateForTests = NetworkState(connected = true, metered = false)
        CatalogStore.runForTests = { it.run() }
        CatalogStore.clockForTests = { NOW }
        CatalogStore.clientForTests = com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpClient { request ->
            if (request.url == HfApi.detailsUrl(QWEN)) answer(qwenDetails()) else throw IOException("no network in a screenshot")
        }
        CatalogCache(CatalogStore.cacheFile(app)).write(NOW - TWO_HOURS_MS - 60_000, catalogBody())
        ModelDownloads.queueForTests = stillQueue(app)
        when (shot) {
            CatalogShot.LIST -> Unit
            CatalogShot.FILTERS -> {
                CatalogUi.filtersOpen = true
                CatalogUi.expanded = FilterDimension.ORG
                CatalogUi.filters = CatalogFilters(orgs = setOf("Qwen"))
            }
            CatalogShot.MODEL -> {
                CatalogUi.openRepo = QWEN
                CatalogStore.load(app)
                addQwenOnPhone(app)
                ModelDownloads.queueForTests!!.showForTests(listOf(downloading(file("Q5_K_M"), "Qwen2.5 1.5B Instruct", Q5_SIZE, 0.45)))
            }
            CatalogShot.DOWNLOADS -> ModelDownloads.queueForTests!!.showForTests(downloadsList())
        }
    }

    fun clear() {
        CatalogUi.reset()
        CatalogStore.reset()
        CatalogStore.clientForTests = null
        CatalogStore.runForTests = null
        CatalogStore.clockForTests = null
        ModelDownloads.queueForTests = null
        ModelImporter.phoneForTests = null
        Connectivity.stateForTests = null
    }

    private fun answer(body: String) = HttpResponse(200, emptyMap(), ByteArrayInputStream(body.toByteArray()))

    /** A queue that shows what it is given and never downloads. */
    private fun stillQueue(app: Context) = DownloadQueue(
        store = object : QueueStore {
            override fun load() = emptyList<DownloadItem>()
            override fun save(items: List<DownloadItem>) = Unit
        },
        dir = File(app.cacheDir, "screenshot-downloads"),
        engine = DownloadRun({ throw IOException("no network in a screenshot") }, { NOW }, { NetworkRule.Decision.GO }, { 40 * GB }),
        finish = { _, _ -> DownloadQueue.Finished.Refused(Failure.SERVER) },
        decide = { NetworkRule.Decision.GO },
        execute = {},
        clock = { NOW },
    )

    private fun file(quant: String) = HfApi.fileUrl(QWEN, revision, "qwen2.5-1.5b-instruct-${quant.lowercase()}.gguf")

    private fun downloading(url: String, name: String, total: Long, share: Double) = DownloadItem(
        id = "dl-$name", name = name, fileName = url.substringAfterLast('/'), url = url, totalBytes = total,
        quant = url.substringAfterLast("instruct-").removeSuffix(".gguf").uppercase(), state = DownloadItem.State.RUNNING,
        doneBytes = (total * share).toLong(), bytesPerSecond = 8_400_000,
    )

    private fun downloadsList(): List<DownloadItem> {
        val llama = "https://huggingface.co/lmstudio-community/Llama-3.2-3B-Instruct-GGUF/resolve/$revision/Llama-3.2-3B-Instruct-Q4_K_M.gguf"
        val phi = "https://huggingface.co/bartowski/microsoft_Phi-4-mini-instruct-GGUF/resolve/$revision/microsoft_Phi-4-mini-instruct-Q4_K_M.gguf"
        return listOf(
            DownloadItem(
                id = "dl-1", name = "Llama 3.2 3B Instruct", fileName = "Llama-3.2-3B-Instruct-Q4_K_M.gguf", url = llama,
                totalBytes = 2_019_377_696, quant = "Q4_K_M", state = DownloadItem.State.RUNNING, doneBytes = 1_211_626_617,
                bytesPerSecond = 8_400_000,
            ),
            DownloadItem(
                id = "dl-2", name = "Phi 4 mini instruct", fileName = "microsoft_Phi-4-mini-instruct-Q4_K_M.gguf", url = phi,
                totalBytes = 2_491_874_272, quant = "Q4_K_M", state = DownloadItem.State.FAILED, doneBytes = 734_003_200,
                failure = Failure.NETWORK_LOST,
            ),
            DownloadItem(
                id = "dl-3", name = "Qwen2.5 1.5B Instruct", fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf", url = file("Q4_K_M"),
                totalBytes = 1_117_320_480, quant = "Q4_K_M", state = DownloadItem.State.DONE, doneBytes = 1_117_320_480,
                message = "Qwen2.5 1.5B Instruct", finishedAt = NOW - TWO_HOURS_MS,
            ),
        )
    }

    /** Qwen's Q4_K_M file, downloaded before: its page says it is on the phone. */
    private fun addQwenOnPhone(app: Context) {
        val sha = "7c".repeat(32)
        val entry = ModelEntry(
            id = ModelEntry.userId(sha), name = "Qwen2.5 1.5B Instruct", fileName = "${ModelEntry.userId(sha)}.gguf",
            sizeBytes = 1_117_320_480, quantisation = "Q4_K_M", contextLength = 32_768, architecture = "qwen2",
            source = file("Q4_K_M"), sha256 = sha, format = ChatFormat.CHATML,
        )
        ModelRegistry(app).add(entry)
    }

    private fun qwenDetails(): String {
        fun sibling(quant: String, size: Long) =
            """{"rfilename":"qwen2.5-1.5b-instruct-${quant.lowercase()}.gguf","size":$size,"lfs":{"size":$size,"sha256":"${"ab".repeat(32)}"}}"""
        return """{"id":"$QWEN","sha":"$revision","cardData":{"license":"apache-2.0"},"siblings":[
            {"rfilename":"README.md","size":4000},
            ${sibling("Q4_K_M", 1_117_320_480)},
            ${sibling("Q5_K_M", Q5_SIZE)},
            ${sibling("Q8_0", 1_894_532_384)},
            ${sibling("F16", 3_093_666_720)}]}"""
    }

    /** The list as Hugging Face's list call gives it: a few makers, sizes and kinds. */
    private fun catalogBody(): String = listOf(
        entry(QWEN, 2_140_000, 512, "2024-09-19", 1_543_714_304, "qwen2", 32_768, listOf("Q4_K_M", "Q5_K_M", "Q8_0"), base = "Qwen/Qwen2.5-1.5B-Instruct"),
        entry("unsloth/gemma-4-E4B-it-GGUF", 1_730_000, 880, "2026-08-19", 7_520_000_000, "gemma4", 131_072, listOf("Q4_0", "Q4_K_M", "Q8_0"),
            base = "google/gemma-4-E4B-it", vision = true),
        entry("lmstudio-community/Llama-3.2-3B-Instruct-GGUF", 905_000, 320, "2024-09-25", 3_212_749_888, "llama", 131_072,
            listOf("Q3_K_L", "Q4_K_M", "Q6_K", "Q8_0"), base = "meta-llama/Llama-3.2-3B-Instruct"),
        entry("bartowski/microsoft_Phi-4-mini-instruct-GGUF", 455_000, 140, "2025-02-27", 3_836_021_856, "phi3", 131_072,
            listOf("Q4_K_M", "Q5_K_M", "Q8_0"), base = "microsoft/Phi-4-mini-instruct", tools = true),
        entry("HuggingFaceTB/SmolLM2-360M-Instruct-GGUF", 301_000, 95, "2024-11-01", 361_821_120, "llama", 8_192, listOf("Q8_0")),
        entry("Qwen/Qwen2.5-Coder-7B-Instruct-GGUF", 280_000, 210, "2024-11-11", 7_615_616_512, "qwen2", 32_768, listOf("Q4_K_M", "Q8_0")),
        entry("mistralai/Mistral-Small-3.1-24B-Instruct-GGUF", 120_000, 400, "2025-03-17", 23_572_403_200, "llama", 131_072,
            listOf("Q4_K_M", "Q8_0"), gated = true),
        entry("TheBloke/TinyLlama-1.1B-GGUF", 98_000, 60, "2023-09-04", 1_100_048_384, "llama", 2_048, listOf("Q4_K_M"), template = false),
    ).joinToString(",", "[", "]")

    private fun entry(
        repo: String, downloads: Long, likes: Long, created: String, parameters: Long, architecture: String, context: Long,
        quants: List<String>, base: String? = null, vision: Boolean = false, tools: Boolean = false, gated: Boolean = false,
        template: Boolean = true,
    ): String {
        val name = repo.substringAfter('/').removeSuffix("-GGUF")
        val files = quants.map { """{"rfilename":"$name-$it.gguf"}""" } + listOfNotNull("""{"rfilename":"mmproj-$name-f16.gguf"}""".takeIf { vision })
        val chat = if (template) (if (tools) "{% if tools %}{{ tools }}{% endif %}<|user|>" else "<|im_start|>{{ role }}") else ""
        val card = base?.let { ""","cardData":{"license":"apache-2.0","base_model":"$it"}""" } ?: ""
        return """{"id":"$repo","downloads":$downloads,"likes":$likes,"createdAt":"${created}T00:00:00.000Z",
            "tags":["gguf","text-generation"],"gguf":{"total":$parameters,"architecture":"$architecture","context_length":$context,
            "chat_template":"$chat"},"siblings":[${files.joinToString(",")}],"gated":${if (gated) "\"manual\"" else "false"}$card}"""
    }
}
