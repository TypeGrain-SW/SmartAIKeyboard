package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogFilters
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogModel
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogQuery
import com.github.dm17ryk.smartaikeyboard.llm.catalog.FilterDimension
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelKind
import com.github.dm17ryk.smartaikeyboard.llm.catalog.SizeBand
import com.github.dm17ryk.smartaikeyboard.llm.catalog.Source
import com.google.android.material.chip.ChipGroup

/** One chip of a filter: its label, whether it is the choice now, and the filters it makes. */
internal data class FilterChoice(val label: String, val chosen: Boolean, val apply: (CatalogFilters) -> CatalogFilters)

/**
 * The Filters row (#327), as on Off Grid AI's Models page: the buttons Org, Type, Source, Size and
 * Quant (a button with a choice shows as chosen); the open one's chips in a row under it, the arrow
 * turned up; and Clear all while any filter is on. [onChange] redraws the page.
 */
internal fun filterPanel(ctx: Context, models: List<CatalogModel>, onChange: () -> Unit): View = ctx.column {
    val filters = CatalogUi.filters
    addView(chipRows(ctx).apply {
        FilterDimension.entries.forEach { d ->
            val open = CatalogUi.expanded == d
            addView(ctx.filterChip("${d.label(ctx)} ${if (open) "▴" else "▾"}", filters.isSet(d)) {
                CatalogUi.expanded = if (open) null else d
                onChange()
            }.apply { contentDescription = ctx.getString(if (filters.isSet(d)) R.string.filters_desc_on else R.string.filters_desc, d.label(ctx)) })
        }
    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    CatalogUi.expanded?.let { d ->
        addView(chipRows(ctx).apply {
            choices(ctx, d, filters, models).forEach { c ->
                addView(ctx.filterChip(c.label, c.chosen) {
                    CatalogUi.filters = c.apply(CatalogUi.filters)
                    CatalogUi.shown = CatalogUi.PAGE
                    onChange()
                })
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(4) })
    }
    if (filters.active) {
        addView(ctx.button(R.string.filters_clear_all) {
            CatalogUi.filters = CatalogFilters()
            CatalogUi.shown = CatalogUi.PAGE
            onChange()
        })
    }
}

/** Chips that wrap onto more rows; no extra gap between rows, as each chip's touch area already pads it. */
private fun chipRows(ctx: Context) = ChipGroup(ctx).apply { chipSpacingVertical = 0 }

/** The chips of [dimension]: "All" first, then the catalogue's own choices. */
internal fun choices(ctx: Context, dimension: FilterDimension, f: CatalogFilters, models: List<CatalogModel>): List<FilterChoice> = when (dimension) {
    FilterDimension.ORG ->
        listOf(FilterChoice(ctx.getString(R.string.filters_all), f.orgs.isEmpty()) { it.copy(orgs = emptySet()) }) +
            CatalogQuery.orgOptions(models).map { o -> FilterChoice(o.label, f.orgs.any { it.equals(o.maker, true) }) { it.toggleOrg(o.maker) } }
    FilterDimension.TYPE ->
        listOf(FilterChoice(ctx.getString(R.string.filters_all_types), f.type == null) { it.copy(type = null) }) +
            ModelKind.entries.map { k -> FilterChoice(k.label(ctx), f.type == k) { it.copy(type = k) } }
    FilterDimension.SOURCE ->
        listOf(FilterChoice(ctx.getString(R.string.filters_all), f.source == null) { it.copy(source = null) }) +
            Source.entries.map { s -> FilterChoice(s.label(ctx), f.source == s) { it.copy(source = s) } }
    FilterDimension.SIZE ->
        listOf(FilterChoice(ctx.getString(R.string.filters_all_sizes), f.size == null) { it.copy(size = null) }) +
            SizeBand.entries.map { b -> FilterChoice(b.label, f.size == b) { it.copy(size = b) } }
    FilterDimension.QUANT ->
        listOf(FilterChoice(ctx.getString(R.string.filters_all), f.quant == null) { it.copy(quant = null) }) +
            CatalogQuery.quantOptions(models).map { q -> FilterChoice(q, f.quant == q) { it.copy(quant = q) } }
}
