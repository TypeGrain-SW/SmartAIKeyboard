package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.ModelImport
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogModel
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelCatalog
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelFit
import com.github.dm17ryk.smartaikeyboard.llm.catalog.Pick

// The catalogue's parts on the Models page (#327): where the list stands, "For this phone", and the
// model cards.

/** How long ago [then] was, from [now]: "just now", "5 minutes ago", "2 hours ago", "3 days ago". */
internal fun ageText(ctx: Context, now: Long, then: Long): String {
    val minutes = ((now - then) / MINUTE_MS).coerceAtLeast(0)
    fun plural(@androidx.annotation.PluralsRes id: Int, n: Long) = ctx.resources.getQuantityString(id, n.toInt(), n.toInt())
    return when {
        minutes < 1 -> ctx.getString(R.string.catalog_age_now)
        minutes < MINUTES_PER_HOUR -> plural(R.plurals.catalog_age_minutes, minutes)
        minutes < MINUTES_PER_DAY -> plural(R.plurals.catalog_age_hours, minutes / MINUTES_PER_HOUR)
        else -> plural(R.plurals.catalog_age_days, minutes / MINUTES_PER_DAY)
    }
}

/** What the page says about the list: loading, how new it is, or why it is not new (offline). */
internal fun catalogStatus(ctx: Context, view: ModelCatalog.View?, loading: Boolean, now: Long): String {
    if (view == null || (view.empty && loading)) return ctx.getString(R.string.catalog_loading)
    val age = if (view.fetchedAt > 0) ageText(ctx, now, view.fetchedAt) else ""
    return when (view.problem) {
        ModelCatalog.Problem.OFFLINE ->
            if (view.empty) ctx.getString(R.string.catalog_offline_empty)
            else ctx.getString(R.string.catalog_offline_saved, age)
        ModelCatalog.Problem.UNREACHABLE ->
            if (view.empty) ctx.getString(R.string.catalog_unreachable_empty)
            else ctx.getString(R.string.catalog_unreachable_saved, age)
        null -> if (loading) ctx.getString(R.string.catalog_updating) else ctx.getString(R.string.catalog_updated, age)
    }
}

/** A catalogue model's card: name, source and tags, a line about it, its size and counts; greyed with the reason when it would not run. */
internal fun catalogCard(ctx: Context, model: CatalogModel, quant: String?, problem: String?, onOpen: () -> Unit): View = ctx.card(onOpen) {
    addView(ctx.cardTitle(model.name))
    addView(ctx.cardMarks(catalogMarks(ctx, model)))
    addView(ctx.dataLine(catalogDescription(ctx, model)))
    addView(ctx.dataLine(catalogFacts(ctx, model, quant)))
    if (problem != null) {
        addView(ctx.note(problem))
        alpha = GREYED
    }
    contentDescription = listOfNotNull(model.name, catalogMarks(ctx, model), problem).joinToString(". ")
}

/**
 * "For this phone": the picks with their size and a Download button, or "On this phone" for a pick
 * [installed] already (as a model's page marks its file); or why there are none.
 */
internal fun picksSection(
    ctx: Context, picks: List<Pick>, phone: ModelImport.Phone, empty: Boolean,
    installed: (Pick) -> Boolean = { false }, download: (Pick) -> Unit,
): View = ctx.column {
    addView(ctx.section(R.string.catalog_for_phone))
    addView(
        ctx.note(
            if (phone.totalRamBytes > 0) {
                ctx.getString(R.string.catalog_picks_note_memory, ModelStore.gb(phone.totalRamBytes), ModelStore.gb(phone.freeBytes))
            } else {
                ctx.getString(R.string.catalog_picks_note, ModelStore.gb(phone.freeBytes))
            },
        ),
    )
    if (picks.isEmpty()) {
        addView(ctx.note(if (empty) R.string.catalog_no_list else R.string.catalog_no_fit))
        return@column
    }
    picks.forEach { pick ->
        addView(ctx.card {
            addView(ctx.cardMarks(pick.tier.label))
            addView(ctx.cardTitle(pick.model.name))
            addView(ctx.dataLine(ctx.getString(
                R.string.catalog_pick_facts, ModelStore.size(pick.sizeBytes), pick.quant, parametersLabel(pick.model.parameters),
            )))
            if (installed(pick)) addView(ctx.cardMarks(ctx.getString(R.string.models_on_phone))) else addView(ctx.button(R.string.models_download) { download(pick) })
        }, navRowParams(ctx))
    }
}

/** The model cards, [CatalogUi.shown] of them, with Show more when there are more. */
internal fun modelCards(
    ctx: Context, models: List<CatalogModel>, phone: ModelImport.Phone, onOpen: (CatalogModel) -> Unit, onMore: () -> Unit,
): View = ctx.column {
    if (models.isEmpty()) {
        addView(ctx.note(R.string.catalog_no_match))
        return@column
    }
    models.take(CatalogUi.shown).forEach { model ->
        val quant = ModelFit.quantFor(model, CatalogUi.filters.quant)
        addView(catalogCard(ctx, model, quant, ModelFit.problem(model, quant, phone)) { onOpen(model) }, navRowParams(ctx))
    }
    if (models.size > CatalogUi.shown) {
        addView(ctx.button(ctx.getString(R.string.catalog_show_more, models.size - CatalogUi.shown)) { onMore() }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ))
    }
}

private const val GREYED = 0.5f
private const val MINUTE_MS = 60_000L
private const val MINUTES_PER_HOUR = 60L
private const val MINUTES_PER_DAY = 24L * 60
