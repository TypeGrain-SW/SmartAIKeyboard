package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.text.BidiFormatter
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogEntry
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.ime.LanguageChoice
import com.github.dm17ryk.smartaikeyboard.translate.LanguageSearch
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// The language packs in Settings > Languages (#476): what can be downloaded or updated, and Remove on a
// language's page. All of it is hidden while the app has no catalogue to ask (LanguagePackWork.on).

/** Tells [listener] of this work while [view] is on the screen: with a job that went on, or null for anything else. */
internal fun LanguagePackWork.listenWhile(view: View, listener: (LanguagePackWork.Job?) -> Unit) {
    view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            this@listenWhile.listener = listener
        }

        override fun onViewDetachedFromWindow(v: View) {
            // The next page may have come first.
            if (this@listenWhile.listener === listener) this@listenWhile.listener = null
        }
    })
}

/** The updates and the languages to download, under the lists of [languagesPage]; [changed] draws that page again. */
internal class LanguageOffers(private val host: SettingsHost, private val work: LanguagePackWork, changed: () -> Unit) {
    private val ctx: Context = host.activity
    val root: LinearLayout = ctx.column()

    /** How many packs the last [render] showed. */
    var shown = 0
        private set

    /** The bar and the figures of each download on the page: they go on in place, so the page does not jump. */
    private val bars = HashMap<String, Pair<ProgressBar, TextView>>()

    init {
        work.listenWhile(root) { job ->
            if (job == null) changed() else bars[job.entry.id]?.let { (bar, figures) ->
                bar.progress = job.percent
                figures.text = figures(job)
            }
        }
    }

    /** How many languages can be downloaded that are not among [here]. */
    fun count(here: List<LanguageChoice>): Int = if (work.on) work.catalog.orEmpty().count { entry -> here.none { it.id == entry.id } } else 0

    fun render(here: List<LanguageChoice>, query: String) {
        root.removeAllViews()
        bars.clear()
        shown = 0
        if (!work.on) return
        val catalog = work.catalog
        if (catalog != null) {
            val byId = catalog.associateBy { it.id }
            val (known, new) = LanguageSearch.filter(query, catalog.map { it.id }) { id ->
                byId.getValue(id).let { listOf(it.name, it.englishName, ctx.languageLabel(id)) }
            }.map(byId::getValue).partition { entry -> here.any { it.id == entry.id } }
            // Version 0 is the copy that came with the app.
            section(R.string.language_packs_updates, known.filter { it.version > (work.installed(it.id)?.first ?: 0) }, R.string.language_packs_update)
            section(R.string.language_packs_more, new, R.string.packs_download)
            if (shown > 0 || query.isNotBlank()) return
            root.addView(ctx.section(R.string.language_packs_more))
            root.addView(ctx.note(R.string.language_packs_all_here))
            return
        }
        root.addView(ctx.section(R.string.language_packs_more))
        if (work.checking) {
            root.addView(ctx.statusLine(R.string.packs_reading))
            return
        }
        work.catalogProblem?.let { root.addProblem(host, it) }
        root.addView(ctx.note(R.string.language_packs_ask_note))
        root.addView(ctx.button(if (work.catalogProblem == null) R.string.language_packs_ask else R.string.downloads_retry) { work.check() })
    }

    private fun section(title: Int, entries: List<CatalogEntry>, action: Int) {
        if (entries.isEmpty()) return
        shown += entries.size
        root.addView(ctx.section(title))
        entries.forEach {
            root.addView(card(it, action), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
        }
    }

    private fun card(entry: CatalogEntry, action: Int): View = ctx.card {
        val label = ctx.languageLabel(entry.id)
        val size = ctx.packSize(entry.size)
        addView(ctx.cardTitle(entry.name))
        addView(ctx.note(if (label.equals(entry.name, ignoreCase = true)) size else "$label · $size"))
        val job = work.job(entry.id)
        when {
            entry.tooNew -> addView(ctx.note(R.string.language_packs_new_app))
            job != null -> {
                val bar = progressBar(ctx, job.percent, running = true)
                val figures = ctx.note(figures(job))
                bars[entry.id] = bar to figures
                addView(bar)
                addView(figures)
                if (!job.cancelled) addView(ctx.button(R.string.common_cancel) { work.cancel(entry.id) }.apply {
                    contentDescription = ctx.getString(R.string.language_packs_named, text, label)
                })
            }
            else -> {
                val problem = work.problem(entry.id)
                val missing = work.missing(entry.id)
                if (missing > 0) addView(ctx.note(ctx.noRoom(missing))) else problem?.let { addProblem(host, it) }
                addView(ctx.button(if (problem == null) action else R.string.downloads_retry) { work.download(entry) }.apply {
                    contentDescription = ctx.getString(R.string.language_packs_named, "$text, $size", label)
                    isEnabled = !work.removing(entry.id)
                })
            }
        }
    }

    private fun figures(job: LanguagePackWork.Job): String = when {
        job.cancelled -> ctx.getString(R.string.language_packs_cancelled)
        job.done == 0L -> ctx.getString(R.string.packs_downloading)
        else -> ctx.getString(R.string.downloads_figures, ctx.packSize(job.done), ctx.packSize(job.entry.size), job.percent)
    }
}

/** "640 KB", or "3 MB": packs are much smaller than models. Wrapped, so that "3 MB" stays so in a Hebrew line. */
private fun Context.packSize(bytes: Long): String = BidiFormatter.getInstance(resources.configuration.locales[0]).unicodeWrap(
    if (bytes >= MB) size(bytes) else getString(R.string.language_packs_kb, (bytes + KB - 1) / KB),
)

/** Why a download did not go; the wait for Wi-Fi leads to the mobile data switch (#1304). */
internal fun LinearLayout.addProblem(host: SettingsHost, @StringRes problem: Int) {
    addView(context.note(problem))
    if (problem == R.string.language_packs_wifi) addLink(host.linkTo(SettingsPage.DOWNLOADS, R.string.downloads_mobile_data))
}

/** The downloaded pack of the language [id] on its page: its size and Remove; nothing when it has none. */
internal fun LinearLayout.addPack(host: SettingsHost, work: LanguagePackWork, id: String, last: Boolean) {
    if (!work.on) return
    val (_, bytes) = work.installed(id) ?: return
    val ctx = context
    val bundled = id in KeyboardLanguage.BUNDLED_IDS
    addView(ctx.section(R.string.language_packs_downloaded))
    addView(ctx.note(ctx.getString(R.string.language_packs_takes, ctx.packSize(bytes))))
    val missing = work.missing(id)
    if (missing > 0) addView(ctx.note(ctx.noRoom(missing))) else work.problem(id)?.let { addProblem(host, it) }
    addView(ctx.button(R.string.language_packs_remove) {
        MaterialAlertDialogBuilder(ctx)
            .setTitle(ctx.getString(R.string.language_packs_remove_title, ctx.languageInText(id)))
            .setMessage(if (bundled) R.string.language_packs_remove_update else R.string.language_packs_remove_text)
            .setNegativeButton(R.string.common_cancel, null)
            .setPositiveButton(R.string.language_packs_remove) { _, _ -> work.remove(id) }
            .show()
    }.apply { isEnabled = (bundled || !last) && work.job(id) == null && !work.removing(id) })
}

/** The first-run card on the settings home (#476): it asks nothing of the network, and once closed or followed it stays away. */
internal object MoreLanguages {
    /** Kept with a closed card: never change it. */
    const val ID = "more_languages_476"

    fun wanted(ctx: Context, prefs: HomeCardPrefs): Boolean {
        if (!LanguagesUi.work(ctx).on || ID in prefs.closedNews) return false
        val here = LanguagesUi.languages(ctx).available().map { it.id.substringBefore('-') }
        val phone = ctx.resources.configuration.locales
        // As a tag: Locale.getLanguage still says "iw" for Hebrew on older versions of Android.
        return (0 until phone.size()).any { phone[it].toLanguageTag().substringBefore('-') !in here }
    }
}

private const val KB = 1024L
private const val MB = 1024L * 1024
