package com.github.dm17ryk.smartaikeyboard.ime

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowClipboardManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** A clipboard as slow as a phone's can be: a read off the main thread waits for [gate]. */
@Implements(ClipboardManager::class)
class SlowClipboard : ShadowClipboardManager() {
    @Implementation
    override fun getPrimaryClip(): ClipData? {
        val clip = super.getPrimaryClip()
        if (!counting) return clip
        if (Looper.myLooper() == Looper.getMainLooper()) mainReads.incrementAndGet()
        else {
            workerReads.incrementAndGet()
            gate?.await(20, TimeUnit.SECONDS)
            if (readsLate) return super.getPrimaryClip()
        }
        return if (refused) throw SecurityException("not the current keyboard") else clip
    }

    companion object {
        @Volatile var counting = false
        @Volatile var refused = false
        /** A read finds what is on the clipboard when it ends, not when it starts. */
        @Volatile var readsLate = false
        @Volatile var gate: CountDownLatch? = null
        val mainReads = AtomicInteger()
        val workerReads = AtomicInteger()
    }
}

/** The keyboard reads a new copy off its main thread and shows it when the read is done (#1079). */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SlowClipboard::class])
class ClipOffMainTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val prefs = TypingPrefs(app)
    private lateinit var keyboard: KeyboardHarness
    private lateinit var field: EditText
    private var closed = false

    private val saved = object : ClipStorage {
        override fun read(): String? = null
        override fun write(text: String) = Unit
        override fun delete() = Unit
    }

    @Before
    fun setUp() {
        book(ClipBook(saved))
        prefs.clipboardHistory = true
        prefs.incognito = false
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        frameworkField("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        openField(InputType.TYPE_CLASS_TEXT)
        idle()
        SlowClipboard.mainReads.set(0)
        SlowClipboard.workerReads.set(0)
        SlowClipboard.counting = true
    }

    @After
    fun tearDown() {
        release()
        SlowClipboard.counting = false
        SlowClipboard.refused = false
        SlowClipboard.readsLate = false
        if (!closed) keyboard.close()
        book(null)
    }

    @Test
    fun `a slow clipboard does not hold the main thread`() {
        hold()
        copy("blue kettle")
        assertEquals("the main thread read the clipboard", 0, SlowClipboard.mainReads.get())
        runMain()
        assertNull("shown before it was read", chipLabel())
        release()
        idle()
        assertEquals("blue kettle", chipLabel())
        assertEquals(listOf("blue kettle"), cards())
        assertEquals(0, SlowClipboard.mainReads.get())
    }

    @Test
    fun `two quick copies are kept in their order`() {
        hold()
        copy("blue kettle", ago = 2_000)
        awaitReads(1)
        copy("red kettle", ago = 1_000)
        release()
        idle()
        assertEquals(listOf("red kettle", "blue kettle"), cards())
        assertEquals("red kettle", chipLabel())
    }

    @Test
    fun `two copies behind a slow read are both kept`() {
        hold()
        call("refreshClipChip", false)
        awaitReads(1)
        copy("blue kettle", ago = 2_000)
        awaitReads(2)
        copy("red kettle", ago = 1_000)
        awaitReads(3)
        release()
        idle()
        assertEquals(listOf("red kettle", "blue kettle"), cards())
        assertEquals("red kettle", chipLabel())
    }

    @Test
    fun `a copy on its way when the history is cleared does not come back`() {
        keyboard.useTool(Tool.CLIPBOARD)
        idle()
        hold()
        copy("blue kettle")
        ClipStore.clear(app)
        release()
        idle()
        assertTrue(cards().isEmpty())
        assertNull(chipLabel())
        call("refreshClipChip", false)
        idle()
        assertTrue("back at the next look", cards().isEmpty())
        copy("red kettle", ago = 0)
        idle()
        assertEquals(listOf("red kettle"), cards())
        assertEquals("red kettle", chipLabel())
    }

    @Test
    fun `a sensitive copy is masked and not kept`() {
        hold()
        copy("open sesame", sensitive = true)
        release()
        idle()
        assertEquals(ClipChip.HIDDEN, chipLabel())
        assertTrue(cards().isEmpty())
    }

    @Test
    fun `a copy from a password field is not kept when the read ends in another field`() {
        openField(PASSWORD)
        idle()
        hold()
        copy("open sesame")
        openField(InputType.TYPE_CLASS_TEXT)
        release()
        idle()
        assertTrue(cards().isEmpty())
    }

    @Test
    fun `a copy made in a password field while an older read waits is not kept`() {
        SlowClipboard.readsLate = true // the plain field's read finds the copy made after it
        hold()
        call("refreshClipChip", true)
        awaitReads(1)
        openField(PASSWORD)
        copy("open sesame", ago = -1_000)
        openField(InputType.TYPE_CLASS_TEXT)
        release()
        idle()
        assertTrue(cards().isEmpty())
    }

    @Test
    fun `a copy shown is masked at once in a password field`() {
        copy("blue kettle")
        idle()
        assertEquals("blue kettle", chipLabel())
        hold()
        openField(PASSWORD)
        assertEquals(ClipChip.HIDDEN, chipLabel())
    }

    @Test
    fun `a copy read after the keyboard is destroyed is kept and nothing is shown`() {
        hold()
        copy("blue kettle")
        val service = keyboard.service
        closeWhileReading()
        release()
        idle()
        assertEquals(listOf("blue kettle"), cards())
        assertFalse("a timer is left", pending(service, "clipExpiry") || pending(service, "clipStoreExpiry"))
    }

    @Test
    fun `a copy read after the keyboard is hidden is kept without a timer for the chip`() {
        hold()
        copy("blue kettle")
        keyboard.service.onWindowHidden()
        release()
        idle()
        assertEquals(listOf("blue kettle"), cards())
        assertFalse(pending(keyboard.service, "clipExpiry"))
    }

    @Test
    fun `a copy joins the open panel when it is read`() {
        keyboard.useTool(Tool.CLIPBOARD)
        idle()
        hold()
        copy("blue kettle")
        release()
        idle()
        assertTrue(texts(keyboard.keysContainer).contains("blue kettle"))
    }

    @Test
    fun `a refused read keeps nothing and takes the chip away`() {
        copy("blue kettle")
        idle()
        SlowClipboard.refused = true
        copy("red kettle", ago = 500)
        idle()
        assertNull(chipLabel())
        assertEquals(listOf("blue kettle"), cards())
    }

    @Test
    fun `a tap waits for the read on its way and the pasted copy is not offered again`() {
        copy("blue kettle", ago = 2_000)
        idle()
        hold()
        copy("red kettle", ago = 1_000)
        thread { Thread.sleep(200); release() }
        chip().performClick()
        assertEquals("red kettle", field.text.toString())
        idle()
        assertNull(chipLabel())
        assertEquals(listOf("red kettle", "blue kettle"), cards())
    }

    @Test
    fun `the log gets the times of a copy as numbers only`() {
        DebugLog.setEnabled(keyboard.service, true)
        try {
            val before = DebugLog.recentEvents().toSet()
            copy("blue kettle")
            idle()
            val lines = DebugLog.recentEvents().filter { it !in before }
            // Debug mode's log does not exist in the Play build (#180): nothing at all is logged there.
            if (Distribution.DEBUG_MODE) {
                assertTrue(lines.single { "\"clip_times\"" in it }.contains(Regex("\"read\":[0-9]+,\"show\":[0-9]+\\}")))
            } else {
                assertEquals(emptyList<String>(), lines)
            }
            assertTrue("the text is in the log", lines.none { "kettle" in it })
        } finally {
            DebugLog.setEnabled(keyboard.service, false)
        }
    }
    @Test
    fun `the history is not read beside a save on its way`() {
        val reads = AtomicInteger()
        book(ClipBook(object : ClipStorage by saved {
            override fun read(): String? = null.also { reads.incrementAndGet() }
        }))
        val readAhead = checkNotNull(ClipStore.readAhead(app))
        val saver = ClipStore::class.java.getDeclaredField("saver").apply { isAccessible = true }.get(null) as ExecutorService
        val saving = CountDownLatch(1)
        saver.execute { saving.await(20, TimeUnit.SECONDS) }
        val look = thread { readAhead() }
        try {
            look.join(500)
            assertEquals("read while a save was on its way", 0, reads.get())
        } finally {
            saving.countDown()
        }
        look.join(10_000)
        assertEquals(1, reads.get())
    }

    @Test
    fun `the saved text is made only when it is written and later changes stay out of it`() {
        val waiting = mutableListOf<() -> String>()
        val book = ClipBook(object : ClipStorage by saved {
            override fun save(text: () -> String) { waiting.add(text) }
        })
        book.record("blue kettle", 1, "1:11", copied = true)
        book.record("red kettle", 2, "2:10", copied = true)
        assertEquals(2, waiting.size)
        assertFalse(waiting[0]().contains("red kettle"))
        assertTrue(waiting[1]().contains("red kettle"))
    }

    // ------------------------------------------------------------------ helpers

    private fun hold() { SlowClipboard.gate = CountDownLatch(1) }

    private fun release() {
        SlowClipboard.gate?.countDown()
        SlowClipboard.gate = null
    }

    private fun awaitReads(count: Int) {
        val end = System.currentTimeMillis() + 10_000
        while (SlowClipboard.workerReads.get() < count) {
            check(System.currentTimeMillis() < end) { "no read off the main thread" }
            Thread.sleep(5)
        }
    }

    /** The main thread's work without waiting for a read. */
    private fun runMain() = shadowOf(Looper.getMainLooper()).idle()

    /** Only the service ends: the harness would wait for the read. */
    private fun closeWhileReading() {
        keyboard.service.onDestroy()
        runMain()
        closed = true
    }

    private fun copy(text: String, ago: Long = 1_000, sensitive: Boolean = false) {
        SlowClipboard.counting = false
        val clip = ClipData.newPlainText("", text)
        if (sensitive) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        ClipDescription::class.java.getDeclaredMethod("setTimestamp", Long::class.javaPrimitiveType)
            .invoke(clip.description, System.currentTimeMillis() - ago)
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(clip)
        ClipDescription::class.java.getDeclaredMethod("setTimestamp", Long::class.javaPrimitiveType)
            .invoke(clipboard.primaryClip!!.description, System.currentTimeMillis() - ago)
        SlowClipboard.counting = true
        call("refreshClipChip", true)
    }

    private fun openField(type: Int) {
        val info = EditorInfo().apply { inputType = type }
        frameworkField("mInputEditorInfo", info)
        keyboard.service.onStartInput(info, false)
        keyboard.service.onStartInputView(info, false)
    }

    private fun cards() = ClipStore.items(app).map { it.text }

    private fun chip() = ToolbarView::class.java.getDeclaredField("clip").apply { isAccessible = true }.get(keyboard.toolbar) as TextView

    private fun chipLabel(): String? = chip().takeIf { it.visibility == View.VISIBLE }?.text?.toString()

    private fun texts(view: View): List<String> = when (view) {
        is TextView -> listOf(view.text.toString())
        is android.view.ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun pending(service: LlmKeyboardService, name: String): Boolean {
        fun member(field: String) = LlmKeyboardService::class.java.getDeclaredField(field).apply { isAccessible = true }.get(service)
        return (member("mainHandler") as Handler).hasCallbacks(member(name) as Runnable)
    }

    private fun frameworkField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(keyboard.service, value)
    }

    private fun call(name: String, vararg args: Any) {
        LlmKeyboardService::class.java.declaredMethods.first { it.name == name && it.parameterCount == args.size }
            .apply { isAccessible = true }.invoke(keyboard.service, *args)
    }

    private fun book(value: ClipBook?) {
        ClipStore::class.java.getDeclaredField("book").apply { isAccessible = true }.set(null, value)
    }

    private companion object {
        const val PASSWORD = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
}