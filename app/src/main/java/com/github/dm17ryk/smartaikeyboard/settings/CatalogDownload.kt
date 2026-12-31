package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.Gguf
import com.github.dm17ryk.smartaikeyboard.llm.ModelImporter
import com.github.dm17ryk.smartaikeyboard.llm.ModelLimits
import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogModel
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogStore
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HfApi
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelDetails
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelFile
import com.github.dm17ryk.smartaikeyboard.llm.catalog.Pick
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadQueue
import com.github.dm17ryk.smartaikeyboard.llm.download.ModelDownloads
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.IOException
import java.util.concurrent.Executors

// Downloading a catalogue model's file (#327): from its page, or in one tap from "For this phone".

/** Why [file] cannot be downloaded to this phone (room, memory), or null. */
internal fun fileProblem(host: SettingsHost, file: ModelFile): String? = fileProblem(host.activity, file)

private fun fileProblem(ctx: Context, file: ModelFile): String? {
    cannotRunText(ctx)?.let { return it }
    val phone = ModelImporter.phone(ctx)
    return ModelLimits.problem(file.sizeBytes, phone.freeBytes, phone.totalRamBytes)?.text(ctx)
}

/**
 * Whether [details]' [file] is already a model on the phone: downloaded from that repository, or the
 * same file (its SHA-256) however it came.
 */
internal fun onPhone(registry: ModelRegistry, details: ModelDetails, file: ModelFile): Boolean =
    file.sha256?.let(registry::hasFile) == true ||
        registry.users().any { it.source.contains(repoFiles(details.repo)) && it.source.endsWith("/${file.path}") }

/**
 * Whether "For this phone"'s [pick] is on the phone: a model downloaded from its repository in its
 * quantisation. The pick's file and hash are read only when it is downloaded; [downloadFile] then
 * also refuses the same file by its hash.
 */
internal fun onPhone(registry: ModelRegistry, pick: Pick): Boolean = registry.users().any {
    it.source.contains(repoFiles(pick.model.repo)) && Gguf.quantInName(it.source.substringAfterLast('/')) == pick.quant
}

/** The part of a file link that says it is in [repo] ("/<repo>/resolve/"). */
private fun repoFiles(repo: String) = "/$repo/resolve/"

/**
 * Queues [file] of [details], after checking it is not on the phone already (the same key the import
 * refuses a second copy by) and that it fits; [model] gives its name and tags.
 */
internal fun downloadFile(host: SettingsHost, model: CatalogModel?, details: ModelDetails, file: ModelFile) {
    if (ModelDownloads.installed(host.activity, file.sha256)) {
        Toast.makeText(host.activity, ModelProblem.Already.text(host.activity), Toast.LENGTH_LONG).show()
        return
    }
    fileProblem(host, file)?.let { problem ->
        MaterialAlertDialogBuilder(host.activity).setTitle(R.string.catalog_not_fit).setMessage(problem).setPositiveButton(android.R.string.ok, null).show()
        return
    }
    startDownload(host, catalogRequest(model, details, file))
}

private fun catalogRequest(model: CatalogModel?, details: ModelDetails, file: ModelFile) = DownloadQueue.Request(
    name = model?.name ?: CatalogModel.displayName(details.repo.substringAfter('/')),
    fileName = file.path.substringAfterLast('/'),
    url = details.url(file),
    totalBytes = file.sizeBytes,
    sha256 = file.sha256,
    quant = file.quant,
    tags = model?.tags.orEmpty(),
)

/** One tap from "For this phone": the model's files are read, then its smallest [quant] file is queued. */
internal fun downloadQuant(host: SettingsHost, model: CatalogModel, quant: String) {
    val ctx = host.activity
    val main = Handler(Looper.getMainLooper())
    Toast.makeText(ctx, ctx.getString(R.string.catalog_getting_files, model.name), Toast.LENGTH_SHORT).show()
    pickWorker.execute {
        val details = try {
            HfApi.details(CatalogStore.client(ctx), model.repo)
        } catch (e: IOException) {
            null
        }
        main.post { quantPicked(host, model, quant, details) }
    }
}

/**
 * The end of a "For this phone" tap, once [details] were read (null: Hugging Face did not answer). The
 * tap asked for the download, so a screen recreated meanwhile (a rotation) does not drop it: it is
 * queued without the screen, and a problem is said in a toast instead of a dialog.
 */
internal fun quantPicked(host: SettingsHost, model: CatalogModel, quant: String, details: ModelDetails?) {
    val ctx = host.activity
    val app = ctx.applicationContext
    val file = details?.files?.filter { it.quant == quant }?.minByOrNull { it.sizeBytes }
    when {
        details == null || file == null ->
            Toast.makeText(app, ctx.getString(R.string.catalog_hf_no_answer_open), Toast.LENGTH_LONG).show()
        !ctx.isDestroyed -> downloadFile(host, model, details, file)
        else -> {
            val problem = if (ModelDownloads.installed(app, file.sha256)) ModelProblem.Already.text(ctx) else fileProblem(ctx, file)
            if (problem == null) ModelDownloads.add(app, catalogRequest(model, details, file))
            Toast.makeText(app, problem ?: ctx.getString(R.string.catalog_downloading_see, model.name), Toast.LENGTH_LONG).show()
        }
    }
}

private val pickWorker = Executors.newSingleThreadExecutor { r -> Thread(r, "model-pick").apply { isDaemon = true } }
