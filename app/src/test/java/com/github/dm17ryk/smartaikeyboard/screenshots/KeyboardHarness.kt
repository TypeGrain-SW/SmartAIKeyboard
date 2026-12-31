package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.graphics.Color
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.Emoticons
import com.github.dm17ryk.smartaikeyboard.ime.AppLanguages
import com.github.dm17ryk.smartaikeyboard.ime.ClipHistory
import com.github.dm17ryk.smartaikeyboard.ime.ClipItem
import com.github.dm17ryk.smartaikeyboard.ime.ClipStore
import com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardMode
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardModes
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.ime.ScreenTurn
import com.github.dm17ryk.smartaikeyboard.ime.PictureInbox
import com.github.dm17ryk.smartaikeyboard.ime.RecentInstructions
import com.github.dm17ryk.smartaikeyboard.ime.StylePanelController
import com.github.dm17ryk.smartaikeyboard.ime.TranslatePanelController
import com.github.dm17ryk.smartaikeyboard.ime.languageName
import com.github.dm17ryk.smartaikeyboard.ime.packsLabel
import com.github.dm17ryk.smartaikeyboard.ime.panelText
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.translate.Luma
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.ToolbarView
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.android.controller.ServiceController

/**
 * The real keyboard (#261) without a phone: Robolectric starts [LlmKeyboardService], which builds its
 * input view as on a phone, and the view is shown at the bottom of an empty window as wide as the
 * screen, where the input method window puts it. Above it, a plain color stands for the app.
 *
 * Pages and panels open through the service's own private methods (found by name, so a renamed
 * method fails here with its name): a test has no editor connection to send the keys' taps through.
 *
 * [close] ends the field and destroys the service and the window, as the system does, so the
 * service's worker threads (suggestions, dictionary loading) stop after each image: use it in `use`.
 */
class KeyboardHarness(private val look: Look) : AutoCloseable {
    private var serviceController: ServiceController<LlmKeyboardService>? = null
    private var windowController: ActivityController<Activity>? = null
    private var inputStarted = false
    /** The text field [start] opened the keyboard in. */
    private var editorInfo: EditorInfo? = null

    lateinit var service: LlmKeyboardService
        private set
    lateinit var window: Activity
        private set
    /** The input view: one-handed strip, toolbar and keys. */
    lateinit var input: View
        private set

    /** Where the keys are built, or a panel shown in their place. */
    val keysContainer: LinearLayout get() = input.findViewById(R.id.keyboard_container)

    /** Starts the keyboard in a text field of [app] (a package name), in [language] (a layout code such as "en"). */
    fun start(language: String, oneHanded: OneHandedMode = OneHandedMode.OFF, app: String = NOTES_APP, mode: KeyboardMode = KeyboardModes.of(oneHanded)) {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // The language a new field opens in: the one used last (#147).
        AppLanguages.of(context).remember(null, language)
        ScreenTurn.entries.forEach { TypingPrefs(context).setKeyboardMode(it, mode) }

        val keyboardService = Robolectric.buildService(LlmKeyboardService::class.java)
        serviceController = keyboardService
        service = keyboardService.create().get()
        input = service.onCreateInputView()
        val host = Robolectric.buildActivity(Activity::class.java)
        windowController = host
        window = host.setup().get()
        val screen = FrameLayout(window).apply { setBackgroundColor(if (look.dark) APP_DARK else APP_LIGHT) }
        screen.addView(input, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        window.setContentView(screen)
        idle()

        val field = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            packageName = app
        }
        editorInfo = field
        inputStarted = true
        service.onStartInput(field, false)
        service.onStartInputView(field, false)
        idle()
        check(keysContainer.childCount > 0) { "no keys were built" }
    }

    /**
     * Ends the field, destroys the service (its onDestroy stops its executors and listeners) and the
     * window, whatever [start] got to. Every step runs even when one before it fails.
     */
    override fun close() {
        val steps = listOfNotNull(
            if (inputStarted) ({ service.onFinishInputView(true); service.onFinishInput() }) else null,
            serviceController?.let { c -> { c.destroy(); Unit } },
            windowController?.let { c -> { c.close() } },
            { idle() },
            if (clipStoreSet) ({ resetClipStore(); clipStoreSet = false }) else null,
        )
        var failure: Throwable? = null
        for (step in steps) {
            try {
                step()
            } catch (e: Throwable) {
                failure?.addSuppressed(e) ?: run { failure = e }
            }
        }
        serviceController = null
        windowController = null
        inputStarted = false
        failure?.let { throw it }
    }

    /**
     * The system destroys the keyboard while its field is still open (#400). The framework's onDestroy
     * then ends the field itself: onFinishInputView, then onFinishInput, inside onDestroy. It does so only
     * when its own flags say the field and its view were started; doStartInput and showWindow set them on
     * a phone, but the harness calls onStartInput and onStartInputView itself, so they are set here.
     */
    fun destroyInField() {
        val controller = serviceController ?: error("start the keyboard first")
        listOf("mInputStarted", "mInputViewStarted").forEach { name ->
            android.inputmethodservice.InputMethodService::class.java.getDeclaredField(name)
                .apply { isAccessible = true }.setBoolean(service, true)
        }
        // Ended by the destroy, as on a phone: close must not end it again, nor destroy twice.
        inputStarted = false
        serviceController = null
        controller.destroy()
    }

    /**
     * Starts the keyboard as a phone does on its first show after the keyboard's process starts (#286),
     * in the order of InputMethodService.showWindow: the field starts, the input view is created into the
     * window while that window is still hidden (it was added invisible when the service got its window
     * token), the input view starts, onWindowShown runs, and only then does the window become visible.
     * Nothing is drawn before onWindowShown.
     *
     * [loseFirstFrame] takes the input view out of the window and puts it back right after onWindowShown,
     * before anything is drawn: whatever was waiting for the view's first frame (a one-shot pre-draw
     * listener, which removes itself when its view leaves the window) never hears of it.
     */
    fun startCold(language: String, loseFirstFrame: Boolean = false) {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        AppLanguages.of(app).remember(null, language)
        ScreenTurn.entries.forEach { TypingPrefs(app).setKeyboardMode(it, KeyboardMode.STANDARD) }

        val keyboardService = Robolectric.buildService(LlmKeyboardService::class.java)
        serviceController = keyboardService
        service = keyboardService.create().get()
        val host = Robolectric.buildActivity(Activity::class.java)
        windowController = host
        window = host.setup().get()
        val screen = FrameLayout(window).apply {
            setBackgroundColor(if (look.dark) APP_DARK else APP_LIGHT)
            visibility = View.INVISIBLE
        }
        window.setContentView(screen)

        val field = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            packageName = "org.telegram.messenger"
        }
        editorInfo = field
        inputStarted = true
        service.onStartInput(field, false)
        input = service.onCreateInputView()
        val bottom = FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM)
        screen.addView(input, bottom)
        service.onStartInputView(field, false)
        service.onWindowShown()
        if (loseFirstFrame) {
            screen.removeView(input)
            screen.addView(input, bottom)
        }
        screen.visibility = View.VISIBLE
    }

    /**
     * The app restarts its field while the keyboard stays shown (#331), as Instagram or Telegram do: the
     * input view restarts, and the app asks for the keyboard again, which calls onWindowShown again
     * (InputMethodService.showWindow calls it on every show request, also while shown).
     */
    fun restartField() {
        val field = editorInfo ?: error("start the keyboard first")
        service.onStartInputView(field, true)
        service.onWindowShown()
    }

    /** The keyboard hidden and opened again in the same field, as a phone does it. */
    fun hideAndShow() {
        val field = editorInfo ?: error("start the keyboard first")
        service.onWindowHidden()
        service.onFinishInputView(false)
        service.onStartInputView(field, false)
        service.onWindowShown()
    }

    /** The keys view of the service ([DynamicKeyboardView]): its entrance and stall log. */
    val keyboardView: DynamicKeyboardView get() = field("dyn") as DynamicKeyboardView

    /** The digits page ("123"). */
    fun showDigits() = showMode("NUM")

    /** The symbols page ("{&="). */
    fun showSymbols() = showMode("SYM")

    /** The number field's digit pad (#146). */
    fun showPad() = showMode("PAD")

    /** The letters page again, after another page. */
    fun showLetters() = showMode("ALPHA")

    /** The next language, as a swipe on the space bar switches to it; the page of keys stays. */
    fun swipeToNextLanguage() {
        call("switchLang", 1)
        idle()
    }

    /** The emoji panel, once the emoji list has loaded (off the main thread). */
    fun openEmoji() {
        idleUntil("the emoji list") { field("emojiGroups") != null }
        call("openEmoji")
        idle()
    }

    /** Every tool as a tile (the toolbar's grid button). */
    fun openTools() {
        call("openTools")
        idle()
    }

    /** The tool row (#160): X, the pinned tools, More and Hide, as the toolbar's grid button shows it. */
    fun openToolRow() {
        val found = ArrayList<View>()
        input.findViewsWithText(found, service.getString(R.string.toolbar_show_desc), View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        val grid = found.singleOrNull() ?: error("no grid button (toolbar_show_desc) on the toolbar: update the screenshot harness")
        grid.performClick()
        idle()
    }

    /**
     * The clipboard panel (#22) with [clips] as its cards, newest first; the first [pinned] of them are
     * pinned. The history is the app's own singleton: it is started afresh here and again in [close], so
     * no other test sees these cards.
     */
    fun openClipboard(clips: List<String>, pinned: Int = 0) {
        resetClipStore()
        clipStoreSet = true
        val now = System.currentTimeMillis()
        ClipStore.update(service) { _ ->
            var items = emptyList<ClipItem>()
            // Added oldest first, so the first of [clips] is the newest card.
            clips.asReversed().forEachIndexed { i, text -> items = ClipHistory.add(items, text, now - (clips.size - i) * 1000L) }
            clips.take(pinned).fold(items) { acc, text -> ClipHistory.setPin(acc, text, true, now) }
        }
        useTool(Tool.CLIPBOARD)
    }

    /** Clears the clipboard history object the app keeps between tests (it outlives a service). */
    private fun resetClipStore() {
        ClipStore::class.java.getDeclaredField("book").apply { isAccessible = true }.set(null, null)
    }

    private var clipStoreSet = false

    /** A tool, as its tile or toolbar button does it. */
    fun useTool(tool: Tool) {
        call("useTool", tool)
        idle()
    }

    /** The bar above the keys. */
    val toolbar: ToolbarView get() = field("toolbar") as ToolbarView

    /** The suggestion strip; on the bar only while it shows suggestions. */
    val strip: View get() = field("strip") as View

    /** A word is being typed: the bar shows the suggestions, as the service sets it for a composing word. */
    fun showTyping() {
        toolbar.setTyping(true)
        idle()
    }

    /**
     * A tap on a one-tap tool (#289), as its button on the tool row does it. The tool needs the field's
     * EditorInfo, which the system sets before onStartInput: the harness calls onStartInput itself, so
     * it is set here, for this call only.
     */
    fun quickFix(tool: Tool) {
        setEditorInfo()
        call("quickFix", tool)
        idle()
    }

    /**
     * The Fix & style panel (#133) with "Your own" chosen (#328), as it opens when it was chosen last: the
     * field asking what to do with the text, and [recent] instructions as chips. The panel needs the
     * field's EditorInfo, as [quickFix] does.
     */
    fun openStyleOwn(recent: List<String>) {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        app.getSharedPreferences(StylePanelController.PREFS, android.content.Context.MODE_PRIVATE).edit()
            .putString(StylePanelController.KEY_STYLE, StylePanelController.OWN)
            .commit()
        app.getSharedPreferences(StylePanelController.OWN_PREFS, android.content.Context.MODE_PRIVATE).edit()
            .putString(StylePanelController.KEY_OWN_RECENT, RecentInstructions.format(recent))
            .commit()
        setEditorInfo()
        call("openStyle")
        idle()
    }

    /** The Fix & style panel (#133) with [answer] and [status] shown as after a run, so Report is there (#676). */
    fun openStyleAnswer(answer: String, status: String) {
        setEditorInfo()
        call("openStyle")
        val panel = (field("stylePanel") as StylePanelController).view
        panel.showAnswer(answer)
        panel.showStatus(status)
        panel.setActions(running = false, actionLabel = service.getString(R.string.undo_menu_rewrite), canApply = true, canUndo = true)
        panel.setReportable(true)
        idle()
    }

    /** The Fix & style panel after a model that did not load (#883): why and what to do, on its status lines. */
    fun openStyleFailed() {
        setEditorInfo()
        call("openStyle")
        val panel = (field("stylePanel") as StylePanelController).view
        panel.showStatus(LlmFailure.notLoaded("").panelText(service))
        idle()
    }

    /** The Translate panel (#149) asking for the language packs of English to Russian (#883). */
    fun openTranslateNeedsPack() {
        setEditorInfo()
        call("openTranslate")
        val panel = (field("translatePanel") as TranslatePanelController).view
        val russian = languageName(service, "ru")
        panel.showAnswer(service.getString(R.string.panel_needs_pack, languageName(service, "en"), russian, russian), hint = true)
        panel.showDownload(packsLabel(service, listOf("ru")), wifiOnly = true, downloading = false)
        panel.showStatus(service.getString(R.string.panel_download_waiting))
        idle()
    }

    /** The field's EditorInfo, which the system sets before onStartInput; the harness calls that itself. */
    private fun setEditorInfo() {
        val info = android.inputmethodservice.InputMethodService::class.java
            .getDeclaredField("mInputEditorInfo").apply { isAccessible = true }
        if (info.get(service) == null) info.set(service, editorInfo)
    }

    /** The strip offering [offer] (#288), as the service shows it for the text before the cursor. */
    fun showSwapOffer(offer: Emoticons.Offer) {
        (field("toolbar") as ToolbarView).setTyping(true)
        call("renderSwapOffer", "", offer)
        idle()
    }

    /**
     * Opens the Picture to art panel with [picture], as when a picked picture comes back to the field's
     * app ([PictureInbox]); its choices start as that app's defaults.
     */
    fun openPictureArt(picture: Luma) {
        val app = editorInfo?.packageName
        PictureInbox.expect(app)
        PictureInbox.deliver(picture, SystemClock.elapsedRealtime())
        call("openPictureIfWaiting", editorInfo ?: error("start the keyboard first"))
        idle()
    }

    private fun showMode(name: String) {
        val mode = LlmKeyboardService::class.java.getDeclaredField("mode").apply { isAccessible = true }
        val value = mode.type.enumConstants.first { (it as Enum<*>).name == name }
        mode.set(service, value)
        call("rerender")
        idle()
    }

    private fun field(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any) {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments: update the screenshot harness")
        method.isAccessible = true
        method.invoke(service, *args)
    }

    companion object {
        /** The app behind the keyboard: plain, so the keyboard's own edges show. */
        /** The app of the field [start] opens by default. */
        const val NOTES_APP = "com.example.notes"
        private val APP_LIGHT = Color.rgb(0xEE, 0xEE, 0xEE)
        private val APP_DARK = Color.rgb(0x20, 0x20, 0x20)
    }
}
