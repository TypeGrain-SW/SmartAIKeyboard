package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogModel
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogStore
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HfApi
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HfToken
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelDetails
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelFile
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem
import com.github.dm17ryk.smartaikeyboard.llm.download.ModelDownloads

// A catalogue model's page (#327): what it is, its license, its page on Hugging Face, and its files
// (one per quantisation) with their exact sizes, each downloaded in a tap when it fits.

fun modelPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val repo = CatalogUi.openRepo.orEmpty()
    val model = CatalogStore.view?.models?.firstOrNull { it.repo == repo }
    val registry = ModelRegistry(ctx)
    val files = ctx.column()
    val root = ctx.column {
        addView(ctx.cardTitle(model?.name ?: CatalogModel.displayName(repo.substringAfter('/'))))
        addView(ctx.dataLine(repo))
        if (model != null) {
            aboutModel(ctx, model).forEach { addView(it) }
            if (model.gated && !HfToken(ctx).isSaved()) addLink(host.linkTo(SettingsPage.DOWNLOADS, R.string.downloads_token_title))
        }
        addView(ctx.button(R.string.model_open_hf) { host.activity.openLink(model?.pageUrl ?: "${HfApi.SITE}/$repo") })
        addView(ctx.section(R.string.model_files))
        addView(ctx.note(R.string.model_files_note))
        addView(files, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    fun render(retry: Boolean = false) {
        files.removeAllViews()
        when (val state = CatalogStore.details(ctx, repo, retry)) {
            CatalogStore.Details.Loading -> files.addView(ctx.note(R.string.model_getting_files))
            is CatalogStore.Details.Failed -> {
                files.addView(ctx.note(if (state.offline) R.string.model_offline_files else R.string.model_hf_no_answer))
                files.addView(ctx.button(R.string.downloads_retry) { render(retry = true) })
            }
            is CatalogStore.Details.Ready -> showFiles(host, registry, model, state.details, files)
        }
    }

    var seenCatalog = -1
    var seenDownloads = -1
    val poll = object : Runnable {
        override fun run() {
            val downloads = ModelDownloads.queue(ctx).version
            if (CatalogStore.version != seenCatalog || downloads != seenDownloads) {
                seenCatalog = CatalogStore.version
                seenDownloads = downloads
                render()
            }
            root.postDelayed(this, POLL_MS)
        }
    }
    render()
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = poll.run()

        override fun onViewDetachedFromWindow(v: View) {
            root.removeCallbacks(poll)
        }
    })
    return PageContent(root)
}

/** The lines about [model]: maker, size, source and tags, license, and a note when it is gated. */
private fun aboutModel(ctx: Context, model: CatalogModel): List<View> = buildList {
    add(ctx.cardMarks(catalogMarks(ctx, model)))
    add(ctx.dataLine(catalogDescription(ctx, model)))
    add(ctx.dataLine(ctx.getString(R.string.model_downloads_likes, countLabel(model.downloads), countLabel(model.likes))))
    add(ctx.note(ctx.getString(R.string.model_license, model.license.ifEmpty { ctx.getString(R.string.model_license_unknown) })))
    if (model.gated) {
        val token = ctx.getString(if (HfToken(ctx).isSaved()) R.string.model_token_saved else R.string.model_token_add)
        add(ctx.note(ctx.getString(R.string.model_gated, token)))
    }
}

/** One card per file, smallest first: its quantisation and size, and what can be done with it. */
private fun showFiles(host: SettingsHost, registry: ModelRegistry, model: CatalogModel?, details: ModelDetails, box: LinearLayout) {
    val ctx = host.activity
    if (details.files.isEmpty()) {
        box.addView(ctx.note(R.string.model_no_file))
        return
    }
    val queue = ModelDownloads.queue(ctx).items()
    details.files.sortedBy { it.sizeBytes }.forEach { file ->
        val download = queue.firstOrNull { it.url == details.url(file) && it.state != DownloadItem.State.DONE }
        box.addView(fileCard(host, model, details, file, onPhone(registry, details, file), download), navRowParams(ctx))
    }
}

private fun fileCard(
    host: SettingsHost, model: CatalogModel?, details: ModelDetails, file: ModelFile, here: Boolean, download: DownloadItem?,
): View {
    val ctx = host.activity
    val problem = if (here || download != null) null else fileProblem(host, file)
    return ctx.card {
        addView(ctx.cardTitle(file.quant.ifEmpty { "GGUF" }))
        addView(ctx.dataLine("${ctx.size(file.sizeBytes)} · ${file.path}"))
        when {
            here -> addView(ctx.cardMarks(ctx.getString(R.string.models_on_phone)))
            download != null -> addView(ctx.button(downloadLabel(ctx, download)) { host.open(SettingsPage.DOWNLOADS) })
            problem != null -> {
                addView(ctx.note(problem))
                alpha = GREYED
            }
            else -> addView(ctx.button(ctx.getString(R.string.models_download_size, ctx.size(file.sizeBytes))) { downloadFile(host, model, details, file) })
        }
    }
}

/** "Downloading 45 %", "Paused", "Failed": a file's download, on its card (it opens Downloads). */
private fun downloadLabel(ctx: Context, item: DownloadItem): String = when (item.state) {
    DownloadItem.State.RUNNING ->
        if (item.percent >= 0) ctx.getString(R.string.model_dl_percent, item.percent) else ctx.getString(R.string.model_dl_running)
    DownloadItem.State.PAUSED -> ctx.getString(R.string.downloads_paused)
    DownloadItem.State.FAILED -> ctx.getString(R.string.model_dl_failed)
    DownloadItem.State.CHECKING -> ctx.getString(R.string.model_dl_checking)
    else -> ctx.getString(R.string.model_dl_waiting)
}

private const val GREYED = 0.5f
private const val POLL_MS = 500L
