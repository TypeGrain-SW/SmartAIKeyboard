package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.ime.OneHanded
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.layout.LargeKeysLayout
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.blockReachPx
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CapEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyOutline
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.capsReachDp
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The size of the keys and of the area behind them, from the style, as [DynamicKeyboardView] lays
 * them out. The settings use it to frame the part of a photo the keyboard shows (#163) without a
 * keyboard on screen.
 */
object KeyboardSize {
    /** The keyboard's padding at each side, above and below too (`ime_root` in ime_keyboard.xml). */
    const val SIDE_PADDING_DP = 6

    /** The toolbar's row above the keys (`suggestion_strip` in ime_keyboard.xml): higher with larger suggestions (#27). */
    fun toolbarRowPx(style: KeyboardStyle, density: Float): Int = layoutPx(style.suggestionSize.rowDp, density)

    private fun px(dp: Int, density: Float) = (density * dp).toInt()

    /** [dp] in px rounded as Android rounds a layout's dp size or padding. */
    private fun layoutPx(dp: Int, density: Float) = (dp * density + 0.5f).toInt()

    /**
     * The case frame's thickness on each side of the keys (#160), as [DynamicKeyboardView] pads them; with no
     * case and no photo, a skin deck's frame margin (#478) instead, so its frame shows round the keys.
     */
    fun caseFramePx(style: KeyboardStyle, density: Float): Int = px(style.case.frameDp + deckMarginDp(style), density)

    private fun deckMarginDp(style: KeyboardStyle): Int =
        if (style.case == KeyboardCase.NONE && style.backdrop == Backdrop.NONE) style.deck?.frame?.marginDp ?: 0 else 0

    /**
     * The case's bottom edge in an area from [top] to [bottom] whose lowest [bottomInsetPx] lie behind
     * the navigation bar (#323): the case closes above the bar, so its bottom rim stays in sight.
     */
    fun caseBottomPx(top: Int, bottom: Int, bottomInsetPx: Int): Int =
        (bottom - bottomInsetPx.coerceAtLeast(0)).coerceAtLeast(top)

    /**
     * What the keyboard takes besides the page of keys, as [windowFit] counts it: the padding above and
     * below, the toolbar row, the case frame above and below and the room under the last row
     * ([bottomMarginPx]). The navigation bar's room is left out: the keyboard knows it only once it is laid
     * out, and the keys must not change height then.
     */
    fun aroundPagePx(style: KeyboardStyle, density: Float): Int =
        2 * layoutPx(SIDE_PADDING_DP, density) + toolbarRowPx(style, density) + 2 * caseFramePx(style, density) +
            bottomMarginPx(style, density) + spaceUnderPx(style, density)

    /** The gap above a row of keys. */
    fun rowGapPx(style: KeyboardStyle, density: Float): Int = px(style.rowGapShownDp, density)

    /**
     * The gap above a row that goes with the gap between keys, whatever the user set for the rows (#26): the keys'
     * width follows it, so moving the rows apart never changes how wide the keys are.
     */
    fun usualRowGapPx(style: KeyboardStyle, density: Float): Int = px(style.usualRowGapDp, density)

    /**
     * The rows' fit ([windowFit]) with the usual gap between them (#26): a wider gap leaves the rows of a short
     * window less height. The keys' width and the corrector's distances are measured from these rows.
     */
    fun usualRowFit(style: KeyboardStyle, density: Float, windowPx: Int): Float =
        windowFit(style.copy(rowGapDp = KeyboardStyle.OWN), density, windowPx)

    /** The empty space the user keeps under the keyboard (#26), below the case and above the navigation bar's room. */
    fun spaceUnderPx(style: KeyboardStyle, density: Float): Int = px(style.spaceBelowDp, density)

    /**
     * The room under the last row of keys, inside the keyboard (#624). A key draws a little past its cell:
     * its face's light line, a skin's rim, glow or the halo under it. The rows above draw it into the gap
     * below them; the last row had no gap, so the keyboard's bottom edge cut it off (a gold rim's lowest line).
     * It is half a row gap, the room every other row has below it (3 dp with the default gap), or more for a
     * skin whose keys draw further ([capsReachDp]), from where its stones end that reach into the gaps between
     * them ([blockReachPx], #516). A key's side and shadow are inside its cell: they need no
     * room. A skin's spot light is left out on purpose (#637: it should stay on the face). The keys keep their
     * size and place: the keyboard grows by this much, and [windowFit] counts it.
     *
     * The one place this room is worked out: a skin's own band under the keys would widen it here.
     */
    fun bottomMarginPx(style: KeyboardStyle, density: Float): Int {
        val drawn = style.keysDrawn()
        val caps = capsDrawn(drawn)
        val reach = ceil((EDGE_REACH_DP + capsReachDp(caps)) * density - FLOAT_SLACK).toInt()
        val halfGap = rowGapPx(drawn, density) / 2
        val block = if (caps.any { it is CapEffect.Material }) blockReachPx(halfGap, drawn.outline == KeyOutline.FITTED, density) else 0
        return maxOf(block + reach, halfGap)
    }

    /**
     * The skin's cap effects the keys of [drawn] draw, as [KeyboardStyle.keycap] gives them: all of them on a
     * plain cap and on a mechanical one, whose top takes the skin's whole face (#623), a typewriter key's halo and
     * glints, none on morphing keys.
     */
    private fun capsDrawn(drawn: KeyboardStyle): List<CapEffect> = when {
        drawn.theme.morph -> emptyList()
        drawn.shape.rimmed -> drawn.effects.caps.filter { it is CapEffect.Halo || it is CapEffect.Glint }
        else -> drawn.effects.caps
    }

    /**
     * How far any key draws past its cell without a skin: the light line round its face, a mechanical key's
     * contact shadow, smoothed edges.
     */
    private const val EDGE_REACH_DP = 1f

    /** A row of digit or letter keys at its own height, before a short window shortens it ([windowFit]). */
    private const val KEY_ROW_DP = 48

    /** The bottom row (space bar), a little taller. */
    private const val BOTTOM_ROW_DP = 50

    /**
     * A row of digit or letter keys; [fit] is the share of its height a short window leaves it
     * ([windowFit]), 1 = all of it.
     */
    fun keyRowPx(style: KeyboardStyle, density: Float, fit: Float = 1f): Int = rowPx(KEY_ROW_DP, style, density, fit)

    /** The bottom row (space bar), a little taller; [fit] as for [keyRowPx]. */
    fun bottomRowPx(style: KeyboardStyle, density: Float, fit: Float = 1f): Int = rowPx(BOTTOM_ROW_DP, style, density, fit)

    /** A row [baseDp] high at 100%, at the keys' height ([keysPct]), then shortened by [fit]. */
    private fun rowPx(baseDp: Int, style: KeyboardStyle, density: Float, fit: Float): Int {
        val own = px(baseDp * keysPct(style) / 100, density)
        return if (fit >= 1f) own else (own * fit).roundToInt()
    }

    /**
     * The keys' height in percent of their default (#25). With responsive keys (the default) it is the
     * keyboard's height, [KeyboardStyle.heightPct]: the keys grow and shrink with it. Without, the keys
     * keep their own size (100%), and a taller keyboard has room below them ([spaceBelowPx]); a keyboard
     * lower than that still makes them shorter, as it has no room below them to give up.
     */
    fun keysPct(style: KeyboardStyle): Int =
        if (style.responsiveKeys) style.heightPct else minOf(style.heightPct, 100)

    /**
     * How much larger than at 100% the keys' legends are drawn (#386): their letters, corner hints and
     * icons, the long-press bubbles and the emoji. Above 100% it is the keys' height ([keysPct]), so a
     * bigger keyboard has bigger letters as well as taller keys, for poor eyesight; the Letter size
     * setting comes on top. At 100% and below it is 1: shorter keys keep their letters, which are fitted
     * to them ([LegendFit]), and keys that keep their size (responsive keys off) keep their legends too.
     *
     * The keys get wider with it where they can: on a wide window ([maxKeysWidthPx]) a letter key keeps
     * its shape, as wide for its height as at 100%. On a phone held upright the keys already fill the
     * row; the gaps between them keep their size everywhere.
     */
    fun legendScale(style: KeyboardStyle): Float = maxOf(keysPct(style), 100) / 100f

    /** [style] with the keys taking the whole height ([keysPct]): the keyboard's own height, whatever its keys take of it. */
    private fun wholeHeight(style: KeyboardStyle): KeyboardStyle =
        if (style.responsiveKeys) style else style.copy(responsiveKeys = true)

    /**
     * A page with [keyRows] rows above the bottom row and a gap above all but the first. Shorter
     * pages stretch to at least four rows' height ([pageRows]). Without responsive keys (#25) the
     * keyboard may be taller than its keys: [spaceBelowPx] has the rest.
     */
    fun pageHeightPx(style: KeyboardStyle, density: Float, fit: Float = 1f, keyRows: Int = LETTER_PAGE_KEY_ROWS): Int =
        maxOf(LETTER_PAGE_KEY_ROWS, keyRows) * (keyRowPx(style, density, fit) + rowGapPx(style, density)) +
            bottomRowPx(style, density, fit)

    /**
     * The room below the keys (#25): what the keyboard's height leaves under keys that keep their size
     * (responsive keys off), so the keyboard is as tall as with responsive keys; 0 with them. [fit] as
     * for [keyRowPx]: a short window lowers the room as it lowers the rows.
     */
    fun spaceBelowPx(style: KeyboardStyle, density: Float, fit: Float = 1f): Int =
        if (style.responsiveKeys) 0 else pageHeightPx(wholeHeight(style), density, fit) - pageHeightPx(style, density, fit)

    /**
     * The height in percent after the toolbar's grabber (#25) was dragged [dyPx] from where it went down
     * (up is negative), the drag having started at [startPct]: the keyboard's top follows the finger, so
     * the rows that grow with the height ([GROWING_ROWS_DP], shortened by the window's [fit]) gain what the
     * finger moved up. Rounded to a whole percent and kept within the height slider's range.
     */
    fun heightPctAfterDrag(startPct: Int, dyPx: Float, density: Float, fit: Float = 1f): Int {
        val pxPerPct = GROWING_ROWS_DP * density * fit.coerceIn(MIN_DRAG_FIT, 1f) / 100f
        return (startPct - dyPx / pxPerPct).roundToInt().coerceIn(KeyboardStyle.HEIGHT_RANGE)
    }

    /** A fit never this low comes from [windowFit]; the floor only keeps a drag from dividing by 0. */
    private const val MIN_DRAG_FIT = 0.1f

    /** Minimum page height in key rows above the bottom row: digits and three standard letter rows. */
    const val LETTER_PAGE_KEY_ROWS = 4

    /** The rows that grow with the height, in dp at 100%: the digit row, three letter rows and the bottom row. */
    private const val GROWING_ROWS_DP = LETTER_PAGE_KEY_ROWS * KEY_ROW_DP + BOTTOM_ROW_DP

    /** The height of every row of keys of a page and of its bottom row (space bar), from [pageRows]. */
    data class PageRows(val keyRowPx: Int, val bottomRowPx: Int)

    /**
     * The rows of a page with [keyRows] rows above the bottom row (#265), sized for [letterRows] rows
     * on the active letter page (five for large keys with digits). Every page is as tall
     * as the letters page ([pageHeightPx]), so the keyboard keeps its height, and the app behind it stays
     * where it is, when the page changes. A page with fewer rows (digits and symbols have three) shares
     * the room of the missing ones among its rows, each in proportion to its own height, so the keys keep
     * their proportions; the pixels left over from rounding go to the bottom row, which stays the taller.
     * A page with as many rows as the letters page (or more) keeps the rows' own height; [fit] as for
     * [keyRowPx].
     */
    fun pageRows(
        style: KeyboardStyle, density: Float, fit: Float = 1f, keyRows: Int, letterRows: Int = LETTER_PAGE_KEY_ROWS,
    ): PageRows {
        val key = keyRowPx(style, density, fit)
        val bottom = bottomRowPx(style, density, fit)
        if (keyRows !in 1 until maxOf(LETTER_PAGE_KEY_ROWS, letterRows)) return PageRows(key, bottom)
        val room = pageHeightPx(style, density, fit, letterRows) - keyRows * rowGapPx(style, density)
        val stretched = (key.toLong() * room / (keyRows * key + bottom)).toInt()
        return PageRows(stretched, room - keyRows * stretched)
    }

    /**
     * The rows of a digit pad (#146) with [rows] rows and no bottom row: equal rows that fill the letters
     * page's height ([pageHeightPx]) with the gaps between them, the pixels left over from rounding to the
     * last row, so the keyboard keeps its height when a pad opens; [fit] as for [keyRowPx].
     */
    fun padRowsPx(
        style: KeyboardStyle, density: Float, fit: Float = 1f, rows: Int, letterRows: Int = LETTER_PAGE_KEY_ROWS,
    ): List<Int> {
        val count = rows.coerceAtLeast(1)
        val room = pageHeightPx(style, density, fit, letterRows) - (count - 1) * rowGapPx(style, density)
        val row = room / count
        return List(count) { if (it == count - 1) room - (count - 1) * row else row }
    }

    /** The share of a window's height the whole keyboard (toolbar row and keys) takes at most when it can (#263). */
    const val WINDOW_SHARE = 0.5f

    /**
     * A short window never makes a key's touch area (the key and its share of the gaps) shorter than
     * this: the screenshot layout checks' minimum (#261).
     */
    const val MIN_KEY_TOUCH_DP = 40

    /**
     * The shortest row of keys a short window may leave: with half the gap below it, the digit row's
     * touch area is still [MIN_KEY_TOUCH_DP] high (the other rows have more of the gaps).
     */
    fun minFittedRowPx(style: KeyboardStyle, density: Float): Int =
        ceil(MIN_KEY_TOUCH_DP * density - FLOAT_SLACK).toInt() - rowGapPx(style, density) / 2

    /**
     * The share of their own height the rows of keys keep in a window [windowPx] high (#263): 1 in a tall
     * window, less in a short one (a phone turned sideways, split screen), so that the whole keyboard,
     * the page and [aroundPx] (what it takes besides the page: the paddings, the toolbar row, the case
     * frame), takes at most [WINDOW_SHARE] of the window.
     *
     * The fit is worked out for keys at 100% and the user's key height scales it, as it scales the keys
     * in a tall window. Only the rows get shorter: the gaps, the toolbar and the paddings keep their size.
     * The rows never get shorter than [minFittedRowPx], unless the user's own rows are already shorter:
     * those stay as they are.
     *
     * The fit is for the keyboard's height, keys or not (#25): keys that keep their size, with room
     * below them, get the same fit as responsive ones, so the keyboard is as tall either way. Kept keys
     * are at most as tall as 100% ones, whose fitted rows the floor already holds up.
     */
    fun windowFit(style: KeyboardStyle, density: Float, windowPx: Int, aroundPx: Int): Float {
        val whole = wholeHeight(style)
        val own = keyRowPx(whole, density)
        val floor = minFittedRowPx(whole, density)
        if (windowPx <= 0 || own <= floor) return 1f
        val base = whole.copy(heightPct = 100)
        val gaps = 4 * rowGapPx(style, density)
        val baseRows = pageHeightPx(base, density) - gaps
        val room = windowPx * WINDOW_SHARE - aroundPx - gaps
        // The fit of a keyboard at 100%, never under the floor; the user's height then scales the rows.
        val fitted = maxOf(room / baseRows, floor.toFloat() / keyRowPx(base, density))
        // A user's height under 100% would take the fitted rows under the floor: they stop there.
        return maxOf(fitted, floor.toFloat() / own).coerceAtMost(1f)
    }

    /**
     * The rows' fit (#263) in a window [windowPx] high, with what the keyboard takes besides the page
     * ([aroundPagePx]): the one the keyboard builds its rows with and the photo frame in the settings
     * measures the area behind them with, so the two always agree.
     */
    fun windowFit(style: KeyboardStyle, density: Float, windowPx: Int): Float =
        windowFit(style, density, windowPx, aroundPagePx(style, density))

    /** Float rounding: 40dp at a density of 2.625 is 105 px, not 106. */
    private const val FLOAT_SLACK = 0.001f

    /** About ten letters across a row of keys: the letter cell other key sizes are rated against. */
    const val LETTERS_PER_ROW = 10

    /**
     * A letter's touch area (its tenth of a row of keys, the gaps included) is at most this many times
     * as wide as it is tall (#264). That is about the widest any screen held upright gives its letters:
     * a large tablet (800dp) has them 1.46 times as wide as tall, a phone 0.75. Turned sideways, the keys
     * used to stretch across the whole screen, a large tablet's letters to 2.35 and a phone's (whose
     * rows the short window also lowers, [windowFit]) to 2.05. Now a window wider than ten such letters
     * keeps its keys this wide, in its middle ([maxKeysWidthPx]); no screen held upright changes.
     */
    const val MAX_LETTER_ASPECT = 1.5f

    /**
     * The widest the keys may be (#264): [LETTERS_PER_ROW] letters [MAX_LETTER_ASPECT] times as wide as
     * they are tall (a row [fit] as [usualRowFit] gives it, with the usual gap above it), and the case frame at each
     * side. It follows the user's key height and gaps, so the keys keep their shape whatever their size.
     * The area behind the keys (the toolbar and the panels shown in their place too) is never wider.
     */
    /**
     * Whether the large keys layout (#387), [keysAcross] keys across a row [widthPx] wide, keeps its keys'
     * shape: no wider than [MAX_LETTER_ASPECT] times the letter cell is tall, as [maxKeysWidthPx] holds the
     * standard letters. True on a phone held upright; turned sideways, or on a tablet, its keys would be bars.
     */
    fun largeKeysFit(style: KeyboardStyle, density: Float, fit: Float, widthPx: Int, keysAcross: Int): Boolean {
        val letterHeight = keyRowPx(style, density, fit) + usualRowGapPx(style, density)
        return keysAcross > 0 && widthPx.toFloat() / keysAcross <= MAX_LETTER_ASPECT * letterHeight
    }

    fun maxKeysWidthPx(style: KeyboardStyle, density: Float, fit: Float = 1f, window: KeyboardWindow.Area? = null): Int {
        val row = keyRowPx(style, density, fit)
        val gap = usualRowGapPx(style, density)
        val usual = (LETTERS_PER_ROW * MAX_LETTER_ASPECT * (row + gap)).roundToInt()
        val frame = 2 * caseFramePx(style, density)
        if (window?.wideTablet != true) return usual + frame
        return maxOf(usual + frame, (window.widthPx * TABLET_WIDTH_SHARE).toInt())
    }

    /**
     * The keys take this much of the width of a tablet turned sideways (#1124), as the owner chose, whatever
     * shape that gives them; elsewhere [MAX_LETTER_ASPECT] holds them. Not in one-handed mode.
     */
    const val TABLET_WIDTH_SHARE = 0.85f

    /** The side padding in px, rounded as Android rounds a layout's dp padding. */
    private fun sidePaddingPx(density: Float) = layoutPx(SIDE_PADDING_DP, density)

    /**
     * Width of the area behind the keys on a screen [screenWidthPx] wide: the row inside the side
     * padding, no wider than [maxKeysPx] (#264), or in one-handed mode (#30) the share of it the side
     * strip leaves the keys, as [com.github.dm17ryk.smartaikeyboard.ime.KeyboardModeController] lays it out.
     */
    fun backdropWidthPx(
        screenWidthPx: Int,
        density: Float,
        oneHanded: OneHandedMode = OneHandedMode.OFF,
        maxKeysPx: Int = Int.MAX_VALUE,
    ): Int = OneHanded.split(oneHanded, screenWidthPx - 2 * sidePaddingPx(density), density, maxKeysPx).keysPx

    /**
     * Width of the area behind the keys in the keyboard's [window] ([KeyboardWindow.area]), as the
     * keyboard lays it out: no wider than [maxKeysWidthPx] for the rows the window fits ([windowFit]).
     */
    fun backdropWidthPx(
        style: KeyboardStyle,
        density: Float,
        window: KeyboardWindow.Area,
        oneHanded: OneHandedMode = OneHandedMode.OFF,
    ): Int = backdropWidthPx(
        window.widthPx, density, oneHanded,
        maxKeysWidthPx(style, density, usualRowFit(style, density, window.rowsPx), window.takeIf { oneHanded == OneHandedMode.OFF }),
    )

    /**
     * Height of the area behind the keys (the suggestion strip above it is not part of it) in a window
     * [windowPx] high: the page with its rows fitted to the window as the keyboard fits them
     * ([windowFit]), the room under the last row ([bottomMarginPx]) and any room below them
     * ([spaceBelowPx]), the case frame above and below, the user's space under it ([spaceUnderPx]) and the
     * room kept for a navigation bar [bottomInsetPx] high. [large] says which page fits. Without a window width, assume the requested
     * layout fits.
     */
    fun backdropHeightPx(
        style: KeyboardStyle, density: Float, windowPx: Int, bottomInsetPx: Int, large: Boolean = style.largeKeysLayout,
    ): Int {
        val fit = windowFit(style, density, windowPx)
        val rows = if (large && style.numberRowShown(large = true)) LargeKeysLayout.LETTER_ROWS + 1 else LETTER_PAGE_KEY_ROWS
        return pageHeightPx(style, density, fit, rows) + bottomMarginPx(style, density) + spaceBelowPx(style, density, fit) +
            2 * caseFramePx(style, density) + spaceUnderPx(style, density) + bottomInsetPx
    }

    /** The settings preview uses English (seven across) when no language has been selected. */
    private const val PREVIEW_KEYS_ACROSS = 7

    /**
     * Height of the area behind the keys in the keyboard's [window] ([KeyboardWindow.area]): with the
     * room for the navigation bar at the display's bottom, where the keyboard is, or [ownNavBottomPx]
     * (the caller's own window's) where the display's is not known. None where the keys end above the bar by themselves.
     */
    fun backdropHeightPx(
        style: KeyboardStyle, density: Float, window: KeyboardWindow.Area, ownNavBottomPx: Int,
        oneHanded: OneHandedMode = OneHandedMode.OFF, largeKeysAcross: Int = PREVIEW_KEYS_ACROSS,
    ): Int {
        val large = if (style.largeKeysLayout && style.largeNumberRow) {
            val fit = usualRowFit(style, density, window.rowsPx)
            // Match KeyboardModeController and DynamicKeyboardView: an unconstrained row uses the display width.
            val split = OneHanded.split(oneHanded, window.widthPx - 2 * sidePaddingPx(density), density,
                maxKeysWidthPx(style, density, fit, window.takeIf { oneHanded == OneHandedMode.OFF }))
            val width = split.keysWidthPx.takeIf { it > 0 } ?: window.widthPx
            largeKeysFit(style, density, fit, width, largeKeysAcross)
        } else false
        return backdropHeightPx(style, density, window.rowsPx, if (window.barUnderKeys) window.navBottomPx ?: ownNavBottomPx else 0, large)
    }

    /** Width over height of the area behind the keys in the keyboard's [window]; [ownNavBottomPx] as for [backdropHeightPx]. */
    fun backdropAspect(
        style: KeyboardStyle,
        window: KeyboardWindow.Area,
        density: Float,
        ownNavBottomPx: Int,
        oneHanded: OneHandedMode = OneHandedMode.OFF,
        largeKeysAcross: Int = PREVIEW_KEYS_ACROSS,
    ): Float = backdropWidthPx(style, density, window, oneHanded) /
        backdropHeightPx(style, density, window, ownNavBottomPx, oneHanded, largeKeysAcross).toFloat()

    /** The share of the screen's height the whole keyboard takes while the art panel is taller (#236). */
    const val TALLER_SCREEN_SHARE = 0.7f

    /**
     * The height of the area under the toolbar while the art panel is taller (#236): the whole keyboard,
     * that is the area and [aroundPx] (the toolbar, the paddings, the case frame and the navigation bar's
     * room), takes [TALLER_SCREEN_SHARE] of a screen [screenPx] high. Never lower than the keys' own
     * [normalPx], so a keyboard already that tall stays as it is.
     */
    fun tallerAreaPx(normalPx: Int, screenPx: Int, aroundPx: Int): Int =
        maxOf(normalPx, (screenPx * TALLER_SCREEN_SHARE).toInt() - aroundPx)
}
