package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.StylePanelLogic
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm

// The On-device AI page's Model section (#341): the model the keyboard runs now, the default or one of
// the user's own, as the Models page chose it.

/**
 * The Model section's lines for [entry]: its name, its details with Default or Your own, the name in
 * its file when it is shown by another, [readiness] with where it last ran ([device], the backend the
 * model process loaded it on; empty when not known), and the panels that run it (#604: all in the
 * language of [ctx]).
 */
internal fun modelInUseLines(ctx: Context, entry: ModelEntry, readiness: String, device: String): List<String> = buildList {
    add(entry.displayName)
    add(
        listOf(
            ctx.size(entry.sizeBytes), quantLabel(ctx, entry.quantisation), entry.format.label(ctx), entry.license,
            ctx.getString(if (entry.builtIn) R.string.models_mark_default else R.string.models_mark_your_own),
        )
            .filter { it.isNotBlank() }
            .joinToString(" · "),
    )
    entry.nameInFile?.let { add(nameInFileLine(ctx, it)) }
    val engine = StylePanelLogic.engineName(device)
    add(if (engine.isEmpty()) readiness else ctx.getString(R.string.ai_last_ran, readiness, engine))
    add(ctx.getString(R.string.ai_model_used_by))
}

/**
 * Whether [entry] can run: [ready] is the Models page's check (ModelRegistry.ready); the default not
 * ready says where its own download stands ([defaultState]).
 */
internal fun modelReadiness(ctx: Context, entry: ModelEntry, ready: Boolean, defaultState: ModelStore.State): String = when {
    ready -> ctx.getString(R.string.ai_ready)
    !entry.builtIn -> ctx.getString(R.string.ai_file_missing)
    else -> when (defaultState) {
        ModelStore.State.Missing -> ctx.getString(R.string.ai_not_downloaded)
        is ModelStore.State.Downloading ->
            ctx.getString(R.string.ai_downloading, ctx.gb(defaultState.done), ctx.gb(defaultState.total))
        ModelStore.State.Checking -> ctx.getString(R.string.ai_checking_download)
        ModelStore.State.Ready -> ctx.getString(R.string.ai_ready)
        is ModelStore.State.Failed -> defaultState.problem.text(ctx)
    }
}

/**
 * What Try it says when [entry] failed to load or stopped the model process on [device]. A forced
 * backend may simply be missing on this phone (the engine tries only that one), so it is named and Auto
 * suggested. Try it never changes the keyboard's model for a failure: the panel's own run decides that.
 */
internal fun tryItFailure(ctx: Context, entry: ModelEntry, device: NativeLlm.Device, message: String): String =
    if (device == NativeLlm.Device.AUTO) message else ctx.getString(R.string.ai_try_failure, entry.displayName, device.name, message)

/** Try it's info line: the model that answered, where ([device]; "Done" when not known), then [tail]. */
internal fun tryItInfo(ctx: Context, entry: ModelEntry, device: String, tail: String): String =
    ctx.getString(R.string.ai_try_info, entry.displayName, StylePanelLogic.engineName(device).ifEmpty { ctx.getString(R.string.ai_try_done) }, tail)
