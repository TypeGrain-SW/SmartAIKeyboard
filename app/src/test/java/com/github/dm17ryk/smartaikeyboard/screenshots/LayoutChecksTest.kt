package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.text.TextUtils
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.dm17ryk.smartaikeyboard.ime.OneHanded
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.ui.BarNote
import com.github.dm17ryk.smartaikeyboard.ui.OneHandedStrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The layout checks find what they are meant to find, so a passing screenshot test means something. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text widths
@Config(qualifiers = "w400dp-h800dp-mdpi")
class LayoutChecksTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun layOut(view: View, width: Int, height: Int) {
        view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }

    /** A tool tile [height] px tall at mdpi with an icon box from [iconTop] and a label box down to [labelBottom]. */
    private fun tile(height: Int, iconTop: Int, labelBottom: Int): FrameLayout {
        val tile = FrameLayout(context)
        tile.addView(View(context), FrameLayout.LayoutParams(28, 28).apply { topMargin = iconTop; leftMargin = 36 })
        tile.addView(View(context), FrameLayout.LayoutParams(88, 16).apply { topMargin = labelBottom - 16; leftMargin = 6 })
        layOut(tile, 100, height)
        return tile
    }

    @Test
    fun aToolTileWhoseIconOrLabelRunsOverItsDrawnShapeIsFound() {
        // The drawn shape starts 4dp in (the margin) and its outline takes 2dp more: content from 6dp on.
        assertEquals(emptyList<String>(), LayoutChecks.tileContent(tile(height = 64, iconTop = 8, labelBottom = 56), 1f))
        // An icon at the tile's 4dp padding sits on the outline: the old smallest tile, a short window.
        assertEquals(1, LayoutChecks.tileContent(tile(height = 56, iconTop = 4, labelBottom = 50), 1f).size)
        // A label running to the bottom of the cell crosses the shape's bottom edge.
        assertEquals(1, LayoutChecks.tileContent(tile(height = 56, iconTop = 8, labelBottom = 54), 1f).size)
    }

    @Test
    fun aChildSticksOutOfItsParent() {
        val parent = FrameLayout(context)
        parent.addView(View(context), FrameLayout.LayoutParams(150, 50))
        layOut(parent, 100, 100)
        assertEquals(1, LayoutChecks.clipped(parent).size)
    }

    @Test
    fun aChildInsideIsFine() {
        val parent = FrameLayout(context)
        parent.addView(View(context), FrameLayout.LayoutParams(80, 50))
        layOut(parent, 100, 100)
        assertEquals(emptyList<String>(), LayoutChecks.clipped(parent))
    }

    @Test
    fun aLabelWiderThanItsView() = Robolectric.buildActivity(Activity::class.java).use { controller ->
        val window = controller.setup().get()
        val screen = FrameLayout(window)
        val label = TextView(window).apply { text = "a label far too long for its view"; setSingleLine() }
        screen.addView(label, FrameLayout.LayoutParams(40, 40))
        window.setContentView(screen)
        idle()
        assertTrue(LayoutChecks.texts(screen).single().startsWith("text cut at the side"))
    }

    @Test
    fun aLabelCutShortOnPurposeIsFine() = Robolectric.buildActivity(Activity::class.java).use { controller ->
        val window = controller.setup().get()
        val screen = FrameLayout(window)
        val label = TextView(window).apply { text = "a label far too long for its view"; setSingleLine(); ellipsize = TextUtils.TruncateAt.END }
        screen.addView(label, FrameLayout.LayoutParams(40, 40))
        window.setContentView(screen)
        idle()
        assertEquals(emptyList<String>(), LayoutChecks.texts(screen))
    }

    /** A screen with [label] on it, [width] x [height] px, laid out. */
    private fun screenWith(label: TextView, width: Int, height: Int, check: (FrameLayout) -> Unit) =
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val window = controller.setup().get()
            val screen = FrameLayout(window)
            screen.addView(label.apply { text = "A report goes out, with no words in it, and then another one" }, FrameLayout.LayoutParams(width, height))
            window.setContentView(screen)
            idle()
            check(screen)
        }

    @Test
    fun anEllipsizedLineCutThroughAtTheBottomIsFound() =
        screenWith(TextView(context).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }, 120, ONE_LINE_PX) { screen ->
            assertTrue(LayoutChecks.texts(screen).single().startsWith("text cut at the bottom"))
        }

    @Test
    fun aBarNoteShowsOnlyTheWholeLinesItsBarHolds() {
        // A bar's note (#462): the second line would be cut through, so it ends the first in an ellipsis.
        screenWith(BarNote(context), 160, ONE_LINE_PX) { screen ->
            val note = screen.getChildAt(0) as TextView
            assertEquals(1, note.layout.lineCount)
            assertEquals(emptyList<String>(), LayoutChecks.texts(screen))
        }
        // With room for two, it shows two.
        screenWith(BarNote(context), 160, 2 * ONE_LINE_PX) { screen ->
            assertEquals(2, (screen.getChildAt(0) as TextView).layout.lineCount)
        }
    }

    /** A screen with one label [width] px wide on it, laid out. */
    private fun label(width: Int, build: TextView.() -> Unit, check: (FrameLayout) -> Unit) =
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val window = controller.setup().get()
            val screen = FrameLayout(window)
            screen.addView(TextView(window).apply { text = "A report goes out, with no words in it"; build() }, FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT))
            window.setContentView(screen)
            idle()
            check(screen)
        }

    @Test
    fun textCutShortWithAnEllipsisIsFoundWhereEverythingMustReadInFull() =
        label(60, { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }) { screen ->
            assertTrue(LayoutChecks.ellipsized(screen).single().startsWith("text cut short with an ellipsis"))
        }

    @Test
    fun textThatWrapsInFullIsNotEllipsized() = label(60, {}) { screen ->
        assertEquals(emptyList<String>(), LayoutChecks.ellipsized(screen))
    }

    @Test
    fun aCaptionWrappingIntoManyLinesIsFound() = label(60, {}) { screen ->
        val caption = (screen.getChildAt(0) as TextView).text.toString()
        assertTrue(LayoutChecks.lines(screen, listOf(caption), maxLines = 2).single().contains("more than 2"))
    }

    @Test
    fun aCaptionInTwoLinesIsFine() = label(250, {}) { screen ->
        val caption = (screen.getChildAt(0) as TextView).text.toString()
        assertEquals(emptyList<String>(), LayoutChecks.lines(screen, listOf(caption), maxLines = 2))
    }

    @Test
    fun aCaptionNotShownIsFound() = label(250, {}) { screen ->
        assertTrue(LayoutChecks.lines(screen, listOf("Not on the screen"), maxLines = 2).single().contains("is not shown"))
    }

    /** A mirrored screen with [label] on it, laid out. */
    private fun rightToLeft(label: TextView.() -> Unit, check: (FrameLayout) -> Unit) =
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val window = controller.setup().get()
            val screen = FrameLayout(window).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
            screen.addView(TextView(window).apply { text = "Settings"; label() })
            window.setContentView(screen)
            idle()
            check(screen)
        }

    @Test
    fun englishTextOnAMirroredScreenIsFound() = rightToLeft({}) { screen ->
        // Its first letter is Latin: laid out left to right, it starts at the left (#269).
        assertTrue(LayoutChecks.rightToLeft(screen).single().startsWith("text left to right"))
    }

    @Test
    fun textFollowingAMirroredScreenIsFine() = rightToLeft({ textDirection = View.TEXT_DIRECTION_RTL }) { screen ->
        assertEquals(emptyList<String>(), LayoutChecks.rightToLeft(screen))
    }

    @Test
    fun textPinnedLeftToRightIsFine() = rightToLeft({ textDirection = View.TEXT_DIRECTION_LTR }) { screen ->
        assertEquals(emptyList<String>(), LayoutChecks.rightToLeft(screen))
    }

    @Test
    fun aKeyboardHintTakingThePagesDirectionIsFound() = rightToLeft({ text = "["; textDirection = View.TEXT_DIRECTION_RTL }) { screen ->
        // Laid out right to left, "[" is drawn as "]" (#296 review).
        assertTrue(LayoutChecks.keyboardText(screen).single().startsWith("keyboard label laid out right to left"))
    }

    @Test
    fun aKeyboardHintInItsOwnDirectionIsFine() = rightToLeft({
        // As the keyboard sets it up: keys left to right, labels by their first letter.
        text = "["; layoutDirection = View.LAYOUT_DIRECTION_LTR; textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    }) { screen ->
        assertEquals(emptyList<String>(), LayoutChecks.keyboardText(screen))
    }

    @Test
    fun aHebrewKeyboardLabelIsFine() = rightToLeft({ text = "א"; textDirection = View.TEXT_DIRECTION_RTL }) { screen ->
        assertEquals(emptyList<String>(), LayoutChecks.keyboardText(screen))
    }

    /**
     * A page of three 300px rows in a scrolling view [scrollHeight] tall, in a window part [windowHeight]
     * tall (mdpi: px = dp).
     */
    private fun page(scrollHeight: Int, windowHeight: Int, check: (ScrollView) -> Unit) =
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val window = controller.setup().get()
            val screen = FrameLayout(window)
            val part = FrameLayout(window)
            val scroll = ScrollView(window)
            val content = LinearLayout(window).apply { orientation = LinearLayout.VERTICAL }
            repeat(3) { content.addView(View(window), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 300)) }
            scroll.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            part.addView(scroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, scrollHeight))
            screen.addView(part, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, windowHeight))
            window.setContentView(screen)
            idle()
            check(scroll)
        }

    @Test
    fun aPageWhoseEndCanBeScrolledToIsFine() = page(scrollHeight = 400, windowHeight = 400) { scroll ->
        assertEquals(emptyList<String>(), LayoutChecks.page(scroll, density = 1f))
    }

    @Test
    fun aPageWhoseEndIsBelowTheWindowIsFound() = page(scrollHeight = 600, windowHeight = 400) { scroll ->
        // The scrolling view is taller than the space it has: scrolled to its end, the last row is
        // still cut off (#280: before, scrollTo(Int.MAX_VALUE) overflowed and this passed).
        val problems = LayoutChecks.page(scroll, density = 1f)
        assertTrue(problems.toString(), problems.any { it.startsWith("the end of the page") })
    }

    /** A row with a description that fills its column, then a chevron [gap] px after it, laid out (mdpi: px = dp). */
    private fun chevronRow(gap: Int, rtl: Boolean = false, check: (LinearLayout) -> Unit) =
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val window = controller.setup().get()
            val row = LinearLayout(window).apply { if (rtl) layoutDirection = View.LAYOUT_DIRECTION_RTL }
            row.addView(TextView(window).apply {
                text = "A description long enough to fill its whole column, two lines and more of it"
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                // Its lines run to the column's edge next to the chevron, as a full line does.
                gravity = if (rtl) android.view.Gravity.LEFT else android.view.Gravity.RIGHT
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(window).apply {
                text = if (rtl) "‹" else "›"
                textDirection = View.TEXT_DIRECTION_LTR
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = gap })
            window.setContentView(FrameLayout(window).apply { addView(row, FrameLayout.LayoutParams(300, FrameLayout.LayoutParams.WRAP_CONTENT)) })
            idle()
            check(row)
        }

    @Test
    fun aDescriptionRunningIntoItsChevronIsFound() = chevronRow(gap = 0) { row ->
        // #271: the description's longest line ends right where the chevron starts.
        assertTrue(LayoutChecks.chevronGaps(row, density = 1f).single().contains("from its row's chevron"))
    }

    @Test
    fun aDescriptionRunningIntoItsChevronOnAMirroredScreenIsFound() = chevronRow(gap = 0, rtl = true) { row ->
        assertTrue(LayoutChecks.chevronGaps(row, density = 1f).single().contains("from its row's chevron"))
    }

    @Test
    fun aDescriptionClearOfItsChevronIsFine() {
        chevronRow(gap = 12) { row -> assertEquals(emptyList<String>(), LayoutChecks.chevronGaps(row, density = 1f)) }
        chevronRow(gap = 12, rtl = true) { row -> assertEquals(emptyList<String>(), LayoutChecks.chevronGaps(row, density = 1f)) }
    }

    /** A page [width] px wide with sides of [left] and [right] px in a scrolling view, laid out (mdpi: px = dp). */
    private fun sides(width: Int, left: Int, right: Int, check: (ScrollView) -> Unit) =
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val window = controller.setup().get()
            val scroll = ScrollView(window)
            scroll.addView(LinearLayout(window).apply { setPadding(left, 0, right, 0) })
            window.setContentView(FrameLayout(window).apply { addView(scroll, FrameLayout.LayoutParams(width, 400)) })
            idle()
            check(scroll)
        }

    @Test
    fun aTabletPageAcrossTheWholeWindowIsFound() = sides(width = 1280, left = 16, right = 16) { scroll ->
        // #270: lines 1248dp long.
        assertTrue(LayoutChecks.pageWidth(scroll, tablet = true, density = 1f).single().contains("wider than"))
    }

    @Test
    fun aTabletPageOffCentreIsFound() = sides(width = 1280, left = 16, right = 584) { scroll ->
        assertTrue(LayoutChecks.pageWidth(scroll, tablet = true, density = 1f).single().contains("not centred"))
    }

    @Test
    fun aTabletPageCentredAndCappedIsFine() = sides(width = 1280, left = 300, right = 300) { scroll ->
        assertEquals(emptyList<String>(), LayoutChecks.pageWidth(scroll, tablet = true, density = 1f))
    }

    @Test
    fun aPhonePageKeepsItsSides() {
        sides(width = 891, left = 16, right = 16) { scroll -> assertEquals(emptyList<String>(), LayoutChecks.pageWidth(scroll, tablet = false, density = 1f)) }
        // Turned on its side, a phone still uses the whole window.
        sides(width = 891, left = 105, right = 105) { scroll -> assertEquals(1, LayoutChecks.pageWidth(scroll, tablet = false, density = 1f).size) }
    }

    /** A row of letters and a bottom row below it, its letter key [keyWidth] x 50 px at mdpi. */
    private fun letterRow(keyWidth: Int, label: String): LinearLayout {
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(context)
        val key = FrameLayout(context).apply { addView(TextView(context).apply { text = label }) }
        row.addView(key, LinearLayout.LayoutParams(keyWidth, 50))
        container.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 50))
        val bottom = LinearLayout(context)
        bottom.addView(View(context), LinearLayout.LayoutParams(300, 50))
        container.addView(bottom, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 50))
        layOut(container, 400, 100)
        return container
    }

    @Test
    fun aLetterKeyStretchedWideIsFound() {
        // 127 x 50: a letter on a turned tablet before #264.
        val problems = LayoutChecks.keys(letterRow(keyWidth = 127, label = "q"), density = 1f)
        assertTrue(problems.toString(), problems.single().contains("times as wide as tall"))
    }

    @Test
    fun aLetterKeyShapedLikeAnUprightScreensIsFine() {
        assertEquals(emptyList<String>(), LayoutChecks.keys(letterRow(keyWidth = 80, label = "q"), density = 1f))
        // Shift, Delete and the symbols' "{&=" are wider than a letter: the bound is for letters only.
        assertEquals(emptyList<String>(), LayoutChecks.keys(letterRow(keyWidth = 127, label = "{&="), density = 1f))
    }

    /** A tablet turned sideways has its own limit (#1124), and only where the caller asks for it. */
    @Test
    fun aTabletTurnedSidewaysHasItsOwnLimit() {
        val limit = LayoutChecks.MAX_TABLET_SIDEWAYS_ASPECT
        assertEquals(emptyList<String>(), LayoutChecks.keys(letterRow(keyWidth = 112, label = "q"), density = 1f, maxAspect = limit))
        assertEquals(1, LayoutChecks.keys(letterRow(keyWidth = 127, label = "q"), density = 1f, maxAspect = limit).size)
        assertEquals("phones keep theirs", 1, LayoutChecks.keys(letterRow(keyWidth = 112, label = "q"), density = 1f).size)
    }

    /**
     * A keyboard row [width] px wide at mdpi (px = dp): the keys' body and a one-handed strip placed as
     * [split] says, by the strip itself, as the keyboard places them.
     */
    private fun oneHandedRow(width: Int, split: OneHanded.Split): LinearLayout {
        val row = LinearLayout(context)
        val body = View(context)
        row.addView(body)
        OneHandedStrip(context).place(row, body, split)
        layOut(row, width, 300)
        return row
    }

    @Test
    fun oneHandedButtonsFarFromTheKeysAreFound() {
        // A large tablet turned sideways before #268: 420dp of keys, the strip the other 848dp, its
        // buttons in its middle, about 400dp from the keys.
        val problems = LayoutChecks.sideButtons(oneHandedRow(1268, OneHanded.Split(420, 848, true, 1f)), density = 1f)
        assertEquals(problems.toString(), 2, problems.count { it.contains("from the keys, more than") })
    }

    @Test
    fun oneHandedButtonsNextToTheKeysAreFine() {
        for (side in listOf(OneHandedMode.LEFT, OneHandedMode.RIGHT)) {
            // An upright phone, a turned one and a large tablet turned sideways (px = dp).
            for (width in listOf(399, 879, 1268)) {
                val split = OneHanded.split(side, width, 1f)
                assertEquals("$side, $width dp", emptyList<String>(), LayoutChecks.sideButtons(oneHandedRow(width, split), density = 1f))
            }
        }
    }

    @Test
    fun noStripNoSideButtonsToCheck() {
        assertEquals(emptyList<String>(), LayoutChecks.sideButtons(oneHandedRow(1268, OneHanded.split(OneHandedMode.OFF, 1268, 1f)), density = 1f))
    }

    @Test
    fun keysTooSmall() {
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(context)
        row.addView(View(context), LinearLayout.LayoutParams(20, 20)) // 20dp at mdpi: too narrow and too short
        container.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 20))
        layOut(container, 400, 100)
        val problems = LayoutChecks.keys(container, density = 1f)
        assertTrue(problems.toString(), problems.any { "tall" in it } && problems.any { "wide" in it })
    }

    private companion object {
        /** At mdpi: one line of 12-14sp text fits, two do not. */
        const val ONE_LINE_PX = 24
    }
}
