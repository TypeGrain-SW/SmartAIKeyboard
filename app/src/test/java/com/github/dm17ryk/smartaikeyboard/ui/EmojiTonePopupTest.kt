package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.emoji.Emoji
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiGroup
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The skin-tone popup of a long-pressed emoji fits the screen when the keys are taller than 100% and the
 * emoji grow with them (#386): on a narrow phone its cells shrink to fit the width, and on one turned
 * sideways the two-person grid's six rows to fit the height, with the emoji in them, instead of the last
 * tone or row running off the screen.
 */
@RunWith(RobolectricTestRunner::class)
class EmojiTonePopupTest {

    private val thumbsUp = Emoji("👍", "thumbs up", listOf("👍🏻", "👍🏼", "👍🏽", "👍🏾", "👍🏿"))

    /** Two people, each with a tone: the plain emoji on top of a 5 x 5 grid. */
    private val holdingHands = Emoji(
        "🧑‍🤝‍🧑", "people holding hands",
        (1..25).map { "🧑‍🤝‍🧑$it" },
    )

    @Test
    @Config(qualifiers = "w360dp-h740dp-xxhdpi")
    fun `a single tone row fits a 360dp phone at 140 percent`() = assertTonesFit(thumbsUp, scale = 1.4f)

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun `a single tone row fits a 320dp phone at 140 percent`() = assertTonesFit(thumbsUp, scale = 1.4f)

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun `the two-person grid fits a 320dp phone at 140 percent`() = assertTonesFit(holdingHands, scale = 1.4f)

    @Test
    @Config(qualifiers = "w740dp-h360dp-land-xxhdpi")
    fun `the two-person grid fits a 360dp phone turned sideways at 140 percent`() = assertTonesFit(holdingHands, scale = 1.4f)

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-xhdpi")
    fun `the two-person grid fits a 320dp phone turned sideways at 140 percent`() = assertTonesFit(holdingHands, scale = 1.4f)

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-xhdpi")
    fun `a single tone row fits a 320dp phone turned sideways at 140 percent`() = assertTonesFit(thumbsUp, scale = 1.4f)

    @Test
    @Config(qualifiers = "w360dp-h740dp-xxhdpi")
    fun `at 100 percent the tones keep their full size`() {
        val box = openTones(thumbsUp, scale = 1f)
        val density = box.resources.displayMetrics.density
        cells(box).forEach { assertEquals((density * 44).toInt(), it.layoutParams.width) }
    }

    private fun assertTonesFit(emoji: Emoji, scale: Float) {
        val box = openTones(emoji, scale)
        val screen = box.resources.displayMetrics.widthPixels
        val screenHeight = box.resources.displayMetrics.heightPixels
        box.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        assertTrue("the tone popup is ${box.measuredWidth}px wide on a ${screen}px screen", box.measuredWidth <= screen)
        // It does not scroll either: on a phone turned sideways the two-person grid's six rows must fit its height.
        assertTrue("the tone popup is ${box.measuredHeight}px tall on a ${screenHeight}px screen", box.measuredHeight <= screenHeight)
        cells(box).forEach { cell ->
            // The emoji keeps its share of the cell (26sp in 44dp at 100%), so it is not cut off either.
            assertTrue("a ${cell.textSize}px emoji in a ${cell.layoutParams.width}px cell", cell.textSize <= cell.layoutParams.width * 26f / 44f + 1f)
        }
    }

    private fun cells(box: ViewGroup): List<TextView> = descendants(box).filterIsInstance<TextView>().toList()

    private fun openTones(emoji: Emoji, scale: Float): ViewGroup {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val panel = EmojiPanelView(activity, EmojiPrefs(activity))
        activity.setContentView(panel, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panel.scale = scale
        panel.setGroups(listOf(EmojiGroup("People & Body", listOf(emoji))))
        panel.open()
        idle()
        val grid = descendants(panel).filterIsInstance<GridView>().first()
        grid.measure(
            View.MeasureSpec.makeMeasureSpec(activity.resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(activity.resources.displayMetrics.heightPixels / 2, View.MeasureSpec.EXACTLY),
        )
        idle()
        val first = grid.getChildAt(0) ?: grid.adapter.getView(0, null, grid)
        grid.onItemLongClickListener.onItemLongClick(grid, first, 0, 0L)
        idle()
        val popup = shadowOf(activity.application).latestPopupWindow
        assertTrue("no tone popup", popup != null && popup.isShowing)
        return popup!!.contentView as LinearLayout
    }
}
