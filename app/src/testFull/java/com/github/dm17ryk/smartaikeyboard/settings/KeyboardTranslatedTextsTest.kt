package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiCatalog
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiPrefs
import com.github.dm17ryk.smartaikeyboard.ime.ClipItem
import com.github.dm17ryk.smartaikeyboard.ime.extraName
import com.github.dm17ryk.smartaikeyboard.ime.label
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.settings.SettingsTranslatedTextsTest.Companion.LANGUAGES
import com.github.dm17ryk.smartaikeyboard.settings.SettingsTranslatedTextsTest.Companion.setLanguage
import com.github.dm17ryk.smartaikeyboard.settings.SettingsTranslatedTextsTest.English
import com.github.dm17ryk.smartaikeyboard.translate.FunTargets
import com.github.dm17ryk.smartaikeyboard.translate.PictureArt
import com.github.dm17ryk.smartaikeyboard.ui.ButtonBar
import com.github.dm17ryk.smartaikeyboard.ui.ClipboardPanelView
import com.github.dm17ryk.smartaikeyboard.ui.EditPanelView
import com.github.dm17ryk.smartaikeyboard.ui.EmojiPanelView
import com.github.dm17ryk.smartaikeyboard.ui.OneHandedStrip
import com.github.dm17ryk.smartaikeyboard.ui.PanelControl
import com.github.dm17ryk.smartaikeyboard.ui.PictureArtPanelView
import com.github.dm17ryk.smartaikeyboard.ui.StylePanelView
import com.github.dm17ryk.smartaikeyboard.ui.ToolbarView
import com.github.dm17ryk.smartaikeyboard.ui.TranslateInputBar
import com.github.dm17ryk.smartaikeyboard.ui.TranslatePanelView
import com.github.dm17ryk.smartaikeyboard.ui.WordFitText
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * The keyboard's panels, toolbar and strip in Russian and Hebrew (#185): no English in what they show or say
 * to a screen reader, and their longer words fit: a bottom bar's buttons side by side, a tile's words whole.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardTranslatedTextsTest {

    private val app = ApplicationProvider.getApplicationContext<Context>()

    /** As the keyboard shows them: with a theme on, which gives the filled button its face and its wider sides. */
    private fun panels(): Map<String, View> = plainPanels().onEach { (_, view) ->
        when (view) {
            is StylePanelView -> view.applyTheme(Themes.PAPER, KeyboardStyle(theme = Themes.PAPER))
            is TranslatePanelView -> view.applyTheme(Themes.PAPER, KeyboardStyle(theme = Themes.PAPER))
            is PictureArtPanelView -> view.applyTheme(Themes.PAPER, KeyboardStyle(theme = Themes.PAPER))
        }
    }

    private fun plainPanels(): Map<String, View> = mapOf(
        "clipboard" to ClipboardPanelView(app).apply { setItems(listOf(ClipItem("1234", 0), ClipItem("5", 0, pinned = true)), "") },
        "edit" to EditPanelView(app),
        "strip" to OneHandedStrip(app),
        "input" to TranslateInputBar(app).apply { show("", "") },
        "input by Google" to TranslateInputBar(app).apply { show("", "", byGoogle = true) },
        "input search" to TranslateInputBar(app).apply { showSearch("", emptyList(), emptyList()) },
        "toolbar" to ToolbarView(app).apply { showEmoji("🌹") },
        "emoji" to EmojiPanelView(app, EmojiPrefs(app)).apply { setGroups(EmojiCatalog.load(app)) },
        "picture" to PictureArtPanelView(app),
        "style" to StylePanelView(app).apply { setActions(running = false, app.getString(R.string.undo_menu_rewrite), canApply = true, canUndo = true) },
        "style running" to StylePanelView(app).apply { setActions(running = true, "", canApply = false, canUndo = false) },
        "translate" to TranslatePanelView(app).apply { setActions(running = false, canCopy = true, canUse = true) },
        "translate running" to TranslatePanelView(app).apply { setActions(running = true, canCopy = true, canUse = true) },
    )

    @Test
    fun `no panel shows or says an English word`() = LANGUAGES.forEach { language ->
        setLanguage(language)
        val shown = panels().flatMap { (name, view) ->
            descendants(view).flatMap { v -> listOfNotNull((v as? TextView)?.text, v.contentDescription) }.map { "$name: $it" }
        } + FunTargets.CODES.filter { it != "x-base64" }.map { "extra: ${extraName(app, it)}" } +
            PictureArt.Mode.entries.map { "mode: ${it.label(app.resources)}" }
        assertTrue("$language: too few texts, the panels are empty: ${shown.size}", shown.size > 80)
        assertEquals(language, emptyList<String>(), English(language, app, listOf("Google", "ABC")).problems(shown))
    }

    @Test
    @org.robolectric.annotation.Config(qualifiers = "w360dp-h740dp")
    fun `the words fit a 360dp phone`() = LANGUAGES.forEach { language ->
        setLanguage(language)
        val density = app.resources.displayMetrics.density
        val width = (360 * density).toInt()
        val height = (260 * density).toInt()
        for ((name, panel) in panels()) {
            panel.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            panel.layout(0, 0, width, height)
            for (bar in descendants(panel).filterIsInstance<ButtonBar>()) {
                val buttons = (0 until bar.childCount).map(bar::getChildAt).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }
                for (b in buttons) {
                    val room = b.width - b.paddingLeft - b.paddingRight
                    assertTrue("$language $name: ${b.text} is cut", b.left >= 0 && b.right <= bar.width && b.paint.measureText(b.text.toString()) <= room + 1)
                    assertTrue("$language $name: ${b.text} is too small to read", b.textSize >= 10 * density)
                }
            }
            for (label in descendants(panel).filterIsInstance<WordFitText>()) {
                val lines = label.layout
                val broken = (0 until lines.lineCount - 1).map { lines.getLineEnd(it) }.filter { !label.text[it - 1].isWhitespace() }
                assertTrue("$language $name: a word of ${label.text} is broken", broken.isEmpty() && lines.getLineEnd(lines.lineCount - 1) == label.text.length)
            }
        }
    }

    @Test
    @org.robolectric.annotation.Config(qualifiers = "w360dp-h740dp")
    fun `the filled button keeps clear of its round ends, and its full space where there is room`() {
        for (language in listOf("en") + LANGUAGES) {
            setLanguage(language)
            for ((name, panel) in panels()) {
                lay(panel)
                val bar = descendants(panel).filterIsInstance<ButtonBar>().firstOrNull() ?: continue
                val filled = (0 until bar.childCount).map(bar::getChildAt).filterIsInstance<TextView>().last { it.visibility == View.VISIBLE }
                val least = PanelControl.dp(filled, if (language == "en") PanelControl.FILLED_PAD_DP else 12)
                assertTrue("$language $name: ${filled.text} has ${filled.paddingLeft}px, not $least", filled.paddingLeft >= least && filled.paddingRight >= least)
            }
        }
    }

    @Test
    @org.robolectric.annotation.Config(qualifiers = "w360dp-h740dp")
    fun `a failure is shown to its end, and the next status takes one line again`() {
        for (language in listOf("en") + LANGUAGES) {
            setLanguage(language)
            val problems = listOf(
                app.getString(R.string.panel_error_process_stopped), app.getString(R.string.panel_error_not_loaded),
                app.getString(R.string.panel_error_failed), app.getString(R.string.ai_error_hot),
                app.getString(R.string.panel_fallback, "Qwen3 0.6B Instruct", "Gemma 3 1B"),
            )
            for (problem in problems) {
                val style = StylePanelView(app).also { it.showStatus(problem, whole = true) }
                val translate = TranslatePanelView(app).also { it.showStatus(problem, whole = true) }
                for (panel in listOf(style, translate)) {
                    lay(panel)
                    val line = descendants(panel).filterIsInstance<TextView>().single { it.text.toString() == problem }
                    assertEquals("$language: cut: $problem", 0, (0 until line.layout.lineCount).sumOf { line.layout.getEllipsisCount(it) })
                    assertTrue("$language: lower than its text: $problem", line.height >= line.layout.height)
                }
                style.showStatus(problem)
                lay(style)
                assertEquals(1, descendants(style).filterIsInstance<TextView>().single { it.text.toString() == problem }.layout.lineCount)
            }
        }
    }

    private fun lay(panel: View) {
        val density = app.resources.displayMetrics.density
        val width = (360 * density).toInt()
        val height = (260 * density).toInt()
        panel.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        panel.layout(0, 0, width, height)
    }
}
