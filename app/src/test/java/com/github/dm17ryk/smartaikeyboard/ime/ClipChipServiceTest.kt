package com.github.dm17ryk.smartaikeyboard.ime

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputContentInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.ClipThumbnail
import com.github.dm17ryk.smartaikeyboard.ui.ClipboardPanelView
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.ToolbarView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The toolbar's copy chip in the real keyboard (#405): it goes once its copy is pasted, from the chip or
 * from the copy's card, also after the keyboard restarts; a new copy, even of the same text, comes back;
 * and with the history on it never offers a copy the clipboard panel cannot show (one too long to keep).
 * Copies the history skips on purpose (sensitive, incognito) still go after a paste.
 */
@RunWith(RobolectricTestRunner::class)
class ClipChipServiceTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val prefs = TypingPrefs(app)
    private lateinit var keyboard: KeyboardHarness
    private lateinit var field: EditText

    @Before
    fun setUp() {
        restartClipStore() // the history object outlives a test: each one starts with none saved
        prefs.clipboardHistory = true
        prefs.incognito = false
        applyScreen(Device.PHONE, Look.LIGHT)
        startKeyboard()
    }

    @After
    fun tearDown() {
        keyboard.close()
        // Later tests in this JVM get the app's own history file again.
        ClipStore::class.java.getDeclaredField("book").apply { isAccessible = true }.set(null, null)
    }

    @Test
    fun `pasting from the chip hides it`() {
        copy("blue kettle")
        assertEquals("blue kettle", chipLabel())
        tapChip()
        assertEquals("blue kettle", field.text.toString())
        assertNull("the chip stays after its copy was pasted", chipLabel())
        refresh()
        assertNull("the pasted copy is offered again", chipLabel())
        // Its card is still there to paste again (#22).
        assertEquals(listOf("blue kettle"), ClipStore.items(app).map { it.text })
    }

    @Test
    fun `the same text copied again after a paste is offered again`() {
        copy("blue kettle", ago = 2_000)
        tapChip()
        assertNull(chipLabel())
        copy("blue kettle", ago = 1_000)
        assertEquals("a new copy of the same text", "blue kettle", chipLabel())
        refresh()
        assertEquals("blue kettle", chipLabel())
    }

    @Test
    fun `with the history off pasting from the chip still hides it`() {
        prefs.clipboardHistory = false
        copy("blue kettle")
        assertEquals("blue kettle", chipLabel())
        tapChip()
        assertEquals("blue kettle", field.text.toString())
        assertNull(chipLabel())
        refresh()
        assertNull(chipLabel())
    }

    @Test
    fun `with the history on a copy too long to keep is not offered`() {
        val long = longCopy()
        copy(long)
        assertTrue("the history keeps it after all", ClipStore.items(app).isEmpty())
        assertNull("the chip offers a copy the panel does not show", chipLabel())
    }

    @Test
    fun `with the history off a copy too long to keep is offered and goes after a paste`() {
        prefs.clipboardHistory = false
        val long = longCopy()
        copy(long)
        assertTrue(chipLabel()!!.endsWith("…"))
        tapChip()
        assertEquals(long.length, field.text.length)
        assertNull(chipLabel())
        refresh()
        assertNull(chipLabel())
    }

    @Test
    fun `a pasted copy stays hidden after the keyboard restarts`() {
        copy("blue kettle")
        tapChip()
        assertNull(chipLabel())
        keyboard.close()
        restartClipStore() // the process ends: only the saved history is left
        startKeyboard()
        val clip = keyboard.service.getSystemService(ClipboardManager::class.java).primaryClip
        assertEquals("the copy is still on the clipboard", "blue kettle", clip?.getItemAt(0)?.text?.toString())
        refresh()
        assertNull("the pasted copy is back after a restart", chipLabel())
    }

    @Test
    fun `a copy not pasted is still offered after the keyboard restarts`() {
        copy("blue kettle")
        keyboard.close()
        restartClipStore()
        startKeyboard()
        refresh()
        assertEquals("blue kettle", chipLabel())
    }

    @Test
    fun `a sensitive copy is masked and goes after a paste`() {
        copy("open sesame", sensitive = true)
        assertEquals(ClipChip.HIDDEN, chipLabel())
        assertTrue("a sensitive copy is kept", ClipStore.items(app).isEmpty())
        tapChip()
        assertEquals("open sesame", field.text.toString())
        assertNull(chipLabel())
        refresh()
        assertNull(chipLabel())
    }

    @Test
    fun `a copy made in incognito goes after a paste`() {
        prefs.incognito = true
        copy("blue kettle")
        assertTrue("an incognito copy is kept", ClipStore.items(app).isEmpty())
        assertEquals("blue kettle", chipLabel())
        tapChip()
        assertNull(chipLabel())
        refresh()
        assertNull(chipLabel())
    }

    @Test
    fun `pasting the chip's copy from its card hides the chip`() {
        copy("blue kettle", ago = 2_000)
        val card = ClipStore.items(app).single()
        copy("red kettle", ago = 1_000)
        // Another card leaves the chip as it is.
        call("pasteFromHistory", card)
        assertEquals("red kettle", chipLabel())
        call("pasteFromHistory", ClipStore.items(app).first { it.text == "red kettle" })
        assertNull("the chip stays after its copy was pasted from its card", chipLabel())
        refresh()
        assertNull(chipLabel())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(shadows = [HostClipPaths::class], instrumentedPackages = ["androidx.core.content"])
    fun `one tap commits the picture and hides the chip without losing its card`() {
        Robolectric.buildContentProvider(ClipPictureProvider::class.java).create()
        val received = mutableListOf<InputContentInfo>()
        val editor = object : InputConnectionWrapper(field.onCreateInputConnection(EditorInfo()), false) {
            override fun commitContent(inputContentInfo: InputContentInfo, flags: Int, opts: Bundle?): Boolean {
                received.add(inputContentInfo)
                return true
            }
        }
        serviceField("mStartedInputConnection", editor)
        checkNotNull(keyboard.service.currentInputEditorInfo).contentMimeTypes = arrayOf("image/*")
        ClipPictureFixture.set(app)
        call("refreshClipChip", true)
        idleUntil("picture on toolbar") { descendants(keyboard.toolbar).any { it is ClipThumbnail && it.drawable != null } }
        descendants(keyboard.toolbar).filterIsInstance<ClipThumbnail>().single().performClick()
        refresh()
        assertEquals(app.packageName + ".clips", received.single().contentUri.authority)
        assertTrue(descendants(keyboard.toolbar).none { it is ClipThumbnail })
        assertEquals(960, ClipStore.items(app).single().image?.width)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(shadows = [HostClipPaths::class], instrumentedPackages = ["androidx.core.content"])
    fun `mixed copy offers both targets, hold opens Clipboard and a declined paste offers a copy action`() {
        Robolectric.buildContentProvider(ClipPictureProvider::class.java).create()
        ClipPictureFixture.set(app, ClipData("", arrayOf("text/plain", "image/png"), ClipData.Item("caption")).apply {
            addItem(ClipData.Item(ClipPictureFixture.uri))
        })
        call("refreshClipChip", true)
        idleUntil("picture on toolbar") { descendants(keyboard.toolbar).any { it is ClipThumbnail && it.drawable != null } }
        assertEquals("caption", chipLabel())
        assertEquals(2, ClipStore.items(app).size)
        val picture = descendants(keyboard.toolbar).filterIsInstance<ClipThumbnail>().single()
        assertEquals("Picture, 960 by 640", picture.contentDescription)
        picture.performLongClick()
        idle()
        assertTrue(descendants(keyboard.input).any { it is ClipboardPanelView })
        val card = descendants(keyboard.keysContainer).first { it.contentDescription == picture.contentDescription && it.isClickable }
        card.performClick()
        idle()
        assertTrue(field.text.isEmpty())
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        assertEquals("caption", clipboard.primaryClip!!.getItemAt(0).text.toString())
        val action = descendants(keyboard.toolbar).filterIsInstance<TextView>().single { "Copy picture" in it.text }
        assertTrue("This app doesn't take pictures" in action.text)
        action.performClick()
        idle()
        assertEquals(app.packageName + ".clips", clipboard.primaryClip!!.getItemAt(0).uri?.authority)
        call("refreshClipChip", true)
        assertEquals(2, ClipStore.items(app).size)
    }

    @Test
    fun `the chip and card share a count across a restart and a new copy starts over`() {
        prefs.clipPastes = ClipPastes.TWO
        copy("blue kettle", ago = 120_000)
        tapChip()
        assertEquals("blue kettle", chipLabel())
        keyboard.close()
        restartClipStore()
        startKeyboard()
        assertEquals("blue kettle", chipLabel())
        call("pasteFromHistory", ClipStore.items(app).single())
        assertNull(chipLabel())
        assertEquals("blue kettle", ClipStore.items(app).single().text)
        copy("blue kettle")
        tapChip()
        assertEquals("blue kettle", chipLabel())
    }

    @Test
    fun `a covered copy starts only on display and expires without typing, leaving its card`() {
        keyboard.toolbar.showNotice("Busy", null)
        copy("blue kettle", ago = 120_000)
        assertNull(ClipStore.chip(app)?.firstShown)
        keyboard.toolbar.showNotice(null, null)
        idle()
        assertEquals("blue kettle", chipLabel())
        assertTrue(ClipStore.chip(app)?.firstShown != null)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61))
        assertNull(chipLabel())
        assertEquals("blue kettle", ClipStore.items(app).single().text)
        refresh()
        assertNull(chipLabel())
    }

    @Test
    fun `history off keeps only the timing and count across a restart`() {
        prefs.clipboardHistory = false
        prefs.clipPastes = ClipPastes.TWO
        copy("blue kettle", ago = 120_000)
        tapChip()
        val first = checkNotNull(ClipStore.chip(app)?.firstShown)
        assertTrue(saved.text?.contains("blue kettle") == false)
        keyboard.close()
        restartClipStore()
        startKeyboard()
        assertEquals(first, ClipStore.chip(app)?.firstShown)
        tapChip()
        assertNull(chipLabel())
        assertTrue(ClipStore.items(app).isEmpty())
    }

    @Test
    fun `turning the chip off still keeps cards and never starts a clock`() {
        prefs.clipChip = false
        copy("blue kettle")
        assertNull(chipLabel())
        assertNull(ClipStore.chip(app)?.firstShown)
        assertEquals("blue kettle", ClipStore.items(app).single().text)
    }

    @Test
    fun `sensitive copies stay masked with unlimited pastes and still time out`() {
        prefs.clipTime = ClipTime.SEC_30
        prefs.clipPastes = ClipPastes.NEVER
        copy("open sesame", sensitive = true)
        repeat(6) { tapChip() }
        assertEquals(ClipChip.HIDDEN, chipLabel())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
        assertNull(chipLabel())
        assertTrue(saved.text?.contains("open sesame") == false)
    }

    @Test
    fun `covering the chip cancels its callback but never restarts its time`() {
        copy("kettle")
        val bar = keyboard.toolbar
        assertTrue(chip().isShown)
        assertTrue("visible chip needs an active slot", bar.clipSlotVisible)
        assertTrue("visible chip needs a timer", expiryPending())
        val first = checkNotNull(ClipStore.chip(app)?.firstShown)
        keyboard.toolbar.setTyping(true)
        assertFalse(expiryPending())
        keyboard.toolbar.setTyping(false)
        assertTrue(expiryPending())
        assertEquals(first, ClipStore.chip(app)?.firstShown)
        keyboard.service.onWindowHidden()
        assertFalse(expiryPending())
        keyboard.toolbar.collapse()
        assertFalse(expiryPending())
    }

    @Test
    fun `time that elapsed while the keyboard was closed counts after restarting`() {
        copy("kettle", ago = 120_000)
        keyboard.close()
        // Simulate a minute passing between processes using the persisted wall clock.
        val progress = checkNotNull(ClipStore.chip(app))
        ClipStore.saveChip(app, progress.copy(firstShown = System.currentTimeMillis() - 60_000))
        restartClipStore()
        startKeyboard()
        assertNull(chipLabel())
        assertFalse(expiryPending())
        prefs.clipTime = ClipTime.HOUR_1
        refresh()
        assertNull("a longer setting must not revive a dismissed copy", chipLabel())
        assertEquals("kettle", ClipStore.items(app).single().text)
    }

    @Test
    fun `a rejected commit leaves the paste available`() {
        copy("kettle")
        serviceField("mStartedInputConnection", object : InputConnectionWrapper(field.onCreateInputConnection(EditorInfo()), false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int) = false
        })
        tapChip()
        assertEquals("kettle", chipLabel())
        assertEquals(0, ClipStore.chip(app)?.pastes)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(shadows = [HostClipPaths::class], instrumentedPackages = ["androidx.core.content"])
    fun `a picture and its card share the two paste limit`() {
        prefs.clipPastes = ClipPastes.TWO
        Robolectric.buildContentProvider(ClipPictureProvider::class.java).create()
        serviceField("mStartedInputConnection", object : InputConnectionWrapper(field.onCreateInputConnection(EditorInfo()), false) {
            override fun commitContent(inputContentInfo: InputContentInfo, flags: Int, opts: Bundle?) = true
        })
        checkNotNull(keyboard.service.currentInputEditorInfo).contentMimeTypes = arrayOf("image/*")
        ClipPictureFixture.set(app)
        call("refreshClipChip", true)
        fun picture() = descendants(keyboard.toolbar).filterIsInstance<ClipThumbnail>().singleOrNull()
        idleUntil("picture on toolbar") { picture()?.drawable != null }
        checkNotNull(picture()).performClick()
        idle()
        assertTrue(picture() != null)
        assertTrue(expiryPending())
        call("pasteFromHistory", ClipStore.items(app).single())
        assertNull(picture())
        assertFalse(expiryPending())
        assertEquals(960, ClipStore.items(app).single().image?.width)
    }

    // ------------------------------------------------------------------ helpers

    private fun expiryPending(): Boolean {
        fun member(name: String) = LlmKeyboardService::class.java.getDeclaredField(name)
            .apply { isAccessible = true }.get(keyboard.service)
        return (member("mainHandler") as Handler).hasCallbacks(member("clipExpiry") as Runnable)
    }

    private fun longCopy() = "crash report line\n".repeat(ClipHistory.MAX_CHARS / 18 + 50)
        .also { check(it.length > ClipHistory.MAX_CHARS) }

    /** The keyboard shown in a plain text field that takes what it commits. */
    private fun startKeyboard() {
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        // What InputMethodService.doStartInput sets before onStartInput: the harness has no system to do it.
        serviceField("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        serviceField("mInputEditorInfo", info)
        keyboard.service.onStartInput(info, false)
        keyboard.service.onStartInputView(info, false)
        // Not onWindowShown: the clipboard's listener would see each copy with Robolectric's time ([copy]).
        idle()
    }

    /**
     * A copy of [text] made [ago] ms before now, as the system's clipboard reports it: with the time it
     * was made (Android 8 and later), and marked [sensitive] as password managers do (Android 13).
     */
    private fun copy(text: String, ago: Long = 1_000, sensitive: Boolean = false) {
        val clip = ClipData.newPlainText("", text)
        if (sensitive) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        val clipboard = keyboard.service.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(clip)
        // Robolectric stamps the clip with its own clock, not the one the keyboard reads: set the time here.
        val at = System.currentTimeMillis() - ago
        ClipDescription::class.java.getDeclaredMethod("setTimestamp", Long::class.javaPrimitiveType)
            .invoke(clipboard.primaryClip!!.description, at)
        check(clipboard.primaryClip?.description?.timestamp == at) { "the copy's time was not kept" }
        // What the clipboard's listener does while the keyboard is shown; the test calls it itself, once
        // the time is right.
        call("refreshClipChip", true)
    }

    /** The keyboard looks at the clipboard again, as when it opens. */
    private fun refresh() {
        call("refreshClipChip", false)
        idle()
    }

    private fun tapChip() {
        chip().performClick()
        idle()
    }

    /** What the chip says, or null when it is hidden. */
    private fun chipLabel(): String? = chip().takeIf { it.visibility == View.VISIBLE }?.text?.toString()

    private fun chip(): TextView =
        ToolbarView::class.java.getDeclaredField("clip").apply { isAccessible = true }.get(keyboard.toolbar) as TextView

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(keyboard.service, value)
    }

    private fun call(name: String, vararg args: Any) {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments")
        method.isAccessible = true
        method.invoke(keyboard.service, *args)
        idle()
    }

    /**
     * What the history saved, in memory: saves land at once, and a save over an earlier one works on
     * every computer (Robolectric's AtomicFile cannot replace a file on Windows).
     */
    private val saved = object : ClipStorage {
        var text: String? = null
        override fun read(): String? = text
        override fun write(text: String) {
            this.text = text
        }
        override fun delete() {
            text = null
        }
    }

    /** A new process: the history held in memory is gone, and the next use reads what was [saved]. */
    private fun restartClipStore() {
        ClipStore::class.java.getDeclaredField("book").apply { isAccessible = true }.set(null, ClipBook(saved))
    }
}
