package com.github.dm17ryk.smartaikeyboard.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.ViewModelProvider
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.feedback.AiResult
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.launcher.LauncherIcon
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.llm.ModelImporter
import com.github.dm17ryk.smartaikeyboard.ui.AppIconColors
import com.github.dm17ryk.smartaikeyboard.sound.PartPlayer
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.WordFitText
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropPhoto
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropRenderer
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import java.lang.ref.WeakReference

/**
 * The app's only screen: a home list of settings categories, each opening its own page (built by
 * [buildPage]). Pages about the look and feel keep a live keyboard pinned at the bottom, like the
 * real one, or at the top (Keys, Lights), so every change shows at once while the options scroll. Changes are saved
 * immediately and the keyboard picks them up the next time it opens.
 */
class SettingsActivity : AppCompatActivity(), SettingsHost {

    override val activity: AppCompatActivity get() = this
    override var style = KeyboardStyle()
        private set

    private lateinit var back: TextView
    /** The app's launcher icon before the title on the home list (#433); hidden on the other pages. */
    private lateinit var homeIcon: ImageView
    private lateinit var heading: WordFitText
    /** The open page's header buttons ([PageContent.actions]), at the header's end side. */
    private lateinit var actions: LinearLayout
    private lateinit var scroll: PageScrollView
    private lateinit var preview: LinearLayout
    /** The language whose letters the live keyboard shows ([PageContent.previewLetters]); null is English. */
    private var previewLetters: KeyboardLanguage? = null
    /** The open page's own buttons at the bottom of the screen ([PageContent.footer]); empty on most pages. */
    private lateinit var footer: FrameLayout
    // A skin picked here shows at once; its deck's texture follows when rendered (#622).
    private val previewKeyboard by lazy { DynamicKeyboardView(this, decksInBackground = true) { } }
    private val appIconColors by lazy { AppIconColors(this) }

    /** The open category; null is the home list. With [SettingsPage.parent], this is the back stack. */
    private var page: SettingsPage? = null
    private var content: PageContent? = null
    private var homeScrollY = 0
    /** False until the first start: a page just built has already looked at what it shows. */
    private var started = false

    private val backToHome = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = goBack()
    }

    /** The wizard (#1180) was opened by itself from the home list: leaving it goes home, not to About, where it is opened from later. */
    private var stepFromHome = false

    /** The wizard was left on this visit: it does not open by itself again until the screen was closed or in the background. */
    private var wizardLeft = false

    /** While Android's list of keyboards is open over the wizard (#1180). */
    private val keyboardWatch by lazy { KeyboardWatch(this, { FirstRunHelp.keyboardEnabled(this) }, ::comeBack) }
    private var focused = false
    private val pickAgain = Runnable { if (pickerWanted()) FirstRunHelp.showPicker(this) }

    /** The page the feedback form (#278) was opened from, Help & feedback or its help page: Back from the form returns there. */
    private var feedbackFrom: SettingsPage? = null

    /** The feedback form was opened from the home list's Feedback row (#116): Back returns to the list. */
    private var feedbackFromHome = false

    /** What is typed in the search on the home list (#60), and where its results led. */
    private val search by lazy { ViewModelProvider(this)[SettingsSearch::class.java] }

    /** Back from a page to the page it was opened from, or to the home list. */
    private fun goBack() {
        if (page == null || page == search.opened) {
            // From a result back to the results; from the results to the usual list.
            if (page == null && !search.aside) search.text = ""
            if (page == null) scroll.scrollTo(0, 0)
            search.aside = false
            show(null)
            return
        }
        // Through the wizard's pages (#1180) as they came; from the one this visit began on, out of it.
        if (page == SettingsPage.WIZARD) {
            // From the boxes under Choose first back to the three cards.
            if (WizardUi.closeChoose()) return show(SettingsPage.WIZARD)
            val previous = WizardUi.previous ?: return closeWizard()
            WizardUi.go(previous)
            show(SettingsPage.WIZARD)
            return
        }
        // From the sounds cut out of a file back to its part (#702); a recording's part is not on the way.
        if (page == SettingsPage.SOUND_CUT && MySounds.part?.source?.filtered == false) {
            show(SettingsPage.SOUND_PART)
            return
        }
        // A report opened from the keyboard (#676): Back, or Done after sending it, returns to the app typed in.
        if (page == SettingsPage.FEEDBACK && feedbackFrom == null && !feedbackFromHome && intent.getBooleanExtra(EXTRA_BACK_TO_APP, false)) {
            finish()
            return
        }
        // Asked for from the keyboard's voice panel (#948): back to the app typed in, agreed or not.
        if (page == SettingsPage.VOICE_CONSENT && intent.getBooleanExtra(EXTRA_BACK_TO_APP, false)) {
            finish()
            return
        }
        show(backFrom(page, stepFromHome, feedbackFrom, feedbackFromHome))
    }

    /** The wizard (#1180) is done, or left with Back: then what it asks waits for the next start. Turns nothing on. */
    override fun closeWizard() {
        if (page != SettingsPage.WIZARD) return
        FirstRunHelp.wizard(this).leave()
        wizardLeft = true
        keyboardWatch.stop()
        scroll.hideKeyboard()
        show(backFrom(page, stepFromHome, feedbackFrom = null))
    }

    override fun open(page: SettingsPage) = show(page)

    /**
     * Opens [page], then, once it is laid out, scrolls to the setting labelled [label], rings it and gives
     * it the accessibility focus ([spotlight]). The setting is found by its label ([findSetting]); a build
     * without it (no crash relay) just shows the page.
     */
    override fun openAt(page: SettingsPage, label: String?) {
        show(page)
        if (label != null) pointOut { it.findSetting(label) }
    }

    /** The setting itself, or while the page does not show it, what brings it ([SearchEntry.within]). */
    override fun openFound(entry: SearchEntry) {
        scroll.hideKeyboard()
        if (entry.page == null) search.aside = true
        show(entry.page)
        if (entry.page != null) search.opened = entry.page
        if (entry.wholePage) return
        pointOut(brief = true) { root ->
            root.findShown(entry.title(this)) ?: if (entry.within != 0) root.findShown(getString(entry.within)) else null
        }
    }

    override fun searchChanged() {
        backToHome.isEnabled = page != null || search.active
    }

    private fun pointOut(brief: Boolean = false, find: (View) -> View?) {
        val root = content?.root ?: return
        // After show()'s own scroll to the top, which is posted before this.
        root.doOnLayout {
            scroll.post {
                if (content?.root !== root) return@post // another page opened meanwhile
                find(root)?.let { spotlight(scroll, it, brief) { find(root) } }
            }
        }
    }

    /**
     * The wizard (#1180) opens by itself when the home list is on screen and the first start is not over
     * ([FirstWizard]). While it is open it looks again whether the keyboard is on: the system's keyboard
     * picker is a dialog over this window, so only the focus tells that it closed.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focused = hasFocus
        if (!hasFocus) {
            scroll.removeCallbacks(pickAgain) // the picker came
            return
        }
        keyboardWatch.stop() // back already, by itself or not
        noteKeyboardOn()
        content?.onFocus?.invoke()
        if (page == SettingsPage.WIZARD) {
            content?.onStart?.invoke()
            scroll.postDelayed(::offerPicker, PICKER_AFTER_MS)
        }
        if (page != null || wizardLeft) return
        val start = FirstRunHelp.wizardStart(this) ?: return
        WizardUi.open(start)
        show(SettingsPage.WIZARD)
        stepFromHome = true
    }

    /**
     * Opened for a result, not for its answer: so this screen may close it again ([comeBack]), and it stays in this
     * task, which Android asks for to let this screen come to the front from the background.
     */
    @Suppress("DEPRECATION")
    override fun turnKeyboardOn() {
        WizardUi.pickerDue = true
        openKeyboardList { startActivityForResult(it, REQUEST_KEYBOARD_LIST) }
        keyboardWatch.start()
    }

    /**
     * The keyboard was turned on: Android's list closes, and with it whatever it opened on top. Where a phone allows
     * neither, Back leads here as ever.
     */
    private fun comeBack() {
        if (isFinishing || isDestroyed || page != SettingsPage.WIZARD) return
        try {
            finishActivity(REQUEST_KEYBOARD_LIST)
            startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (e: RuntimeException) {
            Log.w("Settings", "cannot come back from the list of keyboards", e)
        }
    }

    /**
     * Turned on but not chosen yet: Android's picker opens by itself, once. Android ignores the call without a word
     * until it knows of this window's focus, so it is made a moment later, and [pickAgain] when the focus never left.
     */
    private fun offerPicker() {
        if (!WizardUi.pickerDue || !pickerWanted()) return
        WizardUi.pickerDue = false
        scroll.postDelayed(pickAgain, PICKER_AGAIN_MS)
        FirstRunHelp.showPicker(this)
    }

    private fun pickerWanted(): Boolean =
        !isDestroyed && focused && page == SettingsPage.WIZARD && WizardUi.page == WizardPage.KEYBOARD &&
            FirstRunHelp.keyboardEnabled(this) && !FirstRunHelp.keyboardReady(this)

    override fun reload() {
        style = StylePrefs.load(this)
        // A restored backup or a settings reset may have changed the icon setting or the theme (#183).
        LauncherIcon.sync(this, style)
        renderPreview()
        show(page)
    }

    /** The system photo picker (#163): no gallery permission, the user hands over one picture. */
    private val photoPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) importPhoto(uri)
    }

    override fun pickPhoto() {
        photoPicker.launch(PickVisualMediaRequest.Builder().setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly).build())
    }

    /**
     * The system file picker (#327): the user hands over one file (ACTION_OPEN_DOCUMENT, no storage
     * permission). Any type: providers rarely know a .gguf file's type; its header is checked instead.
     */
    private val modelPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !ModelImporter.start(this, uri)) {
            Toast.makeText(this, R.string.activity_model_busy, Toast.LENGTH_LONG).show()
        }
    }

    override fun pickModelFile() {
        modelPicker.launch(arrayOf("*/*"))
    }

    /**
     * Where a backup file goes (#58): the system's save dialog (ACTION_CREATE_DOCUMENT, no storage
     * permission). A file without a password is a zip; one with a password is not, so it gets its own type.
     */
    private val backupSaver = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        BackupFlow.saveTo(this, uri)
    }
    private val encryptedBackupSaver = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        BackupFlow.saveTo(this, uri)
    }

    override fun saveBackupFile(name: String, encrypted: Boolean) {
        (if (encrypted) encryptedBackupSaver else backupSaver).launch(name)
    }

    /** A backup to restore (#58), picked with ACTION_OPEN_DOCUMENT; any type, as providers name it as they like. */
    private val backupOpener = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        BackupFlow.restoreFrom(this, uri)
    }

    override fun openBackupFile() {
        backupOpener.launch(arrayOf("*/*"))
    }

    /** Android 13+ shows a download's notification only with this permission (#327); asked once per screen. */
    private val notificationAsk = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private var askedForNotifications = false

    override fun askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || askedForNotifications) return
        askedForNotifications = true
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationAsk.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /**
     * A sound or video file (#701) for the user's own key sounds (#542): ACTION_OPEN_DOCUMENT, no storage permission; it is
     * opened off the main thread ([MySounds.importFile]), then its part is chosen (#702).
     */
    private val soundFilePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) MySounds.importFile(this, uri)
    }

    override fun pickSoundFile() {
        soundFilePicker.launch(arrayOf("audio/*", "video/*"))
    }

    /** The microphone (#542): asked for only when the user taps Record on My sounds. */
    private var micAnswer: ((Boolean) -> Unit)? = null
    private val micAsk = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micAnswer?.invoke(granted)
        micAnswer = null
    }

    override fun askForMicrophone(onResult: (Boolean) -> Unit) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            onResult(true)
            return
        }
        micAnswer = onResult
        micAsk.launch(Manifest.permission.RECORD_AUDIO)
    }

    /**
     * Copies the picked photo into the app's own files off the main thread, then puts it behind the
     * keys. The result does not depend on this screen: turning the phone recreates it meanwhile.
     */
    private fun importPhoto(uri: Uri) {
        val app = applicationContext
        BackdropRenderer.work({ BackdropPhoto.save(app, uri) }) { saved -> photoImported(app, saved) }
    }

    /** Shows a style that was saved without this screen (a photo imported across a rotation). */
    private fun showSaved(saved: KeyboardStyle) {
        style = saved
        renderPreview()
        content?.onStyle?.invoke(style)
    }

    /** The AI result whose report this screen shows (#676); its text is dropped when the screen closes for good. */
    private var reported: AiResult? = null

    override fun onDestroy() {
        keyboardWatch.stop()
        if (shown?.get() === this) shown = null
        // Not on a rotation: the next screen shows the same report.
        if (isFinishing) FeedbackDraft.leaveReport(reported)
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugLog.ensureInit(this) // the keyboard service may not have started in this process yet
        style = StylePrefs.load(this)
        shown = WeakReference(this)
        setContentView(buildScreen())
        StatusBarIcons.fit(this)
        onBackPressedDispatcher.addCallback(this, backToHome)
        renderPreview()
        val landing = Landing.of(intent.getStringExtra(EXTRA_PAGE), intent.getStringExtra(EXTRA_HIGHLIGHT), CrashRelay.available)
        val highlight = landing.highlight
        if (savedInstanceState == null && highlight != null) {
            openAt(highlight)
        } else {
            feedbackFrom = SettingsPage.byName(savedInstanceState?.getString(KEY_FEEDBACK_FROM))
            feedbackFromHome = savedInstanceState?.getBoolean(KEY_FEEDBACK_FROM_HOME) == true
            LanguagesUi.restore(savedInstanceState)
            WizardUi.restore(savedInstanceState)
            show(CatalogUi.restore(savedInstanceState, SettingsPage.byName(savedInstanceState?.getString(KEY_PAGE))) ?: landing.page)
            wizardLeft = savedInstanceState?.getBoolean(KEY_WIZARD_LEFT) == true
            stepFromHome = savedInstanceState?.getBoolean(KEY_STEP_FROM_HOME) == true && page == SettingsPage.WIZARD
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PAGE, page?.name)
        outState.putBoolean(KEY_STEP_FROM_HOME, stepFromHome)
        outState.putBoolean(KEY_WIZARD_LEFT, wizardLeft && isChangingConfigurations)
        outState.putString(KEY_FEEDBACK_FROM, feedbackFrom?.name)
        outState.putBoolean(KEY_FEEDBACK_FROM_HOME, feedbackFromHome)
        LanguagesUi.save(outState)
        WizardUi.save(outState)
        CatalogUi.save(outState) // a model's page (#327) needs its model after the process was stopped
    }

    override fun onStart() {
        super.onStart()
        if (preview.visibility == View.VISIBLE) previewKeyboard.resumeLights()
        // Back from Recents or another app: the page may have something new to show (a crash card).
        noteKeyboardOn()
        if (started) content?.onStart?.invoke()
        started = true
    }

    /**
     * The move to the new application id (#456), in the full builds: the bridge hands its backup to the
     * new app once that is installed; the new app asks to remove the old one.
     */
    override fun onResume() {
        super.onResume()
        Distribution.onSettingsResumed(this)
    }

    /**
     * The bridge's hand-over (#456) is started with startActivityForResult, so that Android names the
     * bridge to the new app (getCallingPackage), which the Activity Result API does not offer; its answer
     * comes here. The registered contracts are dispatched by super first.
     */
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        Distribution.onActivityResult(this, requestCode, resultCode)
    }

    override fun onStop() {
        // The microphone is used only while My sounds is on screen (#542).
        MySounds.stopRecording()
        PartPlayer.stop()
        previewKeyboard.pauseLights()
        previewKeyboard.finishEntrance()
        if (!isChangingConfigurations) wizardLeft = false
        super.onStop()
    }

    override fun update(newStyle: KeyboardStyle) {
        if (newStyle == style) return
        val turnedOn = newStyle.entrance && !style.entrance
        // The launcher icon changes only when the variant wanted changes, not at every slider move (#183).
        val night = StylePrefs.systemNight(this)
        val iconChanged = LauncherIcon.wanted(newStyle, night) != LauncherIcon.wanted(style, night)
        style = newStyle
        StylePrefs.save(this, style)
        if (iconChanged) LauncherIcon.sync(this, style)
        renderPreview()
        // Turning the entrance animation on shows it on the keyboard below the page.
        if (turnedOn && preview.visibility == View.VISIBLE) previewKeyboard.playEntrance()
        content?.onStyle?.invoke(style)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        scroll.onUserInput?.invoke()
    }

    /** Header, the scrolling page, and the pinned keyboard under it. */
    private fun buildScreen(): View {
        back = TextView(this).apply {
            // Points the way Back goes, to the start side: right on a right-to-left screen (#274).
            text = if (isRtl) "→" else "←"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            contentDescription = getString(R.string.activity_back)
            val ripple = TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }
            setBackgroundResource(ripple.resourceId)
            setOnClickListener { if (page != SettingsPage.WIZARD || WizardUi.settled) goBack() }
        }
        // Decorative: the title next to it already says the name.
        homeIcon = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            contentDescription = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        // A long title takes a second line, then smaller letters (#1267).
        heading = WordFitText(this, lines = 2).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(4), dp(12), dp(16), dp(4))
            addView(back, LinearLayout.LayoutParams(dp(48), dp(48)))
            // At the title's start: left of it, right of it on a right-to-left screen.
            addView(homeIcon, LinearLayout.LayoutParams(0, 0).apply { marginStart = dp(HOME_ICON_START_DP) })
            addView(heading, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
            actions = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            addView(actions, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        // On a tablet the page keeps a readable width, centred (#270); the header and keyboard span the window.
        scroll = PageScrollView(this).apply { isFillViewport = true }
        preview = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            elevation = dp(8).toFloat()
        }
        footer = FrameLayout(this)
        val screen = column {
            addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(footer, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            // Every text on every page runs the way the phone's language does, not the way its first
            // letter does (#269): on a right-to-left phone, a string not yet translated and a translated
            // one that starts with a Latin word ("Typegrain ...") both start at the right, as the
            // mirrored rows do. Views inherit it; fields typed in keep their own (typedText).
            textDirection = View.TEXT_DIRECTION_LOCALE
        }
        // Android 15+ draws apps edge to edge: keep the screen clear of the status and navigation bars.
        ViewCompat.setOnApplyWindowInsetsListener(screen) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        return screen
    }

    /** Opens [target], or the home list when null. */
    private fun show(target: SettingsPage?) {
        if (page == null) homeScrollY = scroll.scrollY
        // Opening the feedback form from another page: remember where Back goes (#278). Rebuilding the
        // form itself (after a send, on rotation) keeps what was remembered.
        // With no page and nothing built yet, the screen itself opens on the form (a link, a restore).
        if (target == SettingsPage.FEEDBACK && page != SettingsPage.FEEDBACK && content != null) {
            feedbackFrom = page
            feedbackFromHome = page == null
        }
        // From one page of the wizard to the next: it still goes where it came from.
        if (target != SettingsPage.WIZARD || page != SettingsPage.WIZARD) stepFromHome = false // set by the caller that opens it by itself
        page = target
        if (target == null) search.opened = null
        if (target == SettingsPage.FEEDBACK) FeedbackDraft.report?.let { reported = it.result }
        // Which page opened, by name only: the test guide (#223) counts it as that feature tried, also
        // while the keyboard's last field (a password or private one) keeps DebugLog paused.
        if (target != null) DebugLog.textFreeEvent("settings_${target.name.lowercase()}")
        val built = if (target == null) homePage(this, search) { show(it) } else buildPage(target, this)
        content = built
        scroll.removeAllViews()
        // The sides are PageScrollView's: wider on a tablet.
        scroll.addView(built.root.apply { setPadding(dp(PAGE_SIDE_DP), dp(8), dp(PAGE_SIDE_DP), dp(32)) })
        actions.removeAllViews()
        built.actions.forEach { actions.addView(it, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48))) }
        footer.removeAllViews()
        built.footer?.let { footer.addView(it, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        scroll.post { scroll.scrollTo(0, if (target == null) homeScrollY else 0) }

        back.visibility = if (target == null) View.GONE else View.VISIBLE
        heading.text = getString(if (target == null) R.string.app_name else target.titleRes)
        heading.setFullSize(if (target == null) 26f else 22f)
        // Home: the icon takes the title's place at the start, the title follows after a small gap.
        heading.setPaddingRelative(if (target == null) dp(HOME_ICON_GAP_DP - 4) else 0, 0, 0, 0)
        showHomeIcon(target == null)
        placePreview(onTop = target?.previewOnTop == true)
        if (built.previewLetters?.id != previewLetters?.id || built.previewLetters?.layout != previewLetters?.layout) {
            previewLetters = built.previewLetters
            renderPreview()
        }
        setPreviewShown(built.preview ?: (target?.preview == true))
        searchChanged()
    }

    /**
     * The icon before the home list's title (#433), as tall as the title's line: it follows the title's
     * size, also with a larger font. The header centres it on the title.
     */
    private fun showHomeIcon(shown: Boolean) {
        homeIcon.visibility = if (shown) View.VISIBLE else View.GONE
        if (!shown) return
        val size = heading.lineHeight
        val lp = homeIcon.layoutParams
        if (lp.width != size || lp.height != size) {
            lp.width = size
            lp.height = size
            homeIcon.layoutParams = lp
        }
    }

    /** Pins the live keyboard above the scrolling page or under it (see [SettingsPage.previewOnTop]). */
    private fun placePreview(onTop: Boolean) {
        val screen = preview.parent as? LinearLayout ?: return
        // Both sit in the same screen (see the screen layout); if not, there is no order to change.
        if (scroll.parent !== screen) return
        val above = screen.indexOfChild(preview) < screen.indexOfChild(scroll)
        if (above == onTop) return
        val lp = preview.layoutParams
        screen.removeView(preview)
        if (onTop) screen.addView(preview, screen.indexOfChild(scroll), lp) else screen.addView(preview, screen.indexOfChild(footer), lp)
    }

    /**
     * In a short window (landscape, split screen) the keyboard would leave no room for the options:
     * the preview is shown only when the window is tall enough for both. Resizing recreates the screen.
     */
    private fun previewFits(): Boolean = resources.configuration.screenHeightDp >= MIN_HEIGHT_FOR_PREVIEW_DP

    private fun setPreviewShown(wanted: Boolean) {
        val shown = wanted && previewFits()
        preview.visibility = if (shown) View.VISIBLE else View.GONE
        if (shown) {
            previewKeyboard.resumeLights()
        } else {
            previewKeyboard.pauseLights()
            previewKeyboard.finishEntrance() // a hidden keyboard plays no row snaps
        }
    }

    private fun renderPreview() {
        // Drawn as the keyboard shows it: the chosen theme after the light or dark mode (#46).
        val shown = StylePrefs.shown(this, style)
        previewKeyboard.style = shown
        previewKeyboard.previewsVoice = true
        // Here the app being typed in is this one: its own icon shows what "the app's color" does.
        previewKeyboard.appColor = if (style.lighting.usesAppColor) appIconColors.of(packageName) else null
        preview.setBackgroundColor(shown.theme.deck)
        // The letter page the keyboard shows with these settings: the large keys layout, the number row (#387).
        previewKeyboard.langLabel = previewLetters?.label ?: "En"
        previewKeyboard.buildInto(preview, previewKeyboard.letterPage(previewLetters?.spec ?: KeyboardLoader.load(this, R.xml.layout_en_qwerty)))
    }

    companion object {
        /** The page to open on, by [SettingsPage] name (the keyboard's panel opens On-device AI). */
        const val EXTRA_PAGE = "page"
        /**
         * A setting to open Settings at and point out, by [Highlight.key] (#260), e.g. "crash_auto_send";
         * it brings its own page and wins over [EXTRA_PAGE].
         */
        const val EXTRA_HIGHLIGHT = "highlight"
        /** True when the keyboard opened the feedback form for an AI result (#676): Back closes Settings. */
        const val EXTRA_BACK_TO_APP = "back_to_app"
        /** With [SettingsPage.VOICE_CONSENT] from the keyboard: Typegrain's own recognition is to listen, not the phone's. */
        const val EXTRA_OWN_VOICE = "own_voice"
        /** Android's list of keyboards (#1180); below those of the Activity Result API. */
        private const val REQUEST_KEYBOARD_LIST = 1180
        internal const val PICKER_AFTER_MS = 300L
        internal const val PICKER_AGAIN_MS = 1_000L
        private const val KEY_PAGE = "settings_page"
        private const val KEY_STEP_FROM_HOME = "help_step_from_home"
        private const val KEY_WIZARD_LEFT = "wizard_left"
        private const val KEY_FEEDBACK_FROM = "feedback_from"
        private const val KEY_FEEDBACK_FROM_HOME = "feedback_from_home"
        /** The tallest preview (keys at 140%) is about 380dp; this leaves room for the options. */
        private const val MIN_HEIGHT_FOR_PREVIEW_DP = 640
        /** The home icon's start margin: where the title began before it had the icon (#433). */
        private const val HOME_ICON_START_DP = 16
        /** Between the home icon and the title. */
        private const val HOME_ICON_GAP_DP = 10

        /** The settings screen on show, if any (main thread only). */
        private var shown: WeakReference<SettingsActivity>? = null

        /** The settings screen on show and not finishing, if any (main thread only): where a backup's dialogs go (#58). */
        internal fun showing(): SettingsActivity? = shown?.get()?.takeUnless { it.isFinishing || it.isDestroyed }

        /**
         * A photo import ended: the new photo goes behind the keys in the saved style, which the
         * keyboard and any recreated screen read; the screen on show, if any, follows at once.
         */
        internal fun photoImported(app: Context, saved: BackdropPhoto.Saved?) {
            val screen = shown?.get()?.takeUnless { it.isDestroyed }
            if (saved == null) {
                Toast.makeText(app, R.string.activity_photo_failed, Toast.LENGTH_LONG).show()
                return
            }
            val style = (screen?.style ?: StylePrefs.load(app)).withNewPhoto(saved.tint, saved.rev)
            StylePrefs.save(app, style)
            // The photo's keys have their own Enter color: the launcher icon follows it too (#183).
            LauncherIcon.sync(app, style)
            screen?.showSaved(style)
        }
    }
}
