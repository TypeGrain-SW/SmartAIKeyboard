package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogStore
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadQueue
import com.github.dm17ryk.smartaikeyboard.llm.download.LinkDownload
import com.github.dm17ryk.smartaikeyboard.llm.download.ModelDownloads
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.IOException
import java.util.concurrent.Executors

// "Add your own" (#327): a .gguf file on the phone (part 1's import), or a download link.

/** Asks where the model comes from: a file on the phone, or a link. */
internal fun addYourOwn(host: SettingsHost) {
    val ctx = host.activity
    MaterialAlertDialogBuilder(ctx)
        .setTitle(R.string.models_add_title)
        .setItems(addChoices(ctx)) { _, which ->
            if (which == 0) host.pickModelFile() else askForLink(host)
        }
        .setNegativeButton(R.string.common_cancel, null)
        .show()
}

/** A file always; a link to download only where the model can run (#1126). */
internal fun addChoices(ctx: Context): Array<String> = listOfNotNull(
    ctx.getString(R.string.models_add_file),
    ctx.getString(R.string.models_add_link).takeIf { NativeLlm.obstacle() == null },
).toTypedArray()

private fun askForLink(host: SettingsHost) {
    val ctx = host.activity
    val field = EditText(ctx).typedText().apply {
        hint = ctx.getString(R.string.models_link_hint)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        textDirection = android.view.View.TEXT_DIRECTION_LTR
    }
    MaterialAlertDialogBuilder(ctx)
        .setTitle(R.string.models_link_title)
        .setMessage(R.string.models_link_message)
        .setView(ctx.column {
            setPadding(ctx.dp(20), 0, ctx.dp(20), 0)
            addView(field)
        })
        .setNegativeButton(R.string.common_cancel, null)
        .setPositiveButton(R.string.models_next) { _, _ ->
            val url = LinkDownload.normalize(field.text.toString())
            val problem = LinkDownload.problem(url)
            if (problem != null) Toast.makeText(ctx, problem.text(ctx), Toast.LENGTH_LONG).show() else askSize(host, url)
        }
        .show()
}

/** Asks the server for the file's size, then shows it and asks to download. */
private fun askSize(host: SettingsHost, url: String) {
    val ctx = host.activity
    val main = Handler(Looper.getMainLooper())
    linkWorker.execute {
        val size = try {
            LinkDownload.size(CatalogStore.client(ctx), url)
        } catch (e: IOException) {
            null
        }
        main.post {
            if (ctx.isDestroyed) return@post
            if (size == null) {
                Toast.makeText(ctx, ctx.getString(R.string.models_link_no_answer), Toast.LENGTH_LONG).show()
            } else {
                confirmLink(host, url, size)
            }
        }
    }
}

private fun confirmLink(host: SettingsHost, url: String, size: Long) {
    val ctx = host.activity
    val request = LinkDownload.request(url, size)
    val sizeText = if (size > 0) ctx.size(size) else ctx.getString(R.string.models_size_unknown)
    MaterialAlertDialogBuilder(ctx)
        .setTitle(ctx.getString(R.string.models_download_title, request.fileName))
        .setMessage(ctx.getString(R.string.models_download_message, sizeText, java.net.URL(url).host))
        .setNegativeButton(R.string.common_cancel, null)
        .setPositiveButton(R.string.models_download) { _, _ -> startDownload(host, request) }
        .show()
}

/** Queues [request], asks for the notification once, and opens Downloads. */
internal fun startDownload(host: SettingsHost, request: DownloadQueue.Request) {
    host.askForNotifications()
    if (ModelDownloads.add(host.activity, request) == null) {
        Toast.makeText(host.activity, host.activity.getString(R.string.models_https_only), Toast.LENGTH_LONG).show()
        return
    }
    host.open(SettingsPage.DOWNLOADS)
}

private val linkWorker = Executors.newSingleThreadExecutor { r -> Thread(r, "model-link").apply { isDaemon = true } }
