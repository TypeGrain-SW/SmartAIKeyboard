package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView

/**
 * How often each long-press option was picked on each key (#120), so that the one picked most can
 * come first, right over the key, where releasing without moving types it.
 *
 * Counted on the phone only, per page (the layout's name: "English", "Symbols") and key: the option
 * picked and how often, never the text around it. The table holds the [MAX_KEYS] keys picked on last;
 * a count past [MAX_COUNT] halves every count of its key. "Forget everything learned" clears it, like
 * the rest of what the keyboard learned (see DictionaryPage).
 *
 * The rule ([order]): an option moves first once it was picked at least [MIN_PICKS] times and more
 * often than every other option of the key; the rest keep the key's own order. A tie keeps the option
 * that comes first in the key's own order, so one accidental pick never moves anything.
 */
class LongPressPicks(private val store: Store) {

    /** Where the table is kept, as one text: SharedPreferences in the app, a field in tests. */
    interface Store {
        fun get(): String?
        /** Saves [value]; null removes the table. */
        fun put(value: String?)
    }

    /** [options] of [key] on [page], the one picked most first (see [order]). */
    fun order(page: String, key: String, options: List<String>): List<String> = order(options, counts(page, key))

    /** How often each option of [key] on [page] was picked. */
    fun counts(page: String, key: String): Map<String, Int> = parse(store.get())[id(page, key)].orEmpty()

    /** [option] was picked on [key] of [page]. */
    fun picked(page: String, key: String, option: String) {
        if (listOf(page, key, option).any { it.isEmpty() || it.any(::isSeparator) }) return
        val table = parse(store.get())
        val id = id(page, key)
        // Taken out and put back at the end: the end of the table is the key picked on last.
        val counts = table.remove(id) ?: LinkedHashMap()
        counts[option] = (counts[option] ?: 0) + 1
        if (counts.getValue(option) > MAX_COUNT) halve(counts)
        while (counts.size > MAX_OPTIONS) {
            val least = counts.entries.filter { it.key != option }.minByOrNull { it.value } ?: break
            counts.remove(least.key)
        }
        table[id] = counts
        while (table.size > MAX_KEYS) table.remove(table.keys.first())
        store.put(format(table))
    }

    /** Forgets every count. */
    fun clear() = store.put(null)

    companion object {
        /** The SharedPreferences file: learned data, excluded from backup and device transfer (BackupRulesTest). */
        const val FILE = "long_press_picks"
        private const val KEY_TABLE = "picks"

        /** How often an option must be picked before it moves first. */
        const val MIN_PICKS = 2
        /** The most keys the table keeps: the ones picked on last. */
        const val MAX_KEYS = 200
        /** The most options kept per key. */
        const val MAX_OPTIONS = 32
        /** A count past this halves every count of its key: the order stays, the numbers stay small. */
        const val MAX_COUNT = 1000

        private const val FIELD = '\t'
        private const val LINE = '\n'

        /**
         * [options] in the key's own order, except that the option picked most often moves first, when
         * it was picked at least [MIN_PICKS] times. A tie keeps the option that comes first in [options].
         * Returns [options] itself when nothing moves.
         */
        fun order(options: List<String>, counts: Map<String, Int>): List<String> {
            var best = -1
            var bestCount = MIN_PICKS - 1
            options.forEachIndexed { i, option ->
                val count = counts[option] ?: 0
                if (count > bestCount) {
                    best = i
                    bestCount = count
                }
            }
            if (best <= 0) return options
            return listOf(options[best]) + options.filterIndexed { i, _ -> i != best }
        }

        /** The picks kept in the app's SharedPreferences ([FILE]). */
        fun of(context: Context): LongPressPicks {
            val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            return LongPressPicks(object : Store {
                override fun get(): String? = prefs.getString(KEY_TABLE, null)
                override fun put(value: String?) {
                    if (value == null) prefs.edit().remove(KEY_TABLE).apply() else prefs.edit().putString(KEY_TABLE, value).apply()
                }
            })
        }

        private fun isSeparator(c: Char) = c == FIELD || c == LINE

        private fun id(page: String, key: String) = "$page$FIELD$key"

        private fun halve(counts: MutableMap<String, Int>) {
            val it = counts.entries.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                val half = entry.value / 2
                if (half > 0) entry.setValue(half) else it.remove()
            }
        }

        /**
         * One line per key, picked on last at the end: `page TAB key TAB option TAB count ...`. A line
         * or a pair that does not read is skipped.
         */
        private fun parse(text: String?): LinkedHashMap<String, LinkedHashMap<String, Int>> {
            val table = LinkedHashMap<String, LinkedHashMap<String, Int>>()
            text?.split(LINE)?.forEach { line ->
                val fields = line.split(FIELD)
                if (fields.size < 4 || fields[0].isEmpty() || fields[1].isEmpty()) return@forEach
                val counts = LinkedHashMap<String, Int>()
                for (i in 2 until fields.size - 1 step 2) {
                    val count = fields[i + 1].toIntOrNull()?.takeIf { it > 0 } ?: continue
                    if (fields[i].isNotEmpty()) counts[fields[i]] = count
                }
                if (counts.isNotEmpty()) table[id(fields[0], fields[1])] = counts
            }
            return table
        }

        private fun format(table: Map<String, Map<String, Int>>): String =
            table.entries.joinToString(LINE.toString()) { (id, counts) ->
                id + counts.entries.joinToString("") { (option, n) -> "$FIELD$option$FIELD$n" }
            }
    }
}

/**
 * The keyboard's long-press order (#120): by [picks] while [enabled] (the switch on the Typing page),
 * each pick counted only while [counting] (the field may learn: not in incognito, a private field, or
 * with learning off). Debug mode logs only that a key's options were put in another order.
 */
class PickedFirstOrder(
    private val picks: LongPressPicks,
    private val enabled: () -> Boolean,
    private val counting: () -> Boolean,
) : DynamicKeyboardView.LongPressOrder {

    override fun order(page: String, key: String, options: List<String>): List<String> {
        if (!enabled()) return options
        val ordered = picks.order(page, key, options)
        // Named as a string: SlipEventsTest finds every logged event by its literal name.
        if (ordered !== options) DebugLog.event("long_press_first")
        return ordered
    }

    override fun picked(page: String, key: String, option: String) {
        if (enabled() && counting()) picks.picked(page, key, option)
    }

    companion object {
        /** The debug event of a reorder, as [order] logs it: its name only, no field (DumpScrubber). */
        const val EVENT = "long_press_first"
    }
}
