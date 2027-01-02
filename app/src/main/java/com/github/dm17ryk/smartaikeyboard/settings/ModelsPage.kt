package com.github.dm17ryk.smartaikeyboard.settings

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.llm.LlmModel
import com.github.dm17ryk.smartaikeyboard.llm.ModelCheck
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelImporter
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogQuery
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogStore
import com.github.dm17ryk.smartaikeyboard.llm.catalog.PhonePicks
import com.github.dm17ryk.smartaikeyboard.llm.catalog.SortBy
import com.github.dm17ryk.smartaikeyboard.llm.download.ModelDownloads
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// "Models" (#327): the catalogue from Hugging Face (search, sort, filters, For this phone), the default
// and the user's own models, which one the panel runs, and Add your own. Refresh and Downloads are in
// the header.

fun modelsPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val registry = ModelRegistry(ctx)
    // Lets the model process drop the old model at once (its memory, a deleted file); closed with the page.
    val client = LlmClient(ctx)
    val notice = ctx.note("")
    val status = ctx.note("")
    val controls = ctx.column()
    val filterBox = ctx.column()
    val defaultBox = ctx.column()
    val picksBox = ctx.column()
    val yoursBox = ctx.column()
    val listBox = ctx.column()
    val importState = ctx.note("")
    val progress = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply { max = PROGRESS_MAX }
    val cancel = ctx.button(R.string.common_cancel) { ModelImporter.cancel() }
    var shownImport: ModelImporter.State? = null
    val refresh = ctx.headerAction("⟳", ctx.getString(R.string.models_refresh_desc)) { CatalogStore.load(ctx, force = true) }
    val downloads = ctx.headerAction("⬇", ctx.getString(R.string.page_downloads)) { host.open(SettingsPage.DOWNLOADS) }

    fun downloadDefault() {
        host.askForNotifications()
        val state = ModelStore(ctx).download(LlmModel.GEMMA4_E4B)
        if (state is ModelStore.State.Failed) Toast.makeText(ctx, state.problem.text(ctx), Toast.LENGTH_LONG).show() else host.open(SettingsPage.DOWNLOADS)
    }

    lateinit var renderCatalog: () -> Unit

    fun renderInstalled() {
        val saved = registry.notice
        notice.text = saved?.text(ctx).orEmpty()
        notice.visibility = if (saved == null) View.GONE else View.VISIBLE
        val active = registry.active()
        val onChange = { client.unload(); host.reload() }
        defaultBox.removeAllViews()
        defaultBox.addView(installedCard(ctx, registry, ModelEntry.DEFAULT, active.builtIn, onChange, ::downloadDefault, downloads = host.linkTo(SettingsPage.DOWNLOADS)), navRowParams(ctx))
        yoursBox.removeAllViews()
        registry.users().forEach { entry ->
            yoursBox.addView(installedCard(ctx, registry, entry, entry.id == active.id, onChange, ::downloadDefault), navRowParams(ctx))
        }
        if (registry.users().isEmpty()) yoursBox.addView(ctx.note(R.string.models_none_yet))
        // "For this phone" marks the picks on the phone: a model listed or deleted changes them.
        renderCatalog()
    }
    fun renderControls() {
        controls.removeAllViews()
        val filtersLit = CatalogUi.filters.active
        val sort = ctx.outlinedButton(ctx.getString(R.string.models_sort, CatalogUi.sort.label(ctx))) { pickSort(host) { renderCatalog() } }
        val filters = (if (filtersLit) ctx.button(R.string.models_filters) {} else ctx.outlinedButton(R.string.models_filters) {}).apply {
            setOnClickListener {
                CatalogUi.filtersOpen = !CatalogUi.filtersOpen
                if (!CatalogUi.filtersOpen) CatalogUi.expanded = null
                renderCatalog()
            }
            contentDescription = ctx.getString(if (filtersLit) R.string.models_filters_on else R.string.models_filters)
        }
        // Top-aligned: a long sort name may take two lines, and baselines would push the buttons apart.
        controls.addView(ctx.row(sort, filters).apply { isBaselineAligned = false })
    }

    renderCatalog = {
        renderControls()
        val view = CatalogStore.view
        status.text = catalogStatus(ctx, view, CatalogStore.loading, CatalogStore.clock())
        val all = view?.models.orEmpty()
        filterBox.removeAllViews()
        if (CatalogUi.filtersOpen) filterBox.addView(filterPanel(ctx, all) { renderCatalog() })
        val shown = CatalogQuery.apply(all, CatalogUi.query, CatalogUi.filters, CatalogUi.sort)
        val phone = ModelImporter.phone(ctx)
        picksBox.removeAllViews()
        val picks = PhonePicks.picks(shown, phone, CatalogUi.filters.quant)
        // Picks are offers to download (#1126).
        if (NativeLlm.obstacle() == null) {
            picksBox.addView(picksSection(ctx, picks, phone, all.isEmpty(), installed = { onPhone(registry, it) }) { pick ->
                downloadQuant(host, pick.model, pick.quant)
            })
        }
        listBox.removeAllViews()
        if (all.isNotEmpty()) listBox.addView(modelCards(ctx, shown, phone, onOpen = { model ->
            CatalogUi.openRepo = model.repo
            host.open(SettingsPage.MODEL)
        }) {
            CatalogUi.shown += CatalogUi.PAGE
            renderCatalog()
        })
    }

    fun showImport() {
        val state = ModelImporter.state
        if (state == shownImport) return
        shownImport = state
        importState.visibility = if (state == ModelImporter.State.Idle) View.GONE else View.VISIBLE
        progress.visibility = View.GONE
        cancel.visibility = if (state is ModelImporter.State.Copying) View.VISIBLE else View.GONE
        when (state) {
            ModelImporter.State.Idle -> Unit
            is ModelImporter.State.Copying -> {
                importState.text = if (state.total > 0) {
                    ctx.getString(R.string.models_copying_of, isolated(state.name), ctx.size(state.done), ctx.size(state.total))
                } else {
                    ctx.getString(R.string.models_copying, isolated(state.name), ctx.size(state.done))
                }
                if (state.total > 0) {
                    progress.visibility = View.VISIBLE
                    progress.progress = (state.done * PROGRESS_MAX / state.total).toInt()
                }
            }
            is ModelImporter.State.Ended -> {
                importState.text = state.text(ctx)
                if (state.added != null) renderInstalled()
            }
        }
    }

    val search = EditText(ctx).typedText().apply {
        hint = ctx.getString(R.string.models_search_hint)
        setSingleLine()
        setText(CatalogUi.query)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (s.toString() == CatalogUi.query) return
                CatalogUi.query = s.toString()
                CatalogUi.shown = CatalogUi.PAGE
                renderCatalog()
            }
        })
    }

    CatalogStore.load(ctx)
    ModelDownloads.goOnIfHeld(ctx) // back after Android's time limit stopped the downloads
    renderInstalled() // the catalogue too
    showImport()
    val root = ctx.column {
        addView(ctx.note(ctx.getString(R.string.models_intro, ModelEntry.DEFAULT.name)))
        addView(notice)
        cannotRunText(ctx)?.let { addView(ctx.note(it)) }
        addView(status)
        addView(search, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(controls, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(filterBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.section(R.string.models_mark_default))
        addView(defaultBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(picksBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.section(R.string.models_your_models))
        addView(yoursBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.outlinedButton(R.string.models_add_own) { addYourOwn(host) })
        addView(importState)
        addView(progress, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(cancel)
        addView(ctx.button(R.string.models_reset) {
            registry.resetToDefault()
            client.unload()
            renderInstalled()
        })
        addView(ctx.section(R.string.models_more))
        addView(listBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.note(R.string.models_footer))
    }

    var seenCatalog = -1
    var seenDownloads = -1
    var seenDefault: kotlin.reflect.KClass<out ModelStore.State>? = null
    val poll = object : Runnable {
        override fun run() {
            showImport()
            if (CatalogStore.version != seenCatalog) {
                seenCatalog = CatalogStore.version
                renderCatalog()
            }
            // A finished download is a new model on the phone; progress alone redraws nothing here. Not
            // the DONE items' count: the list keeps five, so a sixth replaces one and the count stays.
            val finished = ModelDownloads.queue(ctx).finished
            // The default's card follows its own download: downloading, checking, ready (not each byte).
            val store = ModelStore(ctx)
            val state = store.state(LlmModel.GEMMA4_E4B)
            val defaultState = state::class
            // A download that finished while this page shows is checked from here too, as on Downloads.
            ModelCheck.whenChecking(store, state, LlmModel.GEMMA4_E4B) { ok ->
                ctx.runOnUiThread {
                    if (!ok) Toast.makeText(ctx, ctx.getString(R.string.models_damaged_default), Toast.LENGTH_LONG).show()
                    renderInstalled()
                }
            }
            if (finished != seenDownloads || defaultState != seenDefault) {
                seenDownloads = finished
                seenDefault = defaultState
                renderInstalled()
            }
            downloads.setBadge(runningDownloads(ctx), ctx.getString(R.string.page_downloads))
            root.postDelayed(this, POLL_MS)
        }
    }
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = poll.run()

        override fun onViewDetachedFromWindow(v: View) {
            root.removeCallbacks(poll)
            ModelImporter.dismiss()
            client.close()
        }
    })
    return PageContent(root, onStart = { renderInstalled() }, actions = listOf(refresh, downloads))
}

/** Downloads running, waiting or being checked, the default's own download included: the Downloads badge. */
internal fun runningDownloads(ctx: android.content.Context): Int {
    val state = ModelStore(ctx).state(LlmModel.GEMMA4_E4B)
    val default = if (state is ModelStore.State.Downloading || state == ModelStore.State.Checking) 1 else 0
    return ModelDownloads.queue(ctx).activeCount() + default
}

/** An outlined button: a choice that is not on. */
internal fun android.content.Context.outlinedButton(text: String, onClick: () -> Unit) =
    MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        this.text = text
        isAllCaps = false
        setOnClickListener { onClick() }
    }

/** An outlined button with its text from the app's strings (#604). */
internal fun android.content.Context.outlinedButton(@StringRes text: Int, onClick: () -> Unit) =
    outlinedButton(getString(text), onClick)

private fun pickSort(host: SettingsHost, onPick: () -> Unit) {
    val sorts = SortBy.entries
    MaterialAlertDialogBuilder(host.activity)
        .setTitle(R.string.models_sort_by)
        .setSingleChoiceItems(sorts.map { it.label(host.activity) }.toTypedArray(), sorts.indexOf(CatalogUi.sort)) { dialog, which ->
            CatalogUi.sort = sorts[which]
            CatalogUi.shown = CatalogUi.PAGE
            dialog.dismiss()
            onPick()
        }
        .show()
}

private const val POLL_MS = 500L
private const val PROGRESS_MAX = 1000
