package com.github.dm17ryk.smartaikeyboard.ime

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Bundle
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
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

    // ------------------------------------------------------------------ helpers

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
