package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.view.View
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.LlmModel
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.DateFormat
import java.util.Date

// The models on this phone (#327): the default and the user's own, with Use and Delete. Shown on the
// Models page and on the Downloads page ("On this phone").

/** "386 MB · Q8_0 · ChatML · trained for 8,192 tokens": what the Models page says about [entry]. */
internal fun modelDetails(ctx: Context, entry: ModelEntry): String = buildList {
    add(ctx.size(entry.sizeBytes))
    add(quantLabel(ctx, entry.quantisation))
    add(entry.format.label(ctx))
    if (entry.contextLength > 0) add(ctx.getString(R.string.models_trained_for, entry.contextLength))
}.joinToString(" · ")

/** "Name in the file: MiniCPM5-15B-A2.5B-job1616654-iter000164": the GGUF's own name, as a detail (#341). */
internal fun nameInFileLine(ctx: Context, name: String): String = ctx.getString(R.string.models_name_in_file, name)

/** When [entry] came to the phone: its own date, else its file's (the default's download). */
internal fun addedOn(registry: ModelRegistry, entry: ModelEntry): Long =
    entry.addedAt.takeIf { it > 0 } ?: if (entry.builtIn && registry.ready(entry)) registry.file(entry).lastModified() else 0

/**
 * What the default's card says in place of Download while its own download runs or is checked: a
 * second Download would delete it and start the gigabytes again. Null when Download is offered.
 */
internal fun defaultDownloadNote(ctx: Context, state: ModelStore.State): String? = when (state) {
    is ModelStore.State.Downloading -> ctx.getString(R.string.models_default_downloading)
    ModelStore.State.Checking -> ctx.getString(R.string.models_default_checking)
    else -> null
}

/**
 * One model on the phone: its name, marks, details, date, tags and source; Use; Delete for every
 * model (the default too: it can be downloaded again), and Download for the default when it is not here
 * and not already downloading ([defaultState]: the default's download, read from the phone when null);
 * then [downloads] leads to its progress, from another page than that one.
 */
internal fun installedCard(
    ctx: Context, registry: ModelRegistry, entry: ModelEntry, inUse: Boolean, onChange: () -> Unit, downloadDefault: () -> Unit,
    defaultState: ModelStore.State? = null, downloads: PageLink? = null,
): View {
    val ready = registry.ready(entry)
    val downloading = if (entry.builtIn && !ready) defaultDownloadNote(ctx, defaultState ?: ModelStore(ctx).state(LlmModel.GEMMA4_E4B)) else null
    val marks = listOfNotNull(
        ctx.getString(R.string.models_mark_default).takeIf { entry.builtIn },
        ctx.getString(R.string.models_mark_in_use).takeIf { inUse && ready },
    ).joinToString(" · ")
    return ctx.card {
        addView(ctx.cardTitle(entry.displayName))
        if (marks.isNotEmpty()) addView(ctx.cardMarks(marks))
        val from = if (entry.builtIn) ctx.getString(R.string.models_from_license, entry.source, entry.license) else ctx.getString(R.string.models_from, entry.source)
        addView(ctx.dataLine(modelDetails(ctx, entry)))
        // A download is titled by its repository (#341); the name its file gives stays here.
        entry.nameInFile?.let { addView(ctx.dataLine(nameInFileLine(ctx, it))) }
        val added = addedOn(registry, entry)
        if (added > 0) addView(ctx.note(ctx.getString(R.string.models_added, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(added)))))
        if (entry.tags.isNotEmpty()) addView(ctx.dataLine(entry.tags.joinToString(" · ") { tagLabel(ctx, it) }))
        addView(ctx.dataLine(when {
            ready || downloading != null -> from
            entry.builtIn -> ctx.getString(R.string.models_not_downloaded_yet, from)
            else -> ctx.getString(R.string.models_file_missing, from)
        }))
        if (downloading != null) {
            addView(ctx.note(downloading))
            downloads?.let(::addLink)
            return@card
        }
        val use = ctx.button(if (inUse && ready) R.string.models_mark_in_use else R.string.models_use) {
            registry.choose(entry.id)
            onChange()
        }.apply { isEnabled = ready && !(inUse && ready) }
        val delete = ctx.button(R.string.models_delete) { confirmDelete(ctx, registry, entry, onChange) }
        val cannot = if (entry.builtIn && !ready) cannotRunText(ctx) else null
        if (cannot != null) { // never a download of what cannot run (#1126)
            addView(ctx.note(cannot))
            return@card
        }
        val buttons = when {
            entry.builtIn && !ready -> listOf(ctx.button(ctx.getString(R.string.models_download_size, ctx.size(entry.sizeBytes))) { downloadDefault() })
            else -> listOf(use, delete)
        }
        addView(ctx.row(*buttons.toTypedArray()))
    }
}

private fun confirmDelete(ctx: Context, registry: ModelRegistry, entry: ModelEntry, onDone: () -> Unit) {
    val back = if (entry.builtIn) ctx.getString(R.string.models_delete_back_default) else ctx.getString(R.string.models_delete_back_own, ModelEntry.DEFAULT.name)
    MaterialAlertDialogBuilder(ctx)
        .setTitle(ctx.getString(R.string.models_delete_title, entry.displayName))
        .setMessage(ctx.getString(R.string.models_delete_message, ctx.size(entry.sizeBytes), back))
        .setNegativeButton(R.string.common_cancel, null)
        .setPositiveButton(R.string.models_delete) { _, _ ->
            if (entry.builtIn) ModelStore(ctx).delete(LlmModel.GEMMA4_E4B) else registry.delete(entry.id)
            onDone()
        }
        .show()
}
