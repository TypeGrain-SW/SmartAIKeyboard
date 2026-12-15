package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * ABC (#462): every panel shown in place of the keys has the same ABC key, on one line at any font size
 * (the key grows with its label, or the label shrinks to the bar), drawn as a key of the theme.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AbcButtonTest {

    @Test
    fun `ABC is one line and whole in every panel at the largest font`() = checkPanels(Look.LARGEST_FONT)

    @Test
    fun `ABC is one line and whole right to left at the largest font`() = checkPanels(Look.RTL_LARGEST_FONT)

    @Test
    fun `ABC is one line and whole at the usual font`() = checkPanels(Look.LIGHT)

    @Test
    fun `ABC is drawn as a key in the theme's function key colors`() {
        applyScreen(Device.PHONE, Look.DARK)
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (theme in listOf(Themes.PAPER, Themes.GRAPHITE)) {
            val abc = abcOf(ClipboardPanelView(context).also { it.applyTheme(theme) })
            assertNotNull("${theme.id}: no keycap behind ABC", abc.background)
            assertEquals(theme.function.legend, abc.currentTextColor)
        }
    }

    private fun checkPanels(look: Look) {
        applyScreen(Device.PHONE, look)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val panels: List<Pair<String, (KeyboardTheme) -> View>> = listOf(
            "clipboard" to { t -> ClipboardPanelView(context).also { it.applyTheme(t) } },
            "emoji" to { t -> EmojiPanelView(context, EmojiPrefs(context)).also { it.applyTheme(t) } },
            "edit" to { t -> EditPanelView(context).also { it.applyTheme(t) } },
            "tools" to { t -> ToolsPanelView(context).also { it.applyTheme(t) } },
            "style" to { t -> StylePanelView(context).also { it.applyTheme(t) } },
            "translate" to { t -> TranslatePanelView(context).also { it.applyTheme(t) } },
            "picture art" to { t -> PictureArtPanelView(context).also { it.applyTheme(t) } },
        )
        for ((name, build) in panels) {
            val panel = build(Themes.GRAPHITE)
            val width = (context.resources.displayMetrics.density * PHONE_WIDTH_DP).toInt()
            val height = (context.resources.displayMetrics.density * PANEL_DP).toInt()
            panel.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            panel.layout(0, 0, width, height)
            val abc = abcOf(panel)
            assertTrue("$name: ABC is not the shared AbcButton but ${abc.javaClass.simpleName}", abc is AbcButton)
            assertEquals("$name (${look.id}): ABC is on ${abc.lineCount} lines", 1, abc.lineCount)
            val layout = abc.layout
            val roomW = abc.width - abc.totalPaddingLeft - abc.totalPaddingRight
            val roomH = abc.height - abc.totalPaddingTop - abc.totalPaddingBottom
            assertTrue("$name (${look.id}): ABC needs ${layout.getLineMax(0)}px, has $roomW", layout.getLineMax(0) <= roomW + 1)
            assertTrue("$name (${look.id}): ABC needs ${layout.height}px tall, has $roomH", layout.height <= roomH + 1)
        }
    }

    private fun abcOf(root: View): TextView = descendants(root)
        .filter { it.contentDescription == "Back to letters" }
        .single() as TextView

    private fun descendants(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { descendants(v.getChildAt(it)) } else emptyList()

    private companion object {
        /** [Device.PHONE]'s width. */
        const val PHONE_WIDTH_DP = 411
        /** A panel's height on a phone: the keys' height. */
        const val PANEL_DP = 260
    }
}
