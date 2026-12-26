package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogFilters
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogModel
import com.github.dm17ryk.smartaikeyboard.llm.catalog.FilterDimension
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelFit
import com.github.dm17ryk.smartaikeyboard.llm.catalog.SortBy
import com.google.android.material.chip.Chip

// Views and wording shared by the catalogue pages (#327): Models, a model's page and Downloads.

/**
 * What the Models page shows, kept for the process: a page rebuilt (a rotation, back from a model's
 * page) keeps the search, the filters and the sort.
 */
object CatalogUi {
    var query = ""
    var filters = CatalogFilters()
    var sort = SortBy.DOWNLOADS
    /** The Filters row is shown. */
    var filtersOpen = false
    /** The filter button whose chips are open under the row. */
    var expanded: FilterDimension? = null
    /** How many catalogue models the list shows; Show more adds a page. */
    var shown = PAGE
    /** The model whose page is open ([SettingsPage.MODEL]). */
    var openRepo: String? = null

    const val PAGE = 25
    private const val KEY_OPEN_REPO = "catalog_open_repo"

    /** Keeps the open model's repository in the screen's saved state: the process may be stopped. */
    fun save(out: Bundle) {
        openRepo?.let { out.putString(KEY_OPEN_REPO, it) }
    }

    /**
     * After the screen was restored, perhaps in a new process: the open model comes back from [saved].
     * The page to show is [page], or Models for a model's page whose model cannot be named.
     */
    fun restore(saved: Bundle?, page: SettingsPage?): SettingsPage? {
        if (openRepo.isNullOrEmpty()) openRepo = saved?.getString(KEY_OPEN_REPO)
        return if (page == SettingsPage.MODEL && openRepo.isNullOrEmpty()) SettingsPage.MODELS else page
    }

    fun reset() {
        query = ""
        filters = CatalogFilters()
        sort = SortBy.DOWNLOADS
        filtersOpen = false
        expanded = null
        shown = PAGE
        openRepo = null
    }
}

/** "1.5B", "360M" parameters; empty when not known. */
internal fun parametersLabel(parameters: Long): String = when {
    parameters >= BILLION -> "%.1fB".format(parameters / BILLION.toDouble()).replace(".0B", "B")
    parameters >= MILLION -> "%dM".format(parameters / MILLION)
    else -> ""
}

/** "1.2M", "34K", "980": a count in a few characters. */
internal fun countLabel(n: Long): String = when {
    n >= MILLION -> "%.1fM".format(n / MILLION.toDouble()).replace(".0M", "M")
    n >= THOUSAND -> "%dK".format(n / THOUSAND)
    else -> n.toString()
}

/**
 * [parts] in one line with " · " between them. Right to left (Hebrew), each part is a unit of its own
 * (#775): a Latin name ("Q4_K_M", "Qwen") stays in its own place, not beside the next part.
 */
internal fun Context.dotted(parts: List<String>): String =
    if (rightToLeft) parts.joinToString(" · ") { "\u2068$it\u2069" }
    else parts.joinToString(" · ")

/** A number or size inside a phrase: right to left (Hebrew), it reads left to right ("2.3 GB", not "GB 2.3"). */
private fun Context.number(value: String): String = if (rightToLeft) "\u2066$value\u2069" else value

private val Context.rightToLeft: Boolean get() = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL

/** "Qwen · 1.5B parameters · qwen2 · 32K context": a catalogue model in a line. */
internal fun catalogDescription(ctx: Context, model: CatalogModel): String = buildList {
    add(model.makerLabel)
    parametersLabel(model.parameters).takeIf { it.isNotEmpty() }?.let { add(ctx.getString(R.string.catalog_parameters, ctx.number(it))) }
    if (model.architecture.isNotEmpty()) add(model.architecture)
    if (model.contextLength > 0) add(ctx.getString(R.string.catalog_context, ctx.number(countLabel(model.contextLength))))
}.let { ctx.dotted(it) }

/** "about 1.1 GB · Q4_K_M · 1.2M downloads · 340 likes". */
internal fun catalogFacts(ctx: Context, model: CatalogModel, quant: String?): String = buildList {
    ModelFit.estimate(model, quant).takeIf { it > 0 }?.let { add(ctx.getString(R.string.catalog_about_size, ctx.number(ctx.size(it)))) }
    quant?.let { add(quantLabel(ctx, it)) }
    add(ctx.getString(R.string.catalog_downloads, ctx.number(countLabel(model.downloads))))
    add(ctx.getString(R.string.catalog_likes, ctx.number(countLabel(model.likes))))
}.let { ctx.dotted(it) }

/** "LM Studio · vision · tools", with "Gated" for a model behind its maker's terms. */
internal fun catalogMarks(ctx: Context, model: CatalogModel): String =
    (listOf(model.source.label(ctx)) + model.tags.map { tagLabel(ctx, it) } + listOfNotNull(ctx.getString(R.string.catalog_needs_token).takeIf { model.gated })).let { ctx.dotted(it) }

/**
 * A line of data (sizes, quantisations, file and repository names) in its own order also on a
 * right-to-left screen: "1.1 GB" must not become "GB … 1.1". It still starts at the screen's start side.
 */
internal fun Context.dataLine(text: String): TextView = note(text).apply {
    textDirection = View.TEXT_DIRECTION_LTR
    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
}

/** A model card's frame: an outline, padding, and [onClick] when it opens something. */
internal fun Context.card(onClick: (() -> Unit)? = null, build: android.widget.LinearLayout.() -> Unit) = column {
    setPadding(dp(14), dp(12), dp(14), dp(8))
    background = outline()
    if (onClick != null) {
        foreground = TypedValue().let {
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
            context.getDrawable(it.resourceId)
        }
        setOnClickListener { onClick() }
    }
    build()
}

/** A card's title. */
internal fun Context.cardTitle(text: String) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
}

/** A card's marks ("Default · In use"). */
internal fun Context.cardMarks(text: String) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
}

/**
 * A chip of the Filters row: [checked] shows it chosen, outlined in the accent colour, as Off Grid
 * AI marks a chosen filter.
 */
internal fun Context.filterChip(text: String, checked: Boolean, onClick: () -> Unit) = Chip(this).apply {
    this.text = text
    isCheckable = true
    isChecked = checked
    isCheckedIconVisible = false
    chipStrokeWidth = dp(if (checked) 2 else 1).toFloat()
    chipStrokeColor = ColorStateList.valueOf(if (checked) accent() else OUTLINE)
    setOnClickListener {
        isChecked = checked // the page redraws the row from the choice
        onClick()
    }
}

/** The theme's accent colour. */
internal fun Context.accent(): Int = TypedValue().let {
    theme.resolveAttribute(androidx.appcompat.R.attr.colorPrimary, it, true)
    it.data
}

/**
 * A header button (#327): a glyph, with a small count at its top end when [badge] is above 0 (the
 * downloads running). [description] is what a screen reader says.
 */
internal fun Context.headerAction(glyph: String, description: String, badge: Int = 0, onClick: () -> Unit): View = FrameLayout(this).apply {
    contentDescription = description
    val ripple = TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }
    setBackgroundResource(ripple.resourceId)
    setOnClickListener { onClick() }
    addView(TextView(context).apply {
        text = glyph
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, FrameLayout.LayoutParams(dp(HEADER_BUTTON_DP), dp(HEADER_BUTTON_DP), Gravity.CENTER))
    addView(TextView(context).apply {
        tag = BADGE_TAG
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        textDirection = View.TEXT_DIRECTION_LTR
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accent())
        }
    }, FrameLayout.LayoutParams(dp(BADGE_DP), dp(BADGE_DP), Gravity.TOP or Gravity.END))
    setBadge(badge, description)
}

/** Shows [count] on a [headerAction]'s badge (hidden at 0), and says it with [description]. */
internal fun View.setBadge(count: Int, description: String) {
    val badge = findViewWithTag<TextView>(BADGE_TAG) ?: return
    badge.text = count.toString()
    badge.visibility = if (count > 0) View.VISIBLE else View.GONE
    contentDescription = if (count > 0) context.getString(R.string.catalog_badge_running, description, count) else description
}

private const val BADGE_TAG = "badge"
private const val HEADER_BUTTON_DP = 44
private const val BADGE_DP = 18
private const val THOUSAND = 1_000L
private const val MILLION = 1_000_000L
private const val BILLION = 1_000_000_000L
