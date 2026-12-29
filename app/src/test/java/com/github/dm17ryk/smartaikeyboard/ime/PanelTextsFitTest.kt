package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.StylePanelView
import com.github.dm17ryk.smartaikeyboard.ui.ToolbarView
import com.github.dm17ryk.smartaikeyboard.ui.TranslatePanelView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * The AI panels' messages are read whole on a phone 360dp wide, in each language and with a large font
 * (#883): what to do next stands at their end, so a message cut short does not say it.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PanelTextsFitTest(private val language: String, private val fontScale: Float) {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun dp(v: Int) = (context.resources.displayMetrics.density * v).toInt()

    @Before
    fun phone() {
        RuntimeEnvironment.setQualifiers("$language-w${WIDTH}dp-h800dp-xxhdpi")
        RuntimeEnvironment.setFontScale(fontScale)
        Locale.setDefault(Locale.forLanguageTag(if (language == "iw") "he-IL" else language))
    }

    @Test
    fun `the Style panel shows every message whole, its buttons in place`() {
        val panel = StylePanelView(context)
        panel.showOwn("make it shorter", listOf("turn into a haiku"))
        panel.setActions(running = false, actionLabel = "Rewrite", canApply = true, canUndo = true)
        val problems = messages().flatMap { message ->
            panel.showStatus(message)
            lay(panel, PANEL)
            whole(panel, message) + inside(panel, "Rewrite")
        }
        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `the Translate panel shows every message whole, its buttons in place`() {
        val panel = TranslatePanelView(context)
        panel.showSource("text ".repeat(60), hint = false)
        panel.setActions(running = false, canCopy = true, canUse = true)
        val problems = messages().flatMap { message ->
            panel.showStatus(message)
            lay(panel, PANEL)
            whole(panel, message) + inside(panel, context.getString(R.string.translate_use))
        }
        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `Quick fix says how it failed on the toolbar's one line`() {
        val engines = LlmFailure.Kind.entries.map { FakeEngine(LlmFailure(it, "engine").panelText(context)) } + FakeEngine(null)
        val problems = engines.flatMap { engine ->
            var notice = ""
            val host = Host { notice = it ?: notice }
            QuickFixController(context, host, engine).tap(Tool.FIX_ERRORS, "en")
            val toolbar = ToolbarView(context)
            toolbar.showNotice(notice, notice)
            lay(toolbar, TOOLBAR)
            whole(toolbar, notice)
        }
        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `the download row's buttons are whole next to the Wi-Fi switch`() {
        val panel = TranslatePanelView(context)
        val packs = packsLabel(context, listOf("ru", "he"))
        panel.showDownload(packs, wifiOnly = true, downloading = false)
        lay(panel, PANEL)
        val problems = whole(panel, packs)
        val settings = context.getString(R.string.panel_open_ai)
        panel.showDownload(settings, wifiOnly = null, downloading = false)
        lay(panel, PANEL)
        assertEquals(emptyList<String>(), problems + whole(panel, settings))
    }

    @Test
    fun `the packs' button names each language and the size of all`() {
        val expected = when (language) {
            "ru" -> listOf("Скачать: русский (около 30 МБ)", "Скачать: русский и иврит (около 60 МБ)")
            "iw" -> listOf("הורדה: רוסית (בערך 30 MB)", "הורדה: רוסית ועברית (בערך 60 MB)")
            else -> listOf("Download Russian (about 30 MB)", "Download Russian and Hebrew (about 60 MB)")
        }
        assertEquals(expected, listOf(packsLabel(context, listOf("ru")), packsLabel(context, listOf("ru", "he"))))
    }

    /** Draw me always runs the keyboard's own model: another one picked in Settings changes nothing there. */
    @Test
    fun `Draw me never advises another model`() {
        val page = context.getString(R.string.page_ai) // the page's own title, which the messages name (#185)
        assertTrue(page in LlmFailure(LlmFailure.Kind.NOT_LOADED, "engine").panelText(context))
        val advised = LlmFailure.Kind.entries.map { LlmFailure(it, "engine").drawMeText(context) }.filter { page in it }
        assertEquals(emptyList<String>(), advised)
    }

    /** What the panels' status line says when a run gives no answer, and the longest of its other notes. */
    private fun messages(): List<String> =
        LlmFailure.Kind.entries.map { LlmFailure(it, "engine").panelText(context) } +
            fallbackText(context, OWN_MODEL, LlmFailure(LlmFailure.Kind.NOT_LOADED, "engine")) +
            listOf(
                R.string.ai_error_hot, R.string.panel_replaced_nothing, R.string.panel_nothing_put_copy, R.string.panel_no_pack,
                R.string.panel_download_failed, R.string.panel_download_waiting,
            ).map { context.getString(it) }

    private fun lay(view: View, heightDp: Int) {
        view.measure(MeasureSpec.makeMeasureSpec(dp(WIDTH), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(heightDp), MeasureSpec.EXACTLY))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    /** Why [text] cannot be read whole in [root]: empty when it can. */
    private fun whole(root: View, text: String): List<String> {
        val view = descendants(root).filterIsInstance<TextView>().firstOrNull { it.text.toString() == text && it.isShownIn(root) }
            ?: return listOf("not shown: $text")
        val lines = view.layout
        val cut = (0 until lines.lineCount).any { lines.getEllipsisCount(it) > 0 }
        val high = lines.height > view.height - view.paddingTop - view.paddingBottom
        return if (cut || high || lines.lineCount > view.maxLines) listOf("cut off: $text") else emptyList()
    }

    /** The button [label] is whole inside [panel], not pushed out of it. */
    private fun inside(panel: View, label: String): List<String> {
        val button = descendants(panel).filterIsInstance<TextView>().first { it.text.toString() == label }
        var bottom = button.height
        var v: View = button
        while (v !== panel) {
            bottom += v.top
            v = v.parent as View
        }
        return if (button.height >= dp(MIN_BUTTON) && bottom <= panel.height) emptyList() else listOf("$label is out of the panel")
    }

    private fun View.isShownIn(root: View): Boolean {
        var v: View = this
        while (true) {
            if (v.visibility != View.VISIBLE) return false
            if (v === root) return true
            v = v.parent as? ViewGroup ?: return false
        }
    }

    /** A run that fails at once with [message], or finds the phone too hot (null). */
    private class FakeEngine(private val message: String?) : StyleEngine {
        override val model = ModelEntry.DEFAULT
        override val modelReady = true
        override fun isCurrent(run: Int) = true
        override fun start(style: Style, into: String?, text: String, listener: LlmClient.Listener, tool: String?): Int? {
            listener.onError(message ?: return null)
            return 1
        }
        override fun startOwn(instruction: String, into: String?, text: String, listener: LlmClient.Listener): Int? = null
        override fun stop() = Unit
        override fun status(callback: (LlmClient.Status) -> Unit) = Unit
        override fun keyboardHidden() = Unit
        override fun destroy() = Unit
    }

    private inner class Host(private val onNotice: (String?) -> Unit) : QuickFixController.Host {
        override val inputConnection = object : BaseInputConnection(View(context), false) {
            override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence = TEXT.takeLast(n)
            override fun getSelectedText(flags: Int): CharSequence? = null
            override fun getTextAfterCursor(n: Int, flags: Int): CharSequence = ""
        }
        override val selStart = TEXT.length
        override val selEnd = TEXT.length
        override val multiLine = false
        override val remembers = true
        override fun finishWord() = Unit
        override fun openAiSettings() = Unit
        override fun showNotice(text: String?, description: String?) = onNotice(text)
        override fun runningChanged(tool: Tool?) = Unit
    }

    companion object {
        private const val TEXT = "This are a test"
        /** A normal phone's width, and the least height the panels get on it, in dp. */
        private const val WIDTH = 360
        private const val PANEL = 260
        private const val TOOLBAR = 44
        private const val MIN_BUTTON = 40

        /** A user's model with a long name, as the catalogue shows it. */
        private val OWN_MODEL = ModelEntry.DEFAULT.copy(id = "user-1", name = "Qwen3 30B A3B Instruct Abliterated · Q4_K_M", source = "file")

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} x{1}")
        fun cases(): List<Array<Any>> = listOf("en", "ru", "iw").flatMap { l -> listOf(1f, 1.3f).map { arrayOf<Any>(l, it) } }
    }
}
