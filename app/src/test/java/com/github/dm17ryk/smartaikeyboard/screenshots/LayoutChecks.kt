package com.github.dm17ryk.smartaikeyboard.screenshots

import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.ui.GapFrame
import com.github.dm17ryk.smartaikeyboard.ui.OneHandedStrip
import com.github.dm17ryk.smartaikeyboard.ui.ToolsGrid
import com.github.dm17ryk.smartaikeyboard.ui.ToolsGridView
import kotlin.math.abs

/**
 * Checks of the layout besides the pictures (#261): a view cut off by its parent, a label wider or
 * taller than its view, a key too small to hit, a page whose end cannot be scrolled to, one-handed
 * mode's side buttons far from the keys (#268). Each returns
 * the problems found, in words; the tests fail on any.
 */
object LayoutChecks {
    /** A key's touch area (the key and its share of the gaps) is at least this tall: 48dp rows at the smallest key height. */
    const val MIN_KEY_HEIGHT_DP = 40

    /**
     * A letter key's touch area is at least this wide. Ten letters share the row, so this holds on a
     * phone held upright (about 40dp) and in one-handed mode (80% of it).
     */
    const val MIN_LETTER_WIDTH_DP = 30

    /** The code's own floor for a fixed-width bottom-row key (DynamicKeyboardView.MIN_BOTTOM_KEY_DP). */
    const val MIN_BOTTOM_KEY_DP = 16

    /**
     * A letter key's touch area is at most this many times as wide as it is tall (#264): the shape an
     * upright screen gives its keys. A phone held upright is at about 0.75; the widest upright screen, a
     * 10-inch tablet (800dp), at 1.46 in a row of ten letters and 1.62 in the row of nine. Turned
     * sideways, a large tablet stretched them to 2.6 and a phone to 2.3 before the keyboard kept them
     * this narrow.
     */
    const val MAX_LETTER_ASPECT = 1.7f

    /**
     * The same for a tablet turned sideways (#1124) and only for it. The owner's principle: a key stands at the
     * same share of the width however the tablet is held, where a phone has it, and sideways the keys take 85%
     * of the window while the keyboard keeps to half of its height. The widest are the keys of a row of nine
     * (English "asdf", Shift to Delete); this is what they need and no more. One-handed mode there, phones and
     * tablets held upright keep [MAX_LETTER_ASPECT].
     */
    const val MAX_TABLET_SIDEWAYS_ASPECT = 2.25f

    /** Rounding: a view may stick out of its parent by this many px. */
    private const val SLACK_PX = 1

    /**
     * The keys of a page in [container]: each row inside the container, each key inside its row, each
     * label inside its key, and every key at least the minimum size.
     */
    fun keys(container: LinearLayout, density: Float, maxAspect: Float = MAX_LETTER_ASPECT): List<String> {
        val problems = mutableListOf<String>()
        val rows = (0 until container.childCount).map { container.getChildAt(it) }
        problems += outside(container, rows)
        // The rows of keys: not the empty room below them that kept keys leave in a taller keyboard (#25).
        val keyRows = rows.filterIsInstance<ViewGroup>()
        rows.forEachIndexed { r, row ->
            if (row !is ViewGroup) return@forEachIndexed
            val keys = (0 until row.childCount).map { row.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
            problems += outside(row, keys).map { "row $r: $it" }
            val bottomRow = row === keyRows.last() && keyRows.size > 1
            keys.forEach { key ->
                val name = "row $r, ${describe(key)}"
                val minWidth = if (bottomRow) MIN_BOTTOM_KEY_DP else MIN_LETTER_WIDTH_DP
                if (key.height < MIN_KEY_HEIGHT_DP * density - SLACK_PX) {
                    problems += "$name: ${dp(key.height, density)}dp tall, less than $MIN_KEY_HEIGHT_DP"
                }
                if (key.width < minWidth * density - SLACK_PX) {
                    problems += "$name: ${dp(key.width, density)}dp wide, less than $minWidth"
                }
                if (!bottomRow && isLetter(key) && key.width > maxAspect * key.height + SLACK_PX) {
                    problems += "$name: ${dp(key.width, density)}x${dp(key.height, density)}dp, more than " +
                        "$maxAspect times as wide as tall"
                }
                if (key is GapFrame && key.childCount > 0) problems += outside(key, listOf(key.getChildAt(0))).map { "$name: $it" }
                problems += clipped(key).map { "row $r: $it" }
                problems += texts(key).map { "row $r: $it" }
            }
        }
        return problems
    }

    /** The most a letter key of the page in [container] is as wide as tall, as [keys] measures it. */
    fun widestLetter(container: LinearLayout): Float = (0 until container.childCount)
        .mapNotNull { container.getChildAt(it) as? ViewGroup }
        .dropLast(1) // the bottom row, as in [keys]
        .flatMap { row -> (0 until row.childCount).map { row.getChildAt(it) } }
        .filter { it.height > 0 && isLetter(it) }
        .maxOfOrNull { it.width.toFloat() / it.height } ?: 0f

    /** A key that types one letter, digit or sign: its label is one character (Shift, Delete and "{&=" are not). */
    private fun isLetter(key: View): Boolean = descendants(key)
        .filterIsInstance<TextView>()
        .any { tv -> tv.visibility == View.VISIBLE && tv.text.toString().let { it.isNotEmpty() && it.codePointCount(0, it.length) == 1 } }

    /**
     * Every key under [root] whose label shares the key with a hint or an icon in its corner (#266): the
     * label's letters and the hint's do not overlap, as drawn (the views' translations included). Call
     * once the keys are drawn: the labels move onto the keycaps' faces then.
     */
    fun cornerHints(root: View): List<String> = descendants(root)
        .filterIsInstance<FrameLayout>()
        .filter { it.isShown && it.width > 0 }
        .mapNotNull { key ->
            val parts = (0 until key.childCount).map { key.getChildAt(it) }
                .filter { it.visibility == View.VISIBLE && (it is TextView || it is ImageView) }
            val label = parts.filterIsInstance<TextView>().firstOrNull { it.width == key.width && !it.text.isNullOrEmpty() }
            val corner = parts.firstOrNull { it !== label && it.width < key.width }
            if (label == null || corner == null) return@mapNotNull null
            val letters = letters(label)
            val hint = (corner as? TextView)?.let(::letters)
                ?: RectF(corner.x, corner.y, corner.x + corner.width, corner.y + corner.height)
            val across = minOf(letters.right, hint.right) - maxOf(letters.left, hint.left)
            val down = minOf(letters.bottom, hint.bottom) - maxOf(letters.top, hint.top)
            if (across > SLACK_PX && down > SLACK_PX) {
                "${describe(label)} runs into ${describe(corner)} in its corner: letters at ${letters.toShortString()}, " +
                    "the corner's at ${hint.toShortString()}"
            } else null
        }
        .toList()

    /** Where the letters of [tv]'s one line are drawn in its parent, from their bounds on the baseline. */
    private fun letters(tv: TextView): RectF {
        val text = tv.text.toString()
        val bounds = Rect()
        tv.paint.getTextBounds(text, 0, text.length, bounds)
        val x = tv.x + tv.totalPaddingLeft + (tv.layout?.getLineLeft(0) ?: 0f)
        val baseline = tv.y + tv.baseline
        return RectF(x + bounds.left, baseline + bounds.top, x + bounds.right, baseline + bounds.bottom)
    }

    /**
     * One-handed mode's side buttons (#268) in the keyboard's [row] (its root, the keys' body and the
     * side strip side by side): both inside the row, apart, and every button on the strip at most
     * [MAX_SIDE_BUTTON_GAP_DP] from the keys, so the thumb on the keys reaches them. Nothing to check
     * with the strip hidden (one-handed mode off).
     */
    fun sideButtons(row: ViewGroup, density: Float): List<String> {
        val shown = (0 until row.childCount).map { row.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
        val strip = shown.filterIsInstance<OneHandedStrip>().singleOrNull() ?: return emptyList()
        val keys = shown.singleOrNull { it !== strip }
            ?: return listOf("one-handed: ${shown.size - 1} views beside the strip, not the keys alone")
        val problems = outside(row, listOf(keys, strip)).toMutableList()
        val stripFirst = strip.left < keys.left
        if (if (stripFirst) strip.right > keys.left + SLACK_PX else strip.left < keys.right - SLACK_PX) {
            problems += "the one-handed strip at ${strip.left}-${strip.right}px overlaps the keys at ${keys.left}-${keys.right}px"
        }
        val buttons = (0 until strip.childCount).map { strip.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
        if (buttons.isEmpty()) problems += "the one-handed strip shows no buttons"
        problems += outside(strip, buttons).map { "one-handed strip: $it" }
        buttons.forEach { button ->
            val gap = if (stripFirst) keys.left - (strip.left + button.right) else strip.left + button.left - keys.right
            if (gap > MAX_SIDE_BUTTON_GAP_DP * density + SLACK_PX) {
                problems += "${describe(button)} is ${dp(gap, density)}dp from the keys, more than $MAX_SIDE_BUTTON_GAP_DP"
            }
        }
        return problems
    }

    /** One-handed mode's side buttons are at most this far from the keys (#268): one button's width. */
    const val MAX_SIDE_BUTTON_GAP_DP = 48

    /** The keyboard (or anything shown at the bottom of a window) fits the window it is in. */
    fun fitsWindow(view: View): List<String> {
        val parent = view.parent as? View ?: return emptyList()
        return if (view.top < -SLACK_PX || view.bottom > parent.height + SLACK_PX) {
            listOf("${describe(view)} is ${view.height}px tall in a window ${parent.height}px tall")
        } else emptyList()
    }

    /**
     * A page of Settings in [scroll]: its views are not cut off and their text fits, the page has room
     * to show something, and its end can be scrolled to.
     */
    fun page(scroll: ScrollView, density: Float): List<String> {
        val problems = mutableListOf<String>()
        if (scroll.height < MIN_PAGE_DP * density) {
            problems += "the page has only ${dp(scroll.height, density)}dp of the window, less than $MIN_PAGE_DP"
        }
        val content = scroll.getChildAt(0) ?: return problems + "the page is empty"
        val viewport = scroll.height - scroll.paddingTop - scroll.paddingBottom
        val maxScroll = (content.height - viewport).coerceAtLeast(0)
        // Past the end, where the scroll stops. Not Int.MAX_VALUE: ScrollView's clamp adds it to the
        // viewport, overflows and lets it through, so the check could never fail (#280).
        scroll.scrollTo(0, content.height)
        if (scroll.scrollY < maxScroll - SLACK_PX) {
            problems += "the page scrolls to ${scroll.scrollY}px of ${maxScroll}px: its end cannot be reached"
        }
        // Scrolled to the end, the page's bottom edge is on screen: not cut by the scrolling view or by
        // a window too short for it.
        val shown = Rect()
        val at = IntArray(2)
        content.getLocationInWindow(at)
        val end = at[1] + content.height
        if (!content.getGlobalVisibleRect(shown) || shown.bottom < end - SLACK_PX) {
            problems += "the end of the page is at ${end}px in the window, but it shows down to " +
                "${shown.bottom}px only, scrolled to the end"
        }
        scroll.scrollTo(0, 0)
        problems += clipped(content)
        problems += texts(content)
        return problems
    }

    /**
     * The chevron at the end of a row that leads somewhere (navRow, #271): as drawn, it keeps at least
     * [MIN_CHEVRON_GAP_DP] from every text of its row, as drawn, so a long description never runs into
     * it, at any font size and in either direction.
     */
    fun chevronGaps(root: View, density: Float): List<String> = descendants(root)
        .filterIsInstance<TextView>()
        .filter { it.isShown && it.text?.toString() in CHEVRONS }
        .flatMap { chevron ->
            val row = chevron.parent as? ViewGroup ?: return@flatMap emptyList<String>()
            val glyph = drawnSpan(chevron) ?: return@flatMap emptyList<String>()
            val rtl = row.layoutDirection == View.LAYOUT_DIRECTION_RTL
            descendants(row).filterIsInstance<TextView>()
                .filter { it !== chevron && it.isShown && !it.text.isNullOrEmpty() }
                .mapNotNull { tv ->
                    val text = drawnSpan(tv) ?: return@mapNotNull null
                    // The chevron is at the row's end: the right, or the left on a right-to-left screen.
                    val gap = if (rtl) text.first - glyph.second else glyph.first - text.second
                    if (gap >= MIN_CHEVRON_GAP_DP * density - SLACK_PX) null
                    else "${describe(tv)} is drawn ${dp(gap.toInt(), density)}dp from its row's chevron, less than $MIN_CHEVRON_GAP_DP"
                }
                .toList()
        }
        .toList()

    /** The left and right edges of [tv]'s text as drawn, in the window; null before it is laid out. */
    private fun drawnSpan(tv: TextView): Pair<Float, Float>? {
        val layout = tv.layout ?: return null
        if (layout.lineCount == 0) return null
        val at = IntArray(2)
        tv.getLocationInWindow(at)
        val x = (at[0] + tv.totalPaddingLeft - tv.scrollX).toFloat()
        val lines = 0 until layout.lineCount
        return x + lines.minOf { layout.getLineLeft(it) } to x + lines.maxOf { layout.getLineRight(it) }
    }

    /**
     * How wide a Settings page's content runs (#270). On a tablet it is centred and at most
     * [MAX_READABLE_DP] wide, and at least [MIN_READABLE_DP] where the window has the room, so lines
     * stay readable across a wide screen. A phone, either way up, keeps [PHONE_SIDE_DP] at each side.
     */
    fun pageWidth(scroll: ScrollView, tablet: Boolean, density: Float): List<String> {
        val page = scroll.getChildAt(0) ?: return emptyList()
        val content = page.width - page.paddingLeft - page.paddingRight
        val name = "the page's content, ${dp(content, density)}dp wide in ${dp(page.width, density)}dp"
        if (!tablet) {
            val side = PHONE_SIDE_DP * density
            return if (abs(page.paddingLeft - side) > SLACK_PX || abs(page.paddingRight - side) > SLACK_PX) {
                listOf("$name, has sides of ${page.paddingLeft}px and ${page.paddingRight}px on a phone, not ${PHONE_SIDE_DP}dp")
            } else emptyList()
        }
        val problems = mutableListOf<String>()
        if (content > MAX_READABLE_DP * density + SLACK_PX) problems += "$name, is wider than $MAX_READABLE_DP dp"
        if (page.width >= (MIN_READABLE_DP + 2 * PHONE_SIDE_DP) * density && content < MIN_READABLE_DP * density - SLACK_PX) {
            problems += "$name, is narrower than $MIN_READABLE_DP dp"
        }
        if (abs(page.paddingLeft - page.paddingRight) > SLACK_PX) {
            problems += "$name, is not centred: sides of ${page.paddingLeft}px and ${page.paddingRight}px"
        }
        return problems
    }

    /**
     * The tools panel under [root] (#267): a tile for each of [labels], every tile at least
     * [MIN_TILE_DP] each way, inside the grid's width, and whole on screen or whole once the grid is
     * scrolled (never left under the panel's bottom bar).
     */
    fun toolTiles(root: View, labels: List<String>, density: Float): List<String> {
        val grid = descendants(root).filterIsInstance<ToolsGridView>().firstOrNull() ?: return listOf("no tools grid")
        val scroll = grid.parent as? ScrollView ?: return listOf("the tools grid does not scroll")
        val tiles = (0 until grid.childCount).map { grid.getChildAt(it) }
        val problems = labels
            .filter { label -> tiles.none { it.contentDescription?.toString()?.startsWith(label) == true } }
            .map { "no tile for \"$it\"" }
            .toMutableList()
        val maxScroll = (grid.bottom - scroll.height).coerceAtLeast(0)
        // Past the end (not Int.MAX_VALUE: ScrollView's clamp would overflow): the scroll stops at the end.
        scroll.scrollTo(0, grid.bottom)
        val reached = scroll.scrollY
        scroll.scrollTo(0, 0)
        if (reached < maxScroll - SLACK_PX) problems += "the tools scroll to ${reached}px of ${maxScroll}px"
        // Scrolling is for a panel too short for the rows: there the rows shrink first, to what the
        // tallest tile needs (two lines of label, a large font) or the grid's smallest row.
        val rowNeeds = maxOf(ToolsGrid.MIN_TILE_HEIGHT_DP * density, (tiles.maxOfOrNull { needs(it) } ?: 0).toFloat())
        if (maxScroll > SLACK_PX) {
            tiles.filter { it.height > rowNeeds + SLACK_PX }.forEach {
                problems += "${describe(it)} is ${dp(it.height, density)}dp tall in a grid that scrolls: " +
                    "the rows could be lower and fit"
            }
        }
        tiles.forEach { tile ->
            val name = describe(tile)
            val top = grid.top + tile.top
            val bottom = grid.top + tile.bottom
            if (tile.height < MIN_TILE_DP * density - SLACK_PX || tile.width < MIN_TILE_DP * density - SLACK_PX) {
                problems += "$name: ${dp(tile.width, density)}x${dp(tile.height, density)}dp, less than $MIN_TILE_DP"
            }
            if (tile.left < -SLACK_PX || tile.right > grid.width + SLACK_PX) {
                problems += "$name at ${tile.left}-${tile.right}px is outside the grid ${grid.width}px wide"
            }
            val whole = bottom <= scroll.height + SLACK_PX
            val wholeScrolled = tile.height <= scroll.height && top >= -SLACK_PX && bottom <= reached + scroll.height + SLACK_PX
            if (!whole && !wholeScrolled) {
                problems += "$name at ${top}-${bottom}px cannot be shown whole: the grid shows ${scroll.height}px " +
                    "and scrolls ${reached}px"
            }
            problems += tileContent(tile, density)
        }
        return problems
    }

    /**
     * A tool tile's icon and label lie inside the tile it draws: inside the margin round the drawn shape
     * ([ToolsGrid.TILE_MARGIN_DP]) and clear of a pinned tile's outline ([ToolsGrid.TILE_OUTLINE_DP]), so
     * no icon pokes over the top edge and no label line runs over the bottom one. What counts is each
     * child's content, inside its own padding: the label's padding is room, not text.
     */
    fun tileContent(tile: View, density: Float): List<String> {
        val group = tile as? ViewGroup ?: return emptyList()
        val edge = (ToolsGrid.TILE_MARGIN_DP + ToolsGrid.TILE_OUTLINE_DP) * density
        val name = describe(tile)
        return (0 until group.childCount).map { group.getChildAt(it) }
            .filter { it.visibility == View.VISIBLE && it.width > 0 && it.height > 0 }
            .mapNotNull {
                val content = Rect(it.left + it.paddingLeft, it.top + it.paddingTop, it.right - it.paddingRight, it.bottom - it.paddingBottom)
                val inside = content.left >= edge - SLACK_PX && content.top >= edge - SLACK_PX &&
                    content.right <= tile.width - edge + SLACK_PX && content.bottom <= tile.height - edge + SLACK_PX
                if (inside) null
                else "$name: ${describe(it)} at ${content.toShortString()} is not inside the drawn tile, " +
                    "${edge.toInt()}px in from the edges of ${tile.width}x${tile.height}"
            }
    }

    /** The height [tile]'s padding and its children (icon, label) take, one under the other. */
    private fun needs(tile: View): Int {
        val group = tile as? ViewGroup ?: return tile.height
        return tile.paddingTop + tile.paddingBottom +
            (0 until group.childCount).map { group.getChildAt(it) }.filter { it.visibility != View.GONE }.sumOf { child ->
                val margins = child.layoutParams as? ViewGroup.MarginLayoutParams
                child.measuredHeight + (margins?.topMargin ?: 0) + (margins?.bottomMargin ?: 0)
            }
    }

    /** Views under [root] that stick out of their parent; what scrolls is left alone. */
    fun clipped(root: View): List<String> {
        if (root !is ViewGroup || root.visibility != View.VISIBLE || scrolls(root)) return emptyList()
        val children = (0 until root.childCount).map { root.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
        return outside(root, children) + children.flatMap { clipped(it) }
    }

    /**
     * Text wider or taller than its view: a label cut off. Text cut short on purpose (an ellipsis) is
     * fine across, but its lines must still fit the view's height: a line cut through its letters is
     * not an ellipsis (#462).
     */
    fun texts(root: View): List<String> = descendants(root)
        .filterIsInstance<TextView>()
        .filter { it.visibility == View.VISIBLE && it.isShown && it.width > 0 && it !is EditText && !it.text.isNullOrEmpty() }
        .mapNotNull { tv ->
            val layout = tv.layout ?: return@mapNotNull null
            val width = tv.width - tv.totalPaddingLeft - tv.totalPaddingRight
            val height = tv.height - tv.totalPaddingTop - tv.totalPaddingBottom
            val ellipsized = (0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 }
            // Without the space a line breaks at: it is not drawn.
            val widest = (0 until layout.lineCount).maxOf { layout.getLineMax(it) }
            when {
                !ellipsized && widest > width + SLACK_PX -> "text cut at the side: ${describe(tv)} needs ${widest.toInt()}px, has $width"
                layout.height > height + SLACK_PX && tv.maxLines >= layout.lineCount ->
                    "text cut at the bottom: ${describe(tv)} needs ${layout.height}px, has $height"
                else -> null
            }
        }
        .toList()

    /**
     * Text under [root] cut short with an ellipsis (#275), for a page where every text must read in
     * full; [texts] lets such text through, as most rows shorten a long description on purpose.
     */
    fun ellipsized(root: View): List<String> = descendants(root)
        .filterIsInstance<TextView>()
        .filter { it.isShown && !it.text.isNullOrEmpty() }
        .filter { tv -> tv.layout?.let { layout -> (0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 } } == true }
        .map { "text cut short with an ellipsis: ${describe(it)}" }
        .toList()

    /**
     * Each of [texts] is shown under [root] and takes at most [maxLines] lines (#276): a caption that
     * wraps into a narrow column one word per line is found, and so is one that is not shown at all.
     */
    fun lines(root: View, texts: Collection<String>, maxLines: Int): List<String> {
        val shown = descendants(root).filterIsInstance<TextView>().filter { it.isShown }.toList()
        return texts.mapNotNull { text ->
            val tv = shown.firstOrNull { it.text?.toString() == text } ?: return@mapNotNull "\"${text.take(40)}\" is not shown"
            val count = tv.layout?.lineCount ?: return@mapNotNull null
            if (count > maxLines) "${describe(tv)} takes $count lines, more than $maxLines" else null
        }
    }

    /**
     * A keyboard's labels (#296 review): one without a right-to-left letter is laid out left to right,
     * as in the keyboard's own window, so a "[" or "(" hint is drawn as itself, not mirrored, whatever
     * page the keyboard is shown on.
     */
    fun keyboardText(root: View): List<String> = descendants(root)
        .filterIsInstance<TextView>()
        .filter { it.isShown && !it.text.isNullOrEmpty() && it.text.none(::isRightToLeftLetter) }
        .filter { tv -> tv.layout?.let { it.getParagraphDirection(0) != Layout.DIR_LEFT_TO_RIGHT } == true }
        .map { "keyboard label laid out right to left, its brackets mirrored: ${describe(it)}" }
        .toList()

    private fun isRightToLeftLetter(c: Char): Boolean = Character.getDirectionality(c).let {
        it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
    }

    /**
     * On a right-to-left screen, text laid out left to right (#269): it would start at the left while
     * the rows around it are mirrored. Fields typed in and text pinned left to right on purpose (an
     * emoticon such as ":)", a chevron) are left alone.
     */
    fun rightToLeft(root: View): List<String> {
        if (root.layoutDirection != View.LAYOUT_DIRECTION_RTL) return emptyList()
        return descendants(root)
            .filterIsInstance<TextView>()
            .filter { it.isShown && it !is EditText && !it.text.isNullOrEmpty() && it.textDirection != View.TEXT_DIRECTION_LTR }
            .filter { tv -> tv.layout?.let { it.getParagraphDirection(0) != Layout.DIR_RIGHT_TO_LEFT } == true }
            .map { "text left to right on a right-to-left screen: ${describe(it)}" }
            .toList()
    }

    /** A list or scrolling view: its children may lie beyond its edges, to be scrolled to. */
    private fun scrolls(view: ViewGroup): Boolean =
        view is ScrollView || view is HorizontalScrollView || view is android.widget.AdapterView<*> ||
            view.javaClass.name.contains("RecyclerView") || view.javaClass.name.contains("ViewPager") ||
            view.canScrollVertically(1) || view.canScrollVertically(-1) ||
            view.canScrollHorizontally(1) || view.canScrollHorizontally(-1)

    private fun outside(parent: View, children: List<View>): List<String> = children
        .filter { it.width > 0 && it.height > 0 }
        .filter {
            it.left < -SLACK_PX || it.top < -SLACK_PX ||
                it.right > parent.width + SLACK_PX || it.bottom > parent.height + SLACK_PX
        }
        .map {
            "${describe(it)} at (${it.left},${it.top})-(${it.right},${it.bottom}) is outside " +
                "${describe(parent)} ${parent.width}x${parent.height}"
        }

    /** A view's class, and its text or description when it has one. */
    fun describe(view: View): String {
        val label = (view as? TextView)?.text?.takeIf { it.isNotEmpty() }
            ?: view.contentDescription
            ?: descendants(view).filterIsInstance<TextView>().firstOrNull { !it.text.isNullOrEmpty() }?.text
        return view.javaClass.simpleName + (label?.let { " \"${it.toString().take(40)}\"" } ?: "")
    }

    private fun dp(px: Int, density: Float) = (px / density).toInt()

    /** A tool tile's touch area is at least this big each way. */
    const val MIN_TILE_DP = 48

    /** A page of Settings keeps at least this much of the window, even in a short one. */
    private const val MIN_PAGE_DP = 120

    /** A row's chevron is at least this far from its texts, as drawn (#271). */
    const val MIN_CHEVRON_GAP_DP = 8

    /** The chevrons of navRow: to the end side, either way. */
    private val CHEVRONS = setOf("›", "‹")

    /** A Settings page on a tablet: its content's width where the window has room (#270). */
    const val MIN_READABLE_DP = 600
    const val MAX_READABLE_DP = 720

    /** A Settings page on a phone: the space at each side. */
    private const val PHONE_SIDE_DP = 16
}
