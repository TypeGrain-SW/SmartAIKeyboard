package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.text.BidiFormatter
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.TouchPlace
import com.github.dm17ryk.smartaikeyboard.engine.TouchTable
import com.github.dm17ryk.smartaikeyboard.store.TypingCounts
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToLong

/**
 * "My typing" (#1179): the person's own numbers, made on the phone from [TypingCounts], also for people who send nothing.
 * It says what was counted and how far that can be trusted, and nothing of a key pressed too seldom
 * ([TouchTable.MIN_PRESSES]). Counting follows the learning switch of Dictionary & learning.
 */
fun myTypingPage(host: SettingsHost): PageContent {
    val page = MyTypingScreen(host)
    return PageContent(page.root, onStart = page::reload)
}

private class MyTypingScreen(private val host: SettingsHost) {
    private val ctx: Context = host.activity
    private val counts = TypingCounts.of(ctx)
    private val numbers = ctx.column()
    private var capitals = false
    private val delete = ctx.button(R.string.my_typing_delete) { confirmDelete() }.apply { isEnabled = false }

    /** The tables by language; null until they are read. */
    private var tables: Map<String, List<TouchTable>>? = null
    private var failed = false
    private var lang: String? = null
    private var place: TouchPlace? = null

    val root: View = ctx.column {
        addView(ctx.note(R.string.my_typing_intro))
        addView(numbers, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(delete)
        addView(ctx.note(R.string.my_typing_delete_note))
    }

    init {
        render()
        reload()
    }

    fun reload(): Unit = counts.read { all ->
        onPage(ctx) {
            failed = all == null
            tables = all ?: tables
            render()
        }
    }

    private fun render(): Unit = numbers.run {
        removeAllViews()
        capitals = StylePrefs.loadShown(ctx).uppercaseLegends
        if (!TypingPrefs(ctx).learnFromTyping) {
            addView(ctx.bodyText(ctx.getString(R.string.my_typing_learning_off)))
            addLink(host.linkTo(SettingsPage.DICTIONARY, R.string.dict_learn_switch))
        }
        val all = tables.orEmpty()
        delete.isEnabled = all.isNotEmpty() || failed
        if (all.isEmpty()) {
            val text = if (failed) R.string.my_typing_failed else if (tables == null) R.string.learned_loading else R.string.my_typing_empty
            addView(ctx.bodyText(ctx.getString(text)))
            return@run
        }
        val langs = all.entries.sortedByDescending { (_, t) -> t.sumOf { it.presses } }.map { it.key }
        val shown = lang?.takeIf { it in langs } ?: langs.first()
        if (langs.size > 1) addView(ctx.choiceRow(langs.map { languageName(ctx, it) }, langs.indexOf(shown)) { lang = langs[it]; render() })
        val places = all.getValue(shown).sortedByDescending { it.presses }
        val table = places.firstOrNull { it.place == place } ?: places.first()
        if (places.size > 1) {
            addView(ctx.choiceRow(places.map { placeName(it.place, places) }, places.indexOf(table)) { place = places[it].place; render() })
        }
        addTable(table)
    }

    /** "Upright" or "Sideways", with what else tells it from the other [places] of its language. */
    private fun placeName(p: TouchPlace, places: List<TouchTable>): String {
        val name = ctx.getString(if (p.sideways) R.string.typing_mode_sideways else R.string.typing_mode_upright)
        val like = places.filter { it.place.sideways == p.sideways }
        return if (like.size == 1) name else "$name ${like.indexOfFirst { it.place == p } + 1}"
    }

    private fun LinearLayout.addTable(t: TouchTable) {
        val share = t.hitShare()
        val speed = t.lettersPerMinute()
        if (share == null) addView(ctx.bodyText(ctx.getString(R.string.my_typing_empty)))
        if (share != null) {
            addView(ctx.section(R.string.my_typing_words_section))
            addView(ctx.bodyText(ctx.getString(R.string.my_typing_words, number(t.putRight), number(t.words))))
            addView(ctx.section(R.string.my_typing_hits_section))
            addView(ctx.bodyText(ctx.getString(R.string.my_typing_hits, percent(share))))
            addView(ctx.note(R.string.my_typing_hits_note))
            addKeys(t)
        }
        if (speed != null) {
            addView(ctx.section(R.string.my_typing_speed_section))
            val (from, to) = speed
            addView(ctx.bodyText(if (to == null) ctx.getString(R.string.my_typing_speed_over, number(from.toDouble())) else ctx.getString(R.string.my_typing_speed, number(from.toDouble()), number(to.toDouble()))))
            addView(ctx.note(R.string.my_typing_speed_note))
        }
        addView(ctx.note(ctx.getString(R.string.my_typing_since, day(t.since))))
    }

    private fun LinearLayout.addKeys(t: TouchTable) {
        val known = t.misses()
        val worst = known.filter { it.missed >= LEAST_MISSES }.sortedByDescending { it.share }.take(MOST_KEYS)
        addView(ctx.section(R.string.my_typing_keys_section))
        val lines = worst.map { line(t, it) }
        val byKey = known.associateBy { it.key }
        val marks = t.place.rows.map { row -> row.map { ch ->
            val miss = byKey[ch]
            LayoutPreview.Mark(
                strength = if (miss in worst) (miss!!.share / FULL_SHARE).coerceIn(0.1, 1.0).toFloat() else 0f,
                towards = miss?.takeIf { it in worst }?.by?.firstOrNull()?.let { t.direction(ch, it.first) },
                pale = miss == null,
            )
        } }
        val said = if (lines.isEmpty()) ctx.getString(R.string.my_typing_keys_none) else lines.joinToString(". ")
        addView(
            LayoutPreview(ctx).apply { showMarks(t.place.rows.map { row -> row.map { label(t.place, it) } }, marks, ctx.getString(R.string.my_typing_map_desc, said)) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT),
        )
        addView(ctx.note(R.string.my_typing_map_note))
        if (lines.isEmpty()) addView(ctx.bodyText(said)) else lines.forEach { addView(ctx.bodyText(it)) }
    }

    /** The letter [ch] as the keyboard draws it without Shift: small, or a capital by the setting of the keys' look where the layout has capitals. */
    private fun label(place: TouchPlace, ch: Char): String =
        if (capitals && place.cased) Casing.of(place.lang).upper(ch.toString()) else ch.toString()

    /** "а: missed 12 of 340, most often onto п (to the right)". */
    private fun line(t: TouchTable, miss: TouchTable.Miss): String {
        val bidi = BidiFormatter.getInstance()
        fun key(ch: Char) = bidi.unicodeWrap(label(t.place, ch))
        val onto = miss.by.first().first
        val way = when (t.direction(miss.key, onto)) {
            TouchTable.Direction.LEFT -> R.string.my_typing_left
            TouchTable.Direction.RIGHT -> R.string.my_typing_right
            TouchTable.Direction.UP -> R.string.my_typing_up
            else -> R.string.my_typing_down
        }
        return ctx.getString(R.string.my_typing_key, key(miss.key), number(miss.missed), number(miss.of), key(onto), ctx.getString(way))
    }

    private val locale: Locale get() = ctx.resources.configuration.locales[0]

    private fun number(v: Double): String = NumberFormat.getIntegerInstance(locale).format(v.roundToLong())

    private fun percent(v: Double): String = NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 1 }.format(v)

    private fun day(epochDay: Long): String =
        DateFormat.getDateInstance(DateFormat.LONG, locale).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(epochDay * 86_400_000L))

    private fun confirmDelete() {
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.my_typing_delete_title)
            .setMessage(R.string.my_typing_delete_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.my_typing_delete_yes) { _, _ ->
                counts.forget { all ->
                    onPage(ctx) {
                        if (!all) Toast.makeText(ctx.applicationContext, R.string.my_typing_delete_failed, Toast.LENGTH_LONG).show()
                        tables = null
                        reload()
                    }
                }
            }
            .show()
    }

    private companion object {
        const val MOST_KEYS = 5
        /** One or two misses may be chance. */
        const val LEAST_MISSES = 3.0
        /** A key missed this often is filled the strongest. */
        const val FULL_SHARE = 0.12
    }
}