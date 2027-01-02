package com.github.dm17ryk.smartaikeyboard.settings

import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.llm.LlmModel
import com.github.dm17ryk.smartaikeyboard.llm.ModelCheck
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem
import com.github.dm17ryk.smartaikeyboard.llm.download.ModelDownloads

// "Downloads" (#327): the models downloading (progress, speed, Pause, Resume, Retry, Cancel), the ones
// just finished, the models on this phone with Delete, and the download settings.

fun downloadsPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val registry = ModelRegistry(ctx)
    val store = ModelStore(ctx)
    val queue = ModelDownloads.queue(ctx)
    ModelDownloads.goOnIfHeld(ctx) // back after Android's time limit stopped them (the notification opens here)
    // Lets the model process drop a deleted model at once; closed with the page.
    val client = LlmClient(ctx)
    val runningBox = ctx.column()
    val finishedBox = ctx.column()
    val phoneBox = ctx.column()

    fun downloadDefault() {
        host.askForNotifications()
        val state = store.download(LlmModel.GEMMA4_E4B)
        if (state is ModelStore.State.Failed) Toast.makeText(ctx, state.problem.text(ctx), Toast.LENGTH_LONG).show()
    }

    fun renderPhone() {
        phoneBox.removeAllViews()
        val active = registry.active()
        val onChange = { client.unload(); renderPhone() }
        (listOf(ModelEntry.DEFAULT) + registry.users()).forEach { entry ->
            val inUse = if (entry.builtIn) active.builtIn else entry.id == active.id
            phoneBox.addView(installedCard(ctx, registry, entry, inUse, onChange, ::downloadDefault), navRowParams(ctx))
        }
    }

    /** Checks the default's whole file when it is [state] Checking (the one check Models and the AI page share). */
    fun verifyDefault(state: ModelStore.State) {
        ModelCheck.whenChecking(store, state, LlmModel.GEMMA4_E4B) { ok ->
            ctx.runOnUiThread {
                if (!ok) Toast.makeText(ctx, ctx.getString(R.string.models_damaged_default), Toast.LENGTH_LONG).show()
                renderPhone()
            }
        }
    }

    fun renderDownloads() {
        val items = queue.items()
        runningBox.removeAllViews()
        val defaultState = store.state(LlmModel.GEMMA4_E4B)
        verifyDefault(defaultState)
        defaultDownloadRow(ctx, defaultState, cancel = { store.delete(LlmModel.GEMMA4_E4B) }, retry = ::downloadDefault.takeIf { NativeLlm.obstacle() == null })
            ?.let { runningBox.addView(it, navRowParams(ctx)) }
        items.filter { it.state != DownloadItem.State.DONE }.forEach { runningBox.addView(downloadRow(ctx, it), navRowParams(ctx)) }
        if (runningBox.childCount == 0) {
            runningBox.addView(ctx.note(R.string.downloads_nothing))
            runningBox.addLink(host.linkTo(SettingsPage.MODELS))
        }
        finishedBox.removeAllViews()
        val done = items.filter { it.state == DownloadItem.State.DONE }.sortedByDescending { it.finishedAt }
        done.forEach { finishedBox.addView(finishedRow(ctx, it), navRowParams(ctx)) }
        if (done.isNotEmpty()) finishedBox.addView(ctx.button(R.string.downloads_clear_finished) { queue.clearFinished() })
        else finishedBox.addView(ctx.note(R.string.downloads_none_yet))
    }

    renderDownloads()
    renderPhone()
    val root = ctx.column {
        addView(ctx.note(R.string.downloads_intro))
        addView(ctx.section(R.string.downloads_section_running))
        addView(runningBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.section(R.string.downloads_section_finished))
        addView(finishedBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.section(R.string.models_on_phone))
        addView(phoneBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.section(R.string.downloads_section_settings))
        addView(downloadSettings(ctx), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    var seen = queue.version
    var seenDefault: ModelStore.State? = null
    // Finished downloads by the queue's counter, not the DONE items' count: the list keeps five.
    var seenFinished = queue.finished
    val poll = object : Runnable {
        override fun run() {
            val defaultState = store.state(LlmModel.GEMMA4_E4B)
            if (queue.version != seen || defaultState != seenDefault) {
                // The default's card follows its state (downloading, checking, ready), not its bytes.
                val defaultMoved = seenDefault?.let { it::class } != defaultState::class
                seen = queue.version
                seenDefault = defaultState
                renderDownloads()
                if (queue.finished != seenFinished || defaultMoved) {
                    seenFinished = queue.finished
                    renderPhone()
                }
            }
            root.postDelayed(this, POLL_MS)
        }
    }
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = poll.run()

        override fun onViewDetachedFromWindow(v: View) {
            root.removeCallbacks(poll)
            client.close()
        }
    })
    return PageContent(root, onStart = { renderPhone() })
}

private const val POLL_MS = 500L
