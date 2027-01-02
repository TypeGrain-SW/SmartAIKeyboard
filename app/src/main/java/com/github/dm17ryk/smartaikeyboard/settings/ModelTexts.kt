package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import androidx.core.text.BidiFormatter
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.ChatFormat
import com.github.dm17ryk.smartaikeyboard.llm.Gguf
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelImporter
import com.github.dm17ryk.smartaikeyboard.llm.ModelLimits
import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem
import com.github.dm17ryk.smartaikeyboard.llm.download.Failure
import com.github.dm17ryk.smartaikeyboard.llm.download.LinkDownload

// What the model pages say about sizes, problems and failures (#775), in the phone's language. The
// llm package keeps them as values (ModelProblem, Failure, LlmFailure); the keyboard still shows the
// English sentences LlmFailure carries.

/** "4.8 GB" ("4,8 ГБ" in Russian). */
internal fun Context.gb(bytes: Long): String = getString(R.string.size_gb, bytes / BYTES_PER_GB)

/** "4.8 GB", or "386 MB" for a file under a gigabyte (a small model, #327). */
internal fun Context.size(bytes: Long): String =
    if (bytes >= GIGA) gb(bytes) else getString(R.string.size_mb, (bytes + HALF_MEGA) / MEGA)

/** "Not enough room on this phone: 120 MB more is needed." Rounded up, so that freeing what it says is enough. */
internal fun Context.noRoom(missing: Long): String {
    val size = size(missing + if (missing >= GIGA) BYTES_PER_GB.toLong() / 20 else HALF_MEGA - 1)
    return getString(R.string.language_packs_missing, BidiFormatter.getInstance(resources.configuration.locales[0]).unicodeWrap(size))
}

/** "1.2 GB of 2.0 GB · 60 % · 8.5 MB/s": a download's figures, as its row shows them. */
internal fun Context.progressText(item: DownloadItem): String = buildList {
    add(if (item.totalBytes > 0) getString(R.string.download_progress_of, size(item.doneBytes), size(item.totalBytes)) else size(item.doneBytes))
    if (item.percent >= 0) add("${item.percent} %")
    if (item.bytesPerSecond > 0) add(speed(item.bytesPerSecond))
}.joinToString(" · ")

/** "8.5 MB/s", or "300 KB/s" under a megabyte a second. */
internal fun Context.speed(bytesPerSecond: Long): String =
    if (bytesPerSecond >= MEGA) getString(R.string.download_speed_mb, bytesPerSecond / MEGA.toDouble())
    else getString(R.string.download_speed_kb, bytesPerSecond / KILO)

/** Why a model cannot be added, downloaded or run. */
internal fun ModelProblem.text(ctx: Context): String = when (this) {
    is ModelProblem.NoSpace -> ctx.getString(R.string.problem_no_space, ctx.size(size), ctx.gb(ModelLimits.SPARE_BYTES), ctx.size(free))
    is ModelProblem.NoSpaceForDefault -> ctx.getString(R.string.problem_no_space_default, ctx.gb(size), ctx.gb(free))
    is ModelProblem.TooBig -> ctx.getString(R.string.problem_too_big, ctx.size(size), ctx.gb(memory))
    ModelProblem.NotChat -> ctx.getString(R.string.problem_not_chat)
    ModelProblem.NoTemplate -> ctx.getString(R.string.problem_no_template)
    ModelProblem.Already -> ctx.getString(R.string.problem_already)
    ModelProblem.CopyFailed -> ctx.getString(R.string.problem_copy_failed)
    ModelProblem.NoRoom -> ctx.getString(R.string.problem_no_room, ctx.gb(ModelLimits.SPARE_BYTES))
    ModelProblem.Unreadable -> ctx.getString(R.string.problem_unreadable)
    ModelProblem.NoAccess -> ctx.getString(R.string.problem_no_access)
    ModelProblem.NotGguf -> ctx.getString(R.string.problem_not_gguf)
    ModelProblem.Damaged -> ctx.getString(R.string.problem_damaged)
    is ModelProblem.OldGguf -> ctx.getString(R.string.problem_old_gguf, version)
    ModelProblem.NoArchitecture -> ctx.getString(R.string.problem_no_architecture)
    is ModelProblem.DownloadFailed -> ctx.getString(R.string.problem_download_failed, code)
}

/** Why a download stopped. */
internal fun Failure.text(ctx: Context): String = ctx.getString(when (this) {
    Failure.NO_SPACE -> R.string.download_failure_no_space
    Failure.NETWORK_LOST -> R.string.download_failure_network_lost
    Failure.FILE_CHANGED -> R.string.download_failure_file_changed
    Failure.NEEDS_TOKEN -> R.string.download_failure_needs_token
    Failure.GONE -> R.string.download_failure_gone
    Failure.SERVER -> R.string.download_failure_server
    Failure.DAMAGED -> R.string.download_failure_damaged
    Failure.REFUSED -> R.string.download_failure_refused
})

/**
 * Why a failed download stopped: its refused file's [DownloadItem.problem], else the sentence an older
 * build saved, else its [Failure].
 */
internal fun failedText(ctx: Context, item: DownloadItem): String =
    item.problem?.text(ctx) ?: item.message.ifEmpty { item.failure?.text(ctx).orEmpty() }

/** Why a link cannot be used. */
internal fun LinkDownload.Problem.text(ctx: Context): String = ctx.getString(when (this) {
    LinkDownload.Problem.EMPTY -> R.string.link_problem_empty
    LinkDownload.Problem.NOT_HTTPS -> R.string.link_problem_not_https
})

/** How a copy of a picked file ended: the model added, why none was, or Cancelled. */
internal fun ModelImporter.State.Ended.text(ctx: Context): String = when {
    added != null -> ctx.getString(R.string.models_import_added, isolated(added))
    problem != null -> problem.text(ctx)
    else -> ctx.getString(R.string.models_import_cancelled)
}

/** Why this device cannot run the on-device model (#1126), or null when nothing says it cannot. */
internal fun cannotRunText(ctx: Context): String? = NativeLlm.obstacle()?.let { LlmFailure.unsupported(it).text(ctx) }

/** Why a request gave no answer, with the engine's own words after it when it said any. */
internal fun LlmFailure.text(ctx: Context): String = when (kind) {
    LlmFailure.Kind.NOT_STARTED -> ctx.getString(R.string.ai_error_not_started)
    LlmFailure.Kind.STOPPED -> ctx.getString(R.string.ai_error_stopped)
    LlmFailure.Kind.PROCESS_STOPPED -> ctx.getString(R.string.ai_error_process_stopped)
    LlmFailure.Kind.UNSUPPORTED -> ctx.getString(R.string.ai_cannot_run)
    LlmFailure.Kind.OLD_ANDROID -> ctx.getString(R.string.ai_needs_android)
    LlmFailure.Kind.NOT_ARM64 -> ctx.getString(R.string.ai_needs_arm64)
    LlmFailure.Kind.OLD_CPU -> ctx.getString(R.string.ai_cpu_too_old)
    LlmFailure.Kind.NOT_LOADED ->
        if (detail.isEmpty()) ctx.getString(R.string.ai_error_not_loaded) else ctx.getString(R.string.ai_error_not_loaded_detail, detail)
    LlmFailure.Kind.FAILED ->
        if (detail.isEmpty()) ctx.getString(R.string.ai_error_failed) else ctx.getString(R.string.ai_error_failed_detail, detail)
    LlmFailure.Kind.OTHER -> english
}

/** The Models page's notice that the chosen model went back to the default; an older build's sentence as it is. */
internal fun ModelRegistry.Notice.text(ctx: Context): String {
    legacy?.let { return it }
    val head = ctx.getString(R.string.models_fallback_notice, isolated(name), isolated(ModelEntry.DEFAULT.name))
    return listOfNotNull(head, why?.text(ctx)).joinToString(" ")
}

/** A model's chat format: its name, and "thinking off" in the page's language. */
internal fun ChatFormat.label(ctx: Context): String =
    if (this == ChatFormat.CHATML_NO_THINK) ctx.getString(R.string.chat_format_no_think, ChatFormat.CHATML.label) else label

/** A quantisation's name, or "unknown" in the page's language when the file did not say. */
internal fun quantLabel(ctx: Context, quant: String): String =
    if (quant == Gguf.UNKNOWN_QUANT) ctx.getString(R.string.quant_unknown) else quant

/** A catalogue mark ("vision", "tools", "thinking") in the page's language; another tag as it is. */
internal fun tagLabel(ctx: Context, tag: String): String = when (tag) {
    "vision" -> ctx.getString(R.string.tag_vision)
    "tools" -> ctx.getString(R.string.tag_tools)
    "thinking" -> ctx.getString(R.string.tag_thinking)
    else -> tag
}

private const val BYTES_PER_GB = 1e9
private const val GIGA = 1_000_000_000L
private const val MEGA = 1_000_000L
private const val HALF_MEGA = 500_000L
private const val KILO = 1_000L
