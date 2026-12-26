package com.github.dm17ryk.smartaikeyboard.ui

/**
 * Sizes each letter row of a large keys page on its own (#825), for a page whose one size stays clearly under a normal
 * key's letter, and of a normal page whose hints went to its faces' rims and still hold it small (#853: its places are
 * how far its letters go down under them). One row holds such a page: on the Russian page the first, with nine keys instead of eight and й, щ and
 * ц under their hints. Every row takes the place on its keys' faces its letters are largest at, by the page's own rule,
 * never one where they are smaller than in the page's place, with Shift off or on. In the row that holds the page, up
 * to [MAX_HOLDERS] letters, the same with Shift off and on, may be drawn smaller than the row, down to [HOLDER_SHARE] of
 * it. No row is larger than [ROW_CAP] times the smallest, so the rows still read as one font, and none larger than the
 * page is held to ([floorShare]).
 *
 * [own] is a label's own share of its size, Shift on or off, in the place and at the width it is put in now; [put]
 * puts a row's labels in their [i]th place, as narrow as they may be drawn. [places] is how many places the labels
 * have, [pagePlace] the one the page took and [pageShare] its one size there: no letter is drawn smaller. Where the
 * page is held to a normal key's size, [floorShare] is that size and [floorLeast] the least a lower place must reach
 * (DynamicKeyboardView's LARGE_FLOOR_LEAST of it).
 */
internal class LargeRows(
    private val cased: Boolean,
    private val own: (KeyLegend, Boolean) -> Float,
    private val put: (List<KeyLegend>, Int) -> Unit,
    private val places: Int,
    private val pagePlace: Int,
    private val pageShare: Share,
    private val floorShare: Float?,
    private val floorLeast: Float?,
) {
    /** A label's share of its size with Shift off ([rest]) and on ([shift]). */
    class Share(val rest: Float, val shift: Float) {
        val least: Float get() = minOf(rest, shift)
    }

    /**
     * Each label of [rows]' share with Shift off and on, every row in its place. A holding letter's is its own, the
     * others' their row's.
     */
    fun fit(rows: Collection<List<KeyLegend>>): Map<KeyLegend, Share> {
        val atRow = LinkedHashMap<List<KeyLegend>, Share>()
        for (row in rows) atRow[row] = place(row, holding = false).first
        val holding = atRow.minByOrNull { it.value.least }?.key ?: return emptyMap()
        val (held, holders) = place(holding, holding = true)
        atRow[holding] = held
        val cap = floorShare ?: Float.MAX_VALUE
        val restCap = minOf(atRow.values.minOf { it.rest } * ROW_CAP, cap)
        val shiftCap = minOf(atRow.values.minOf { it.shift } * ROW_CAP, cap)
        val shares = HashMap<KeyLegend, Share>()
        for ((row, share) in atRow) {
            val rest = minOf(share.rest, restCap)
            val shift = minOf(share.shift, shiftCap)
            for (legend in row) {
                shares[legend] = if (legend in holders) {
                    Share(minOf(rest, own(legend, false)), if (cased) minOf(shift, own(legend, true)) else minOf(rest, own(legend, false)))
                } else {
                    Share(rest, shift)
                }
            }
        }
        return shares
    }

    /** [row]'s share with [holders] let down to [HOLDER_SHARE] of it, as the labels are put now. */
    private fun share(row: List<KeyLegend>, holders: Set<KeyLegend>): Share {
        fun at(shifted: Boolean) = row.minOf { if (it in holders) own(it, shifted) / HOLDER_SHARE else own(it, shifted) }
        val rest = at(false)
        return Share(rest, if (cased) at(true) else rest)
    }

    /**
     * [row]'s share as the labels are put now, [holding]: with the letters that hold it most let smaller, up to
     * [MAX_HOLDERS] of them, as many as make it larger; and those letters.
     */
    private fun measure(row: List<KeyLegend>, holding: Boolean): Pair<Share, Set<KeyLegend>> {
        val plain = share(row, emptySet())
        // A row fitted to nothing has no letters to rank against it.
        if (!holding || plain.least <= 0f) return plain to emptySet()
        // The letters, the one that holds the row most first: with Shift off or on, against the row's share then.
        val ranked = row.filter { isLetter(it) }
            .sortedBy { minOf(own(it, false) / plain.rest, if (cased) own(it, true) / plain.shift else Float.MAX_VALUE) }
        var best = plain to emptySet<KeyLegend>()
        for (n in 1..minOf(MAX_HOLDERS, ranked.size - 1)) {
            val holders = ranked.take(n).toSet()
            val share = share(row, holders)
            if (share.least > best.first.least + SLACK) best = share to holders
        }
        val (share, holders) = best
        // Only the letters drawn smaller than the row hold it.
        return share to holders.filterTo(HashSet()) {
            own(it, false) < share.rest - SLACK || (cased && own(it, true) < share.shift - SLACK)
        }
    }

    /**
     * Puts [row]'s labels in the place they are largest at, by the page's own rule: where the page is held to a normal
     * key's size, the highest that reaches it, or the one they are largest at, a lower one only for letters clearly
     * larger or reaching [floorLeast]; else the largest, a lower one only for letters clearly larger. Never
     * a place where the row is smaller than in [pagePlace], with Shift off or on. Their share there, and its holders.
     */
    private fun place(row: List<KeyLegend>, holding: Boolean): Pair<Share, Set<KeyLegend>> {
        put(row, pagePlace)
        val today = measure(row, holding)
        var best = pagePlace
        var bestAt = today
        var bestLeast = -1f
        val floor = floorShare
        for (i in 0 until places) {
            put(row, i)
            val at = measure(row, holding)
            val share = at.first
            if (share.rest < today.first.rest - SLACK || share.shift < today.first.shift - SLACK) continue
            // No letter, a holding one either, smaller than the page's one size.
            if (row.any { own(it, false) < pageShare.rest - SLACK || (cased && own(it, true) < pageShare.shift - SLACK) }) continue
            val least = share.least
            if (floor != null && least >= floor - SLACK) {
                best = i
                bestAt = at
                break
            }
            val larger = least > bestLeast * (1f + PLACE_SLACK)
            val reaches = floorLeast != null && bestLeast < floorLeast - SLACK && least >= floorLeast - SLACK
            if (larger || reaches) {
                best = i
                bestAt = at
                bestLeast = least
            }
        }
        put(row, best)
        return bestAt
    }

    private fun isLetter(legend: KeyLegend): Boolean =
        legend.forms.firstOrNull()?.takeIf { it.isNotEmpty() }?.let { Character.isLetter(it.codePointAt(0)) } == true

    companion object {
        /**
         * A page gets rows of their own (#825) only when its one size, the less of Shift off and on, is under this share
         * of a normal key's letter: one that reaches about a normal key's keeps one size in all rows.
         */
        const val NEEDED_BELOW = 0.95f

        /** The largest row is no larger than this many times the smallest, so the rows read as one font. */
        const val ROW_CAP = 1.15f

        /** How small a holding letter may be drawn, as a share of its row's size. */
        const val HOLDER_SHARE = 0.88f

        /** How many letters of the row that holds the page may be drawn smaller than it. */
        const val MAX_HOLDERS = 3

        /**
         * How much larger, as a share of their size, a page's or a row's letters must be in a lower place to be put
         * there rather than a higher one (#768): a few hundredths of their size are hardly seen, letters sitting low
         * under their hints are.
         */
        const val PLACE_SLACK = 0.08f

        /** How much a share may differ by and still count as equal: a wider letter's rounding ([KeyLegend.squeeze]). */
        const val SLACK = 0.0001f
    }
}
