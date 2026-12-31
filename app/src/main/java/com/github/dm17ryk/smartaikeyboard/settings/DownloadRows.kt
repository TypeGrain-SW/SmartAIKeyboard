package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.text.InputType
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.LlmModel
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HfToken
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem.State
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadPrefs
import com.github.dm17ryk.smartaikeyboard.llm.download.ModelDownloads
import java.text.DateFormat
import java.util.Date

// The rows of the Downloads page (#327): a download with its progress and buttons, a finished one,
// the default model's own download, and the download settings.

/** What [item]'s row says under its progress: where it stands, or why it stopped. */
internal fun downloadStateText(ctx: Context, item: DownloadItem): String = when (item.state) {
    State.QUEUED -> ctx.getString(R.string.downloads_queued)
    State.RUNNING -> ""
    State.PAUSED -> ctx.getString(R.string.downloads_paused)
    State.WAITING_WIFI -> ctx.getString(R.string.downloads_waiting_wifi)
    State.WAITING_NETWORK -> ctx.getString(R.string.downloads_waiting_network)
    State.CHECKING -> ctx.getString(R.string.downloads_checking_file)
    State.FAILED -> failedText(ctx, item)
    State.DONE -> ctx.getString(R.string.downloads_added_as, item.message)
}

/** A button of a download's row (#604: its label comes from the app's strings, so the row acts on this, not on the label). */
internal enum class DownloadAction(@StringRes val label: Int) {
    PAUSE(R.string.downloads_pause),
    RESUME(R.string.downloads_resume),
    RETRY(R.string.downloads_retry),
    CANCEL(R.string.common_cancel),
}

/** The buttons [item] has: Pause and Cancel while it goes, Resume or Retry when it stopped. */
internal fun downloadActions(item: DownloadItem, canRun: Boolean = true): List<DownloadAction> = when (item.state) {
    State.QUEUED, State.RUNNING, State.WAITING_WIFI, State.WAITING_NETWORK -> listOf(DownloadAction.PAUSE, DownloadAction.CANCEL)
    State.PAUSED -> listOf(DownloadAction.RESUME, DownloadAction.CANCEL)
    State.FAILED -> listOf(DownloadAction.RETRY, DownloadAction.CANCEL)
    State.CHECKING, State.DONE -> emptyList()
}.filter { canRun || (it != DownloadAction.RESUME && it != DownloadAction.RETRY) }

/** A download not finished: name, file, progress bar, figures, state, buttons. */
internal fun downloadRow(ctx: Context, item: DownloadItem): View = ctx.card {
    addView(ctx.cardTitle(item.name))
    addView(ctx.dataLine(listOf(item.fileName, item.quant).filter { it.isNotEmpty() }.distinct().joinToString(" · ")))
    if (item.state != State.FAILED) addView(progressBar(ctx, item.percent, item.state == State.RUNNING || item.state == State.CHECKING))
    if (item.doneBytes > 0 || item.totalBytes > 0) addView(ctx.dataLine(ctx.progressText(item)))
    downloadStateText(ctx, item).takeIf { it.isNotEmpty() }?.let { addView(ctx.note(it)) }
    val queue = ModelDownloads.queue(ctx)
    val cannot = cannotRunText(ctx)
    if (cannot != null) addView(ctx.note(cannot))
    val buttons = downloadActions(item, canRun = cannot == null).map { action ->
        ctx.button(action.label) {
            when (action) {
                DownloadAction.PAUSE -> queue.pause(item.id)
                DownloadAction.RESUME, DownloadAction.RETRY -> if (!ModelDownloads.resume(ctx, item.id)) {
                    // Its file came meanwhile another way: Cancel takes it off the list.
                    Toast.makeText(ctx, ModelProblem.Already.text(ctx), Toast.LENGTH_LONG).show()
                }
                DownloadAction.CANCEL -> queue.cancel(item.id)
            }
        }
    }
    if (buttons.isNotEmpty()) addView(ctx.row(*buttons.toTypedArray()))
    contentDescription = listOf(item.name, ctx.progressText(item), downloadStateText(ctx, item)).filter { it.isNotEmpty() }.joinToString(". ")
}

/** A finished download: the model it became, and when. */
internal fun finishedRow(ctx: Context, item: DownloadItem): View = ctx.card {
    addView(ctx.cardTitle(item.name))
    addView(ctx.dataLine("${ctx.size(item.totalBytes)} · ${item.fileName}"))
    // The date on its own line, in the phone's language and direction: inside an English sentence, or a
    // left-to-right data line, a Hebrew date breaks its order.
    addView(ctx.note(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(item.finishedAt))))
    addView(ctx.note(R.string.downloads_done_note))
}

/**
 * The default model's own download (the system's download manager): its progress and Cancel, the
 * check of a whole file, or why it failed with Retry. Null when it is not downloading.
 */
internal fun defaultDownloadRow(ctx: Context, state: ModelStore.State, cancel: () -> Unit, retry: (() -> Unit)?): View? {
    val total = LlmModel.GEMMA4_E4B.sizeBytes
    val (figures, text) = when (state) {
        is ModelStore.State.Downloading -> {
            val percent = if (state.total > 0) (state.done * PERCENT / state.total).toInt() else 0
            ctx.getString(R.string.downloads_figures, ctx.size(state.done), ctx.size(state.total), percent) to ""
        }
        ModelStore.State.Checking ->
            ctx.getString(R.string.downloads_figures_checking, ctx.size(total)) to ctx.getString(R.string.downloads_checking_file)
        is ModelStore.State.Failed -> "" to state.problem.text(ctx)
        else -> return null
    }
    return ctx.card {
        addView(ctx.cardTitle(ModelEntry.DEFAULT.name))
        addView(ctx.cardMarks(ctx.getString(R.string.models_mark_default)))
        if (state is ModelStore.State.Downloading) {
            val percent = if (state.total > 0) (state.done * PERCENT / state.total).toInt() else -1
            addView(progressBar(ctx, percent, running = true))
        }
        if (figures.isNotEmpty()) addView(ctx.dataLine(figures))
        if (text.isNotEmpty()) addView(ctx.note(text))
        when (state) {
            is ModelStore.State.Downloading -> addView(ctx.row(ctx.button(DownloadAction.CANCEL.label) { cancel() }))
            is ModelStore.State.Failed -> if (retry != null) addView(ctx.row(ctx.button(DownloadAction.RETRY.label) { retry() }))
            else -> Unit
        }
    }
}

/** The download settings: mobile data, and the optional Hugging Face token. */
internal fun downloadSettings(ctx: Context): View = ctx.column {
    addView(ctx.switch(R.string.downloads_mobile_data, DownloadPrefs.allowMobileData(ctx)) { allowed ->
        DownloadPrefs.setAllowMobileData(ctx, allowed)
        ModelDownloads.queue(ctx).kick()
        ModelDownloads.keepRunning(ctx)
    })
    addView(ctx.note(R.string.downloads_mobile_data_note))
    addView(ctx.note(mobileDataNote(ctx, ModelStore(ctx).state(LlmModel.GEMMA4_E4B) is ModelStore.State.Downloading)))
    addView(ctx.subheading(R.string.downloads_token_title))
    addView(ctx.note(R.string.downloads_token_note))
    val tokenBox = ctx.column()
    addView(tokenBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    showToken(ctx, tokenBox)
}

/**
 * What the mobile data switch cannot change: the default model downloads through Android's download
 * manager, which takes the choice once, when the download starts, and cannot resume a new request from
 * the bytes already there. [defaultDownloading]: that download runs now.
 */
internal fun mobileDataNote(ctx: Context, defaultDownloading: Boolean): String =
    ctx.getString(
        if (defaultDownloading) R.string.downloads_mobile_data_running else R.string.downloads_mobile_data_idle,
        ModelEntry.DEFAULT.name,
    )

/** The token's part: Delete when one is saved, else a hidden field and Save. The token is never shown. */
private fun showToken(ctx: Context, box: LinearLayout) {
    box.removeAllViews()
    val token = HfToken(ctx)
    if (token.isSaved()) {
        box.addView(ctx.note(R.string.downloads_token_saved))
        box.addView(ctx.button(R.string.downloads_token_delete) {
            token.write("")
            showToken(ctx, box)
        })
        return
    }
    val field = EditText(ctx).apply {
        hint = ctx.getString(R.string.downloads_token_hint)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        textDirection = View.TEXT_DIRECTION_LTR
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    }
    box.addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    box.addView(ctx.button(R.string.downloads_token_save) {
        val typed = field.text.toString().trim()
        if (typed.isEmpty()) return@button
        val saved = token.write(typed)
        field.setText("")
        if (!saved) Toast.makeText(ctx, ctx.getString(R.string.downloads_token_not_stored), Toast.LENGTH_LONG).show()
        showToken(ctx, box)
    })
}

/** A horizontal bar: [percent] filled, or moving while the size is not known and it [running]. */
internal fun progressBar(ctx: Context, percent: Int, running: Boolean) =
    ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = PERCENT
        isIndeterminate = percent < 0 && running
        progress = percent.coerceAtLeast(0)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

private const val PERCENT = 100
