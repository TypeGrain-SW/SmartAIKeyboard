package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.ime.OneHanded
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/** The size of the area behind the keys, which the photo frame in the settings matches (#163). */
class KeyboardSizeTest {

    @Test
    fun `a page is four rows of keys, the bottom row and the gaps above all but the first row`() {
        val s = KeyboardStyle(heightPct = 100, gapDp = 4)
        // 4 x 48 + 50 + 4 x (4 + 2) dp
        assertEquals(266, KeyboardSize.pageHeightPx(s, 1f))
        assertEquals(532, KeyboardSize.pageHeightPx(s, 2f))
    }

    @Test
    fun `the large keys layout only where its keys keep a letter's shape`() {
        val s = KeyboardStyle(heightPct = 100, gapDp = 4)
        // A letter cell is 48 + 6 dp tall: keys up to 1.5 x 54 = 81 dp wide keep their shape.
        assertTrue("a phone upright: 411 dp / 7", KeyboardSize.largeKeysFit(s, 1f, 1f, widthPx = 411, keysAcross = 7))
        assertTrue("russian, 9 across", KeyboardSize.largeKeysFit(s, 1f, 1f, widthPx = 411, keysAcross = 9))
        assertTrue("just 81 dp", KeyboardSize.largeKeysFit(s, 1f, 1f, widthPx = 567, keysAcross = 7))
        assertEquals("a phone turned sideways: 880 dp / 7", false, KeyboardSize.largeKeysFit(s, 1f, 1f, widthPx = 880, keysAcross = 7))
        assertEquals("rows lowered in a short window", false, KeyboardSize.largeKeysFit(s, 1f, 0.6f, widthPx = 567, keysAcross = 7))
    }

    @Test
    fun `the photo frame includes a fifth row only when large keys with digits fit`() {
        val style = KeyboardStyle(heightPct = 100, gapDp = 4, largeKeysLayout = true, largeNumberRow = true)
        val phone = KeyboardWindow.Area(411, 891, 18)
        val tablet = phone.copy(widthPx = 800)
        // With the room under the last row (#624): half the 6dp gap.
        val five = 5 * (48 + 6) + 50 + 3 + 18
        val four = 4 * (48 + 6) + 50 + 3 + 18
        assertEquals(five, KeyboardSize.backdropHeightPx(style, 1f, phone, 0))
        assertEquals(four, KeyboardSize.backdropHeightPx(style.withNumberRow(false), 1f, phone, 0))
        assertEquals(four, KeyboardSize.backdropHeightPx(style, 1f, tablet, 0))
        val medium = phone.copy(widthPx = 620)
        assertEquals(four, KeyboardSize.backdropHeightPx(style, 1f, medium, 0, largeKeysAcross = 7))
        assertEquals(five, KeyboardSize.backdropHeightPx(style, 1f, medium, 0, largeKeysAcross = 8))
        assertEquals(five, KeyboardSize.backdropHeightPx(style, 1f, medium, 0, largeKeysAcross = 9))
        val side = OneHandedMode.RIGHT
        val narrow = KeyboardSize.backdropWidthPx(style, 1f, tablet, side)
        assertEquals(narrow / five.toFloat(), KeyboardSize.backdropAspect(style, tablet, 1f, 0, side), 0.0001f)
        // Split (#1123): as wide as the window, past the widest keys.
        val wide = phone.copy(widthPx = 1280)
        val across = KeyboardSize.backdropWidthPx(wide.widthPx, 1f)
        assertTrue(across > KeyboardSize.backdropWidthPx(style, 1f, wide))
        // The large layout is off there: the standard page, its number row one of the four.
        assertEquals(across / four.toFloat(), KeyboardSize.backdropAspect(style, wide, 1f, 0, split = true), 0.0001f)
    }

    // ------------------------------------------------------------ every page as tall as the letters (#265)

    /** A page's height: [keyRows] rows of keys, the bottom row, and a gap above every row but the first. */
    private fun pagePx(rows: KeyboardSize.PageRows, keyRows: Int, gapPx: Int) =
        keyRows * rows.keyRowPx + rows.bottomRowPx + keyRows * gapPx

    @Test
    fun `the digits and symbols pages share the letters page's height among their three rows`() {
        val s = KeyboardStyle(heightPct = 100, gapDp = 4)
        // 266dp: the three rows take the fourth's 48dp and its 6dp gap, each in proportion to its height.
        val rows = KeyboardSize.pageRows(s, 1f, keyRows = 3)
        assertEquals(KeyboardSize.PageRows(keyRowPx = 61, bottomRowPx = 65), rows)
        assertEquals(266, pagePx(rows, 3, 6))
        // At xxhdpi: 184 px keys (61dp) and a 192 px bottom row, in the letters page's 798 px.
        val xx = KeyboardSize.pageRows(s, 3f, keyRows = 3)
        assertEquals(KeyboardSize.PageRows(keyRowPx = 184, bottomRowPx = 192), xx)
        assertEquals(KeyboardSize.pageHeightPx(s, 3f), pagePx(xx, 3, 18))
    }

    @Test
    fun `digits symbols and pads fill the five row large letter page including gaps`() {
        val style = KeyboardStyle().withLargeKeys().withNumberRow(true)
        val gap = KeyboardSize.rowGapPx(style, 1f)
        val letters = KeyboardSize.pageRows(style, 1f, keyRows = 5)
        val height = pagePx(letters, 5, gap)
        assertEquals(405, height)
        val symbols = KeyboardSize.pageRows(style, 1f, keyRows = 3, letterRows = 5)
        assertEquals(height, pagePx(symbols, 3, gap))
        val pad = KeyboardSize.padRowsPx(style, 1f, rows = 4, letterRows = 5)
        assertEquals(height, pad.sum() + 3 * gap)
    }

    @Test
    fun `the letters page keeps its rows as they are`() {
        for (density in listOf(1f, 2f, 2.625f, 3f)) for (fit in listOf(1f, 0.8f)) {
            val s = KeyboardStyle(heightPct = 115, gapDp = 6)
            val own = KeyboardSize.PageRows(KeyboardSize.keyRowPx(s, density, fit), KeyboardSize.bottomRowPx(s, density, fit))
            assertEquals(own, KeyboardSize.pageRows(s, density, fit, keyRows = KeyboardSize.LETTER_PAGE_KEY_ROWS))
        }
    }

    @Test
    fun `every page is exactly as tall as the letters page, with its keys in proportion`() {
        for (density in listOf(1f, 1.5f, 2f, 2.625f, 2.75f, 3f, 3.5f, 4f)) {
            for (gapDp in KeyboardStyle.GAP_RANGE) for (pct in listOf(70, 85, 100, 115, 140)) {
                val s = KeyboardStyle(heightPct = pct, gapDp = gapDp)
                for (windowDp in listOf(0, 300, 411, 600, 891)) {
                    val fit = KeyboardSize.windowFit(s, density, (windowDp * density).toInt(), (52 * density).toInt())
                    val letters = KeyboardSize.pageHeightPx(s, density, fit)
                    val gap = KeyboardSize.rowGapPx(s, density)
                    val key = KeyboardSize.keyRowPx(s, density, fit)
                    val case = "$density, gap $gapDp, $pct%, $windowDp dp"
                    for (keyRows in 1..KeyboardSize.LETTER_PAGE_KEY_ROWS) {
                        val rows = KeyboardSize.pageRows(s, density, fit, keyRows)
                        assertEquals("$case, $keyRows rows", letters, pagePx(rows, keyRows, gap))
                        assertTrue("$case: the bottom row is never the shorter", rows.bottomRowPx >= rows.keyRowPx)
                        assertTrue("$case: never shorter than the letters' keys", rows.keyRowPx >= key)
                    }
                    // The digits and symbols pages: every row stretched by about the same share (the bottom
                    // row takes the rounding), at most 40% (about 28% at 100%), so the keys keep their shape.
                    val three = KeyboardSize.pageRows(s, density, fit, keyRows = 3)
                    val bottom = KeyboardSize.bottomRowPx(s, density, fit)
                    val keyStretch = three.keyRowPx / key.toFloat()
                    val bottomStretch = three.bottomRowPx / bottom.toFloat()
                    assertTrue("$case: keys x$keyStretch", keyStretch <= 1.4f)
                    assertEquals("$case: bottom row x$bottomStretch", keyStretch, bottomStretch, 4f / key)
                }
            }
        }
    }

    @Test
    fun `a digit pad's equal rows fill the letters page exactly`() {
        for (density in listOf(1f, 1.5f, 2f, 2.625f, 2.75f, 3f, 3.5f, 4f)) for (gapDp in KeyboardStyle.GAP_RANGE) {
            val s = KeyboardStyle(heightPct = 100, gapDp = gapDp)
            val gap = KeyboardSize.rowGapPx(s, density)
            for (count in 1..5) {
                val rows = KeyboardSize.padRowsPx(s, density, rows = count)
                assertEquals(count, rows.size)
                assertEquals("$density, gap $gapDp, $count rows", KeyboardSize.pageHeightPx(s, density), rows.sum() + (count - 1) * gap)
                // The rounding's leftover pixels go to the last row only.
                assertTrue(rows.dropLast(1).all { it == rows.first() } && rows.last() - rows.first() in 0 until count)
            }
        }
        // 266dp, three 6dp gaps: four 62dp rows.
        assertEquals(List(4) { 62 }, KeyboardSize.padRowsPx(KeyboardStyle(heightPct = 100, gapDp = 4), 1f, rows = 4))
    }

    @Test
    fun `the room under the last row is half a row gap, or what a skin's keys draw below them`() {
        val s = KeyboardStyle(heightPct = 100, gapDp = 4)
        // Half the 6dp gap the other rows have under them (#624): a key's side and shadow are in its cell.
        assertEquals(3, KeyboardSize.bottomMarginPx(s, 1f))
        assertEquals(9, KeyboardSize.bottomMarginPx(s, 3f))
        assertEquals(3, KeyboardSize.bottomMarginPx(s.withShape(KeyShape.FLAT), 1f))
        assertEquals(3, KeyboardSize.bottomMarginPx(s.withShape(KeyShape.MT3), 1f))
        assertEquals(3, KeyboardSize.bottomMarginPx(s.copy(mechanical = true), 1f))
        assertEquals(10, KeyboardSize.bottomMarginPx(s.withShape(KeyShape.FLAT).copy(gapDp = 18), 1f))
        // A skin whose keys draw further gets more: see BottomRowRoomTest.
    }

    @Test
    fun `the area behind the keys takes in the case frame and the room for the navigation bar`() {
        val s = KeyboardStyle(heightPct = 100, gapDp = 4)
        // A phone held upright (891dp high): the rows keep their own height, with 3dp under the last (#624).
        assertEquals((266 + 3) * 3 + 63, KeyboardSize.backdropHeightPx(s, 3f, windowPx = 891 * 3, bottomInsetPx = 63))
        val cased = s.copy(case = KeyboardCase.WOOD)
        assertEquals(266 + 3 + 2 * KeyboardCase.WOOD.frameDp, KeyboardSize.backdropHeightPx(cased, 1f, 891, 0))
        // The keyboard's side padding is not behind the keys.
        assertEquals(1080 - 2 * 18, KeyboardSize.backdropWidthPx(1080, 3f))
    }

    @Test
    fun `the case closes above the navigation bar, a whole frame below the keys (#323)`() {
        val density = 3f
        val cased = KeyboardStyle(case = KeyboardCase.ALUMINIUM)
        val frame = KeyboardSize.caseFramePx(cased, density)
        val nav = 48 * 3
        val height = 900
        // The keys stop where the service pads them: the bar's room and the frame above it.
        val keysBottom = height - (nav + frame)
        val caseBottom = KeyboardSize.caseBottomPx(top = 0, bottom = height, bottomInsetPx = nav)
        assertEquals(height - nav, caseBottom)
        assertEquals(frame, caseBottom - keysBottom)
        // No bar: the case reaches the bottom, as before.
        assertEquals(height, KeyboardSize.caseBottomPx(0, height, 0))
        // A bar taller than the area never turns the case inside out.
        assertEquals(10, KeyboardSize.caseBottomPx(10, 100, 500))
    }

    @Test
    fun `one-handed, the area behind the keys is the share the side strip leaves them`() {
        val density = 2.625f
        val row = 1080 - 2 * 16 // the screen less the 6dp side padding, rounded as Android does
        val full = KeyboardSize.backdropWidthPx(1080, density)
        assertEquals(row, full)
        assertEquals(full, KeyboardSize.backdropWidthPx(1080, density, OneHandedMode.OFF))
        for (side in listOf(OneHandedMode.LEFT, OneHandedMode.RIGHT)) {
            val narrow = KeyboardSize.backdropWidthPx(1080, density, side)
            // The same width the keyboard gives its keys (KeyboardModeController.layOut).
            assertEquals(OneHanded.split(side, row, density).keysPx, narrow)
            assertTrue("$side: $narrow of $full", narrow < full)
        }
        val s = KeyboardStyle()
        assertTrue(KeyboardSize.backdropAspect(s, KeyboardWindow.Area(1080, 2340, 0), density, 0, OneHandedMode.LEFT) <
            KeyboardSize.backdropAspect(s, KeyboardWindow.Area(1080, 2340, 0), density, 0))
    }

    @Test
    fun `the taller art panel makes the whole keyboard 70 percent of the screen (#236)`() {
        // A 2400 px screen: the keyboard may take 1680 px; the toolbar and paddings take 200 of them.
        assertEquals(1480, KeyboardSize.tallerAreaPx(normalPx = 700, screenPx = 2400, aroundPx = 200))
        assertEquals(0.7f, KeyboardSize.TALLER_SCREEN_SHARE)
    }

    @Test
    fun `the taller art panel is never lower than the keys (#236)`() {
        // Landscape: 70 percent of a short screen is less than the keys already take.
        assertEquals(700, KeyboardSize.tallerAreaPx(normalPx = 700, screenPx = 1080, aroundPx = 200))
        assertEquals(700, KeyboardSize.tallerAreaPx(normalPx = 700, screenPx = 0, aroundPx = 0))
        assertEquals(700, KeyboardSize.tallerAreaPx(normalPx = 700, screenPx = 1000, aroundPx = 0))
    }

    // ------------------------------------------------------------ rows fitted to the window (#263)

    /**
     * The default look at xxhdpi, and what the keyboard takes besides the page: 2 x 6dp padding, the 40dp
     * toolbar row and the 3dp room under the last row (#624).
     */
    private val phone = KeyboardStyle(heightPct = 100, gapDp = 4)
    private val xxhdpi = 3f
    private val aroundPhone = (12 + 40 + 3) * 3

    @Test
    fun `what the keyboard takes besides the page counts the room under the last row`() {
        assertEquals(aroundPhone, KeyboardSize.aroundPagePx(phone, xxhdpi))
    }

    /**
     * The whole keyboard's height for [style] in a window [windowDp] high, as the keyboard lays it out (the
     * page and all it takes besides it, [KeyboardSize.aroundPagePx]), and the share of the window it takes.
     */
    private fun keyboard(style: KeyboardStyle, density: Float, windowDp: Int): Pair<Int, Float> {
        val windowPx = (windowDp * density).toInt()
        val fit = KeyboardSize.windowFit(style, density, windowPx)
        val px = KeyboardSize.pageHeightPx(style, density, fit) + KeyboardSize.aroundPagePx(style, density)
        return px to px / windowPx.toFloat()
    }

    /** The digit row's touch area: the key and half the gap below it (the other rows have more of the gaps). */
    private fun touchPx(style: KeyboardStyle, density: Float, fit: Float) =
        KeyboardSize.keyRowPx(style, density, fit) + KeyboardSize.rowGapPx(style, density) / 2

    @Test
    fun `a phone held upright keeps its keys exactly as they were`() {
        // 411 x 891dp: the keyboard takes about a third of it.
        assertEquals(1f, KeyboardSize.windowFit(phone, xxhdpi, 891 * 3, aroundPhone))
        for (pct in KeyboardStyle.HEIGHT_RANGE) {
            val s = phone.copy(heightPct = pct)
            assertEquals("$pct%", 1f, KeyboardSize.windowFit(s, xxhdpi, 891 * 3, aroundPhone))
        }
        // A fit of 1 gives the rows as before: 48dp and 50dp at 100%, rounded as they always were.
        assertEquals(144, KeyboardSize.keyRowPx(phone, xxhdpi, 1f))
        assertEquals(150, KeyboardSize.bottomRowPx(phone, xxhdpi, 1f))
        assertEquals(KeyboardSize.pageHeightPx(phone, xxhdpi), KeyboardSize.pageHeightPx(phone, xxhdpi, 1f))
        // The small tablet upright and the large tablet turned keep theirs too.
        assertEquals(1f, KeyboardSize.windowFit(phone, 2f, 960 * 2, 52 * 2))
        assertEquals(1f, KeyboardSize.windowFit(phone, 2f, 800 * 2, 52 * 2))
    }

    @Test
    fun `a phone turned sideways gets shorter rows, down to a 40dp touch area`() {
        val (before, beforeShare) = 318 * 3 to 318f / 411
        val (px, share) = keyboard(phone, xxhdpi, 411)
        assertTrue("$px px of ${411 * 3}: ${share * 100}%", px < before && share < beforeShare)
        // Half of 411dp would take keys under the floor: they stop at a 40dp touch area (37dp keys).
        val fit = KeyboardSize.windowFit(phone, xxhdpi, 411 * 3, aroundPhone)
        assertEquals(111, KeyboardSize.keyRowPx(phone, xxhdpi, fit))
        assertEquals(40 * 3, touchPx(phone, xxhdpi, fit))
        assertTrue("about 64%: ${share * 100}%", share < 0.65f)
    }

    @Test
    fun `a split-screen window 400dp high gets the shortest rows too`() {
        val (_, share) = keyboard(phone, xxhdpi, 400)
        assertTrue("${share * 100}%, was 79%", share < 0.67f)
        val fit = KeyboardSize.windowFit(phone, xxhdpi, 400 * 3, aroundPhone)
        assertEquals(40 * 3, touchPx(phone, xxhdpi, fit))
    }

    @Test
    fun `a small tablet turned sideways leaves the app half of its window`() {
        // 960 x 600dp at xhdpi: 318dp would be 53% of it.
        val density = 2f
        val (px, share) = keyboard(phone, density, 600)
        assertTrue("${share * 100}%", share <= KeyboardSize.WINDOW_SHARE + 0.005f)
        val fit = KeyboardSize.windowFit(phone, density, 600 * 2)
        // Above the floor: the rows only get as short as half the window needs.
        assertTrue("fit $fit", fit < 1f && touchPx(phone, density, fit) > 40 * density)
        assertTrue(px < 318 * 2)
    }

    @Test
    fun `no window is short enough to take a key's touch area under 40dp`() {
        for (density in listOf(1f, 1.5f, 2f, 2.625f, 2.75f, 3f, 3.5f, 4f)) {
            for (gapDp in KeyboardStyle.GAP_RANGE) {
                for (pct in listOf(85, 100, 115, 140)) {
                    val s = KeyboardStyle(heightPct = pct, gapDp = gapDp)
                    for (windowDp in listOf(0, 120, 250, 300, 360, 411)) {
                        val fit = KeyboardSize.windowFit(s, density, (windowDp * density).toInt(), (52 * density).toInt())
                        assertTrue("fit $fit", fit in 0f..1f)
                        val touch = touchPx(s, density, fit)
                        assertTrue("$density, gap $gapDp, $pct%, $windowDp dp: $touch px", touch >= 40 * density - 0.01f)
                        assertTrue("the bottom row is never the shorter", KeyboardSize.bottomRowPx(s, density, fit) >= KeyboardSize.keyRowPx(s, density, fit))
                    }
                }
            }
        }
    }

    @Test
    fun `the user's key height scales the fitted rows`() {
        val window = 411 * 3
        val base = KeyboardSize.keyRowPx(phone, xxhdpi, KeyboardSize.windowFit(phone, xxhdpi, window, aroundPhone))
        // 130%: 30% taller than the fitted 100% rows, never taller than the user's own.
        val tall = phone.copy(heightPct = 130)
        val tallRow = KeyboardSize.keyRowPx(tall, xxhdpi, KeyboardSize.windowFit(tall, xxhdpi, window, aroundPhone))
        assertEquals(base * 1.3f, tallRow.toFloat(), 2f)
        assertTrue(tallRow <= KeyboardSize.keyRowPx(tall, xxhdpi))
        // 85%: the fitted rows would go under the floor, so they stop at it.
        val short = phone.copy(heightPct = 85)
        assertEquals(40 * 3, touchPx(short, xxhdpi, KeyboardSize.windowFit(short, xxhdpi, window, aroundPhone)))
        // 70%: the user's own keys are already under the floor; a short window leaves them as they are.
        val lowest = phone.copy(heightPct = 70)
        assertEquals(1f, KeyboardSize.windowFit(lowest, xxhdpi, window, aroundPhone))
    }

    @Test
    fun `an unknown window height leaves the rows as they are`() {
        assertEquals(1f, KeyboardSize.windowFit(phone, xxhdpi, 0, aroundPhone))
    }

    @Test
    fun `the taller art panel still makes a turned phone's keyboard 70 percent of the screen (#236)`() {
        val window = 411 * 3
        val fit = KeyboardSize.windowFit(phone, xxhdpi, window, aroundPhone)
        val keys = KeyboardSize.pageHeightPx(phone, xxhdpi, fit)
        val taller = KeyboardSize.tallerAreaPx(keys, window, aroundPhone)
        assertTrue("$taller px, keys $keys px", taller > keys)
        assertEquals((window * KeyboardSize.TALLER_SCREEN_SHARE).toInt(), taller + aroundPhone)
    }

    @Test
    fun `taller keys, wider gaps and a navigation bar make the frame less wide for its height`() {
        val s = KeyboardStyle(heightPct = 100, gapDp = 4)
        val base = KeyboardSize.backdropAspect(s, phoneWindow, 2.625f, 0)
        assertTrue(KeyboardSize.backdropAspect(s.copy(heightPct = 130), phoneWindow, 2.625f, 0) < base)
        assertTrue(KeyboardSize.backdropAspect(s.copy(gapDp = 10), phoneWindow, 2.625f, 0) < base)
        assertTrue(KeyboardSize.backdropAspect(s, phoneWindow.copy(navBottomPx = 126), 2.625f, 0) < base)
    }

    /** A 1080 x 2340 px phone held upright with no navigation bar under the keyboard. */
    private val phoneWindow = KeyboardWindow.Area(1080, 2340, navBottomPx = 0)

    @Test
    fun `the frame keeps the display's navigation bar room, not the page's own`() {
        val s = KeyboardStyle(heightPct = 100, gapDp = 4)
        val withBar = phoneWindow.copy(navBottomPx = 126)
        // A page in the top half of a split screen has no bar under it (its own inset 0): the display's counts.
        assertEquals(KeyboardSize.backdropHeightPx(s, 2.625f, 2340, 126), KeyboardSize.backdropHeightPx(s, 2.625f, withBar, ownNavBottomPx = 0))
        // Only where the display's bar is not known does the page's own stand in.
        assertEquals(KeyboardSize.backdropHeightPx(s, 2.625f, 2340, 63), KeyboardSize.backdropHeightPx(s, 2.625f, withBar.copy(navBottomPx = null), 63))
        // The old frame took the page's own inset: the bar's height too low in the split's top half.
        assertEquals(
            KeyboardSize.backdropHeightPx(s, 2.625f, withBar, 0) - 126,
            KeyboardSize.backdropHeightPx(s, 2.625f, withBar.copy(navBottomPx = null), 0),
        )
    }

    @Test
    fun `before Android 11 the navigation bar is what the display's real size has beyond the apps' area`() {
        // 2340 px real; the apps get 2340 less a 126 px bar and an 80 px cutout at the top.
        assertEquals(126, KeyboardWindow.navBottomFrom(realHeightPx = 2340, appHeightPx = 2340 - 126 - 80, cutoutPx = 80))
        // The status bar is part of the apps' area: it does not count.
        assertEquals(126, KeyboardWindow.navBottomFrom(2340, 2340 - 126, 0))
        // A turned phone's bar is at the side: none under the keys.
        assertEquals(0, KeyboardWindow.navBottomFrom(1080, 1080, 0))
    }

    @Test
    fun `on Android 9 with the cutout unknown the navigation bar is at most the system's bar height`() {
        // A notched phone: the apps' area leaves out the 126 px bar and an 80 px notch. Without the
        // cutout the difference is 206 px; the system's bar height keeps it to the bar's.
        assertEquals(126, KeyboardWindow.navBottomUnknownCutout(realHeightPx = 2340, appHeightPx = 2340 - 126 - 80, systemBarPx = 126))
        // No notch: the difference is the bar, under the system's height.
        assertEquals(126, KeyboardWindow.navBottomUnknownCutout(2340, 2340 - 126, 126))
        // A turned phone, bar at the side: none under the keys.
        assertEquals(0, KeyboardWindow.navBottomUnknownCutout(1080, 1080, 126))
        // No system bar height either: not known, so the caller takes the page's own inset.
        assertNull(KeyboardWindow.navBottomUnknownCutout(2340, 2340 - 126 - 80, systemBarPx = 0))
    }

    // ------------------------------------------------------------ the photo frame in the settings

    /**
     * The height of the area the keyboard view draws behind its keys: the page as [DynamicKeyboardView]
     * builds it with the fit the keyboard service gives it ([KeyboardSize.windowFit] with the paddings
     * and the toolbar row it inflates), the room it keeps under the last row (#624), and the case frame and
     * the navigation bar's room it pads it with.
     */
    private fun renderedAreaPx(style: KeyboardStyle, density: Float, windowPx: Int, aroundPx: Int, insetPx: Int): Int {
        val fit = KeyboardSize.windowFit(style, density, windowPx, aroundPx)
        val frame = (style.case.frameDp * density).toInt()
        return KeyboardSize.pageHeightPx(style, density, fit) + KeyboardSize.bottomMarginPx(style, density) + 2 * frame + insetPx
    }

    /**
     * The paddings (2 x 6dp) and the toolbar row (40dp) of ime_keyboard.xml, rounded as Android rounds them, the
     * case frame and the room the keyboard keeps under the last row (#624).
     */
    private fun inflatedAroundPx(style: KeyboardStyle, density: Float): Int =
        2 * (6 * density + 0.5f).toInt() + (40 * density + 0.5f).toInt() + 2 * (style.case.frameDp * density).toInt() +
            KeyboardSize.bottomMarginPx(style, density)

    /** A phone turned sideways, one held upright, a small tablet turned sideways and a large tablet upright. */
    private val screens = listOf(
        "phone turned" to Triple(3f, 891 * 3, 411 * 3),
        "phone upright" to Triple(3f, 411 * 3, 891 * 3),
        "small tablet turned" to Triple(2f, 960 * 2, 600 * 2),
        "large tablet upright" to Triple(2f, 800 * 2, 1280 * 2),
    )

    @Test
    fun `the photo frame has the height the keyboard draws its keys in, on phones and tablets both ways`() {
        val styles = listOf(
            KeyboardStyle(),
            KeyboardStyle(heightPct = 130, gapDp = 8),
            KeyboardStyle(heightPct = 85, case = KeyboardCase.WOOD),
        )
        for ((name, screen) in screens) {
            val (density, _, heightPx) = screen
            for (s in styles) for (inset in listOf(0, 48 * density.toInt())) {
                val around = inflatedAroundPx(s, density)
                assertEquals("$name, $s", around, KeyboardSize.aroundPagePx(s, density))
                assertEquals("$name, $s", KeyboardSize.windowFit(s, density, heightPx, around), KeyboardSize.windowFit(s, density, heightPx))
                assertEquals(
                    "$name, ${s.heightPct}%, ${s.case}, inset $inset",
                    renderedAreaPx(s, density, heightPx, around, inset),
                    KeyboardSize.backdropHeightPx(s, density, heightPx, inset),
                )
            }
        }
    }

    // ------------------------------------------------------------ no keys wider than an upright screen's (#264)

    /** The width of the keys (the area behind them) the keyboard draws in a window [widthDp] x [heightDp] at 1 px per dp. */
    private fun keysWidthDp(style: KeyboardStyle, widthDp: Int, heightDp: Int) =
        KeyboardSize.backdropWidthPx(style, 1f, KeyboardWindow.Area(widthDp, heightDp, 0))

    @Test
    fun `the keys are at most ten letters wide, each letter one and a half times as wide as it is tall`() {
        val s = KeyboardStyle(heightPct = 100, gapDp = 4)
        assertEquals(1.5f, KeyboardSize.MAX_LETTER_ASPECT)
        // A letter's touch area: the 48dp row and the 6dp gap. Ten of them, each 81dp wide.
        assertEquals(10 * 81, KeyboardSize.maxKeysWidthPx(s, 1f))
        assertEquals(2 * 10 * 81, KeyboardSize.maxKeysWidthPx(s, 2f))
        // The case frame is not part of the row of letters: it comes on top.
        val cased = s.copy(case = KeyboardCase.WOOD)
        assertEquals(10 * 81 + 2 * KeyboardCase.WOOD.frameDp, KeyboardSize.maxKeysWidthPx(cased, 1f))
    }

    @Test
    fun `taller keys may be wider, shorter rows of a short window narrower`() {
        val s = KeyboardStyle(heightPct = 100, gapDp = 4)
        // Key height 130%: 62dp rows, letters 68dp tall.
        assertEquals((10 * 1.5f * 68).toInt(), KeyboardSize.maxKeysWidthPx(s.copy(heightPct = 130), 1f))
        // A turned phone (411dp high) fits the rows to 37dp: letters 43dp tall.
        val fit = KeyboardSize.windowFit(s, 1f, 411)
        assertEquals(37, KeyboardSize.keyRowPx(s, 1f, fit))
        assertEquals(645, KeyboardSize.maxKeysWidthPx(s, 1f, fit))
    }

    @Test
    fun `no screen held upright is narrowed, every turned one is, its keys in the middle`() {
        val s = KeyboardStyle(heightPct = 100, gapDp = 4)
        // Upright (the screenshot tests' phone and tablets): the whole row less the 6dp side padding, as before.
        for ((w, h) in listOf(411 to 891, 600 to 960, 800 to 1280, 411 to 400)) {
            assertEquals("${w}x$h", w - 12, keysWidthDp(s, w, h))
        }
        // Turned: a phone (rows fitted to 37dp), a small tablet (44dp) and a large one (48dp).
        assertEquals(645, keysWidthDp(s, 891, 411))
        assertEquals(10 * 75, keysWidthDp(s, 960, 600))
        assertEquals(10 * 81, keysWidthDp(s, 1280, 800))
        // One-handed keys are narrower than the cap already: one-handed mode is laid out as before.
        val row = 1280 - 12
        assertEquals(OneHanded.split(OneHandedMode.RIGHT, row, 1f).keysPx,
            KeyboardSize.backdropWidthPx(s, 1f, KeyboardWindow.Area(1280, 800, 0), OneHandedMode.RIGHT))
    }

    @Test
    fun `on a turned phone the photo frame is as short as the fitted keys, not as tall as they were`() {
        // The review's case: 411dp high, the default look. The page was 266dp; the fitted rows make it 211dp,
        // and 3dp under the last row (#624).
        val s = KeyboardStyle(heightPct = 100, gapDp = 4)
        assertEquals(211 + 3, KeyboardSize.backdropHeightPx(s, 1f, windowPx = 411, bottomInsetPx = 0))
        // At xxhdpi: 4 rows of 111 px (37dp), a bottom row of 116 px and the gaps (4 x 18 px), the room under it
        // (9 px) and the navigation bar's room.
        assertEquals(4 * 111 + 116 + 4 * 18 + 9 + 63, KeyboardSize.backdropHeightPx(s, 3f, windowPx = 411 * 3, bottomInsetPx = 63))
        // Upright, nothing changes.
        assertEquals(266 + 3, KeyboardSize.backdropHeightPx(s, 1f, windowPx = 891, bottomInsetPx = 0))
        // The frame is wider for its height on the turned phone than the old, unfitted one (as wide: #264).
        val turnedPhone = KeyboardWindow.Area(891 * 3, 411 * 3, 0)
        val turned = KeyboardSize.backdropAspect(s, turnedPhone, 3f, 0)
        val unfitted = KeyboardSize.backdropWidthPx(s, 3f, turnedPhone) / (266f * 3)
        assertTrue("$turned vs $unfitted", turned > unfitted)
    }

    // ------------------------------------------------------------ a bigger keyboard, bigger keys both ways (#386)

    @Test
    fun `above 100 percent the legends grow as the keys get taller`() {
        assertEquals(1f, KeyboardSize.legendScale(KeyboardStyle(heightPct = 100)), 0f)
        assertEquals(1.3f, KeyboardSize.legendScale(KeyboardStyle(heightPct = 130)), 0.0001f)
        assertEquals(1.4f, KeyboardSize.legendScale(KeyboardStyle(heightPct = 140)), 0.0001f)
        // The largest height grows them most: the slider's top.
        assertEquals(KeyboardStyle.HEIGHT_RANGE.last / 100f, KeyboardSize.legendScale(KeyboardStyle(heightPct = KeyboardStyle.HEIGHT_RANGE.last)), 0.0001f)
    }

    @Test
    fun `below 100 percent the legends keep their size`() {
        for (pct in KeyboardStyle.HEIGHT_RANGE.first..100) {
            assertEquals("$pct%", 1f, KeyboardSize.legendScale(KeyboardStyle(heightPct = pct)), 0f)
        }
    }

    @Test
    fun `keys that keep their size keep their legends' size too`() {
        // Responsive keys off (#25): the keys stay at 100%, the taller keyboard has room below them.
        assertEquals(1f, KeyboardSize.legendScale(KeyboardStyle(heightPct = 140, responsiveKeys = false)), 0f)
    }

    @Test
    fun `the Letter size setting comes on top of the height's growth, not in place of it`() {
        // The scale is the height's alone: the Letter size is applied besides it, where the legends are drawn.
        val big = KeyboardStyle(heightPct = 140, legendPct = 130)
        assertEquals(1.4f, KeyboardSize.legendScale(big), 0.0001f)
        assertEquals(1.4f * 1.3f, KeyboardSize.legendScale(big) * big.legendPct / 100f, 0.0001f)
    }

    @Test
    fun `at 140 percent the keys of a turned tablet and phone get wider, in step with their height`() {
        val normal = KeyboardStyle(heightPct = 100, gapDp = 4)
        val big = normal.copy(heightPct = 140)
        // A large tablet turned (1280 x 800): letters 48 + 6dp tall at 100%, 67 + 6dp at 140%, each 1.5 times as wide.
        assertEquals(10 * 81, keysWidthDp(normal, 1280, 800))
        assertEquals((10 * 1.5f * 73).roundToInt(), keysWidthDp(big, 1280, 800))
        // A phone turned (891 x 411): wider too, still inside the row.
        val phone = keysWidthDp(normal, 891, 411)
        val bigPhone = keysWidthDp(big, 891, 411)
        assertTrue("$bigPhone vs $phone", bigPhone > phone)
        assertTrue("$bigPhone", bigPhone <= 891 - 12)
    }

    @Test
    fun `on an upright phone the keys already fill the row and the gaps keep their size`() {
        val normal = KeyboardStyle(heightPct = 100, gapDp = 4)
        val big = normal.copy(heightPct = 140)
        assertEquals(keysWidthDp(normal, 411, 891), keysWidthDp(big, 411, 891))
        assertEquals(KeyboardSize.rowGapPx(normal, 3f), KeyboardSize.rowGapPx(big, 3f))
        // The gain is in the keys' height: 67dp rows, not 48dp.
        assertEquals(67, KeyboardSize.keyRowPx(big, 1f))
    }
}
