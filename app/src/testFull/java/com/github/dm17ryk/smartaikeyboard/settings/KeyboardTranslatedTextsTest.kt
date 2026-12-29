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
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.ime.extraName
import com.github.dm17ryk.smartaikeyboard.ime.label
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.settings.SettingsTranslatedTextsTest.Companion.LANGUAGES
import com.github.dm17ryk.smartaikeyboard.settings.SettingsTranslatedTextsTest.Companion.setLanguage
import com.github.dm17ryk.smartaikeyboard.settings.SettingsTranslatedTextsTest.English
import com.github.dm17ryk.smartaikeyboard.translate.FunTargets
import com.github.dm17ryk.smartaikeyboard.translate.PictureArt
import com.github.dm17ryk.smartaikeyboard.ui.BarNote
import com.github.dm17ryk.smartaikeyboard.ui.ButtonBar
import com.github.dm17ryk.smartaikeyboard.ui.ClipboardPanelView
import com.github.dm17ryk.smartaikeyboard.ui.EditPanelView
import com.github.dm17ryk.smartaikeyboard.ui.EmojiPanelView
import com.github.dm17ryk.smartaikeyboard.ui.OneHandedStrip
import com.github.dm17ryk.smartaikeyboard.ui.PanelControl
import com.github.dm17ryk.smartaikeyboard.ui.PictureArtPanelView
import com.github.dm17ryk.smartaikeyboard.ui.StylePanelView
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import com.github.dm17ryk.smartaikeyboard.ui.ToolbarView
import com.github.dm17ryk.smartaikeyboard.ui.ToolsPanelView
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
        "suggestions" to SuggestionStripView(app).apply { showEmoji("🌹") },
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
    fun `a note in the bottom bar is read whole`() {
        val cut = (listOf("en") + LANGUAGES).flatMap { language ->
            setLanguage(language)
            val clipboard = ClipboardPanelView(app).apply { setItems(listOf(ClipItem("1234", 0)), "") } // Clear takes its room
            val tools = ToolsPanelView(app)
            val edit = EditPanelView(app)
            val byTool = listOf(R.string.tools_on_bar, R.string.tools_off_bar, R.string.tools_pinned_left_out)
            listOf(R.string.clip_how_to, R.string.incognito_clip_note, R.string.clip_cleared)
                .mapNotNull { cutNote(clipboard, app.getString(it)) { text -> clipboard.showNote(text) } } +
                listOf(R.string.tools_how_to, R.string.tools_bar_full, R.string.incognito_on_note, R.string.incognito_off_note, R.string.lens_tool_on, R.string.lens_tool_off)
                    .mapNotNull { cutNote(tools, app.getString(it)) { text -> tools.showNote(text) } } +
                Tool.entries.flatMap { tool -> byTool.map { app.getString(it, tool.title(app)) } }
                    .mapNotNull { cutNote(tools, it) { text -> tools.showNote(text) } } +
                listOf(false to R.string.edit_how_to, true to R.string.edit_selecting)
                    .mapNotNull { (on, text) -> cutNote(edit, app.getString(text)) { edit.setSelecting(on) } }
        }
        assertEquals(emptyList<String>(), cut)
    }

    /** [text] when [panel], told to [show] it, cuts its end off; null when it is whole. */
    private fun cutNote(panel: View, text: String, show: (String) -> Unit): String? {
        show(text)
        lay(panel)
        val note = descendants(panel).filterIsInstance<BarNote>().single()
        assertEquals(text, note.text.toString())
        val lines = note.layout
        val last = lines.lineCount - 1
        return text.takeIf { lines.getEllipsisCount(last) > 0 || lines.getLineEnd(last) < text.length }
    }

    private fun lay(panel: View) {
        val density = app.resources.displayMetrics.density
        val width = (360 * density).toInt()
        val height = (260 * density).toInt()
        panel.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        panel.layout(0, 0, width, height)
    }
}
