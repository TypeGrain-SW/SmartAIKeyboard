package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.text.Selection
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.settings.UserWords
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The keyboard destroyed while a field is open (#400). The framework's onDestroy ends the field
 * (onFinishInput), which learns from the field's last text and queues a save of what was learned: the
 * workers must still run then, and the saves queued before they stop must still be written.
 */
@RunWith(RobolectricTestRunner::class)
class DestroyShutdownTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private lateinit var correctors: CorrectorRepository
    private lateinit var english: Corrector
    private var reportedStart = 0
    private var reportedEnd = 0

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        // What InputMethodService.doStartInput sets before onStartInput: the harness has no system to do it.
        serviceField("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        correctors = field("correctors") as CorrectorRepository
        idleUntil("the English dictionary") { correctors.get("en") != null }
        idle()
        english = correctors.get("en")!!
    }

    @After
    fun tearDown() = keyboard.close()

    @Test
    fun `destroyed in an open field, the keyboard learns its last text and saves it`() {
        type("hello world ")
        assertFalse("nothing is saved before the field ends", personalFile().isFile)
        keyboard.destroyInField() // threw RejectedExecutionException: the save came after the worker stopped
        assertTrue("the worker stops once its queue is done", worker().awaitTermination(WAIT_S, TimeUnit.SECONDS))
        assertTrue("the field's last words were saved", saved().wordCount("world") > 0)
    }

    @Test
    fun `a save queued before the shutdown is still written`() {
        val gate = busy() // the save waits in the worker's queue
        val model = english.personal!!
        model.learnWord(null, "zebra")
        correctors.savePersonal(model)
        correctors.shutdown()
        gate.countDown()
        assertTrue(worker().awaitTermination(WAIT_S, TimeUnit.SECONDS))
        assertTrue("the queued save was written, not dropped", saved().wordCount("zebra") > 0)
    }

    @Test
    fun `a save after the shutdown is dropped, not a crash`() {
        correctors.shutdown()
        val model = english.personal!!
        model.learnWord(null, "zebra")
        correctors.savePersonal(model) // threw RejectedExecutionException
        assertTrue(worker().awaitTermination(WAIT_S, TimeUnit.SECONDS))
        assertFalse(personalFile().isFile)
    }

    @Test
    fun `a dictionary load still queued at the shutdown is dropped`() {
        val gate = busy()
        var loaded = 0
        correctors.onLoaded = { _, _, _ -> loaded++ }
        correctors.request("ru", CorrectorRepository.Keys(listOf(listOf("й", "ц", "у")), shiftKey = true))
        correctors.shutdown()
        gate.countDown()
        assertTrue(worker().awaitTermination(WAIT_S, TimeUnit.SECONDS))
        idle()
        assertEquals("a load queued before the shutdown never reports", 0, loaded)
        assertEquals(null, correctors.get("ru"))
    }

    // ------------------------------------------------------------------ helpers

    private fun personalFile() =
        File(File(service.filesDir, UserWords.PERSONAL_DIR), "en.txt")

    private fun saved(): PersonalModel = personalFile().bufferedReader(Charsets.UTF_8).use { PersonalModel.load("en", it) }

    /**
     * Keeps the repository's worker busy until the returned gate opens, so what is queued next waits.
     * An interrupt (a shutdownNow) ends the wait quietly: an uncaught one would end the test process.
     */
    private fun busy(): CountDownLatch {
        val gate = CountDownLatch(1)
        worker().execute {
            try {
                gate.await()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        return gate
    }

    private fun worker(): ExecutorService =
        CorrectorRepository::class.java.getDeclaredField("worker").apply { isAccessible = true }.get(correctors) as ExecutorService

    private fun type(text: String) = text.forEach { c ->
        call("timedKey", if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString()))
        report()
    }

    /** What the editor tells the keyboard after a change: the selection and the composing region. */
    private fun report() {
        val text = field.text
        val start = Selection.getSelectionStart(text)
        val end = Selection.getSelectionEnd(text)
        service.onUpdateSelection(
            reportedStart, reportedEnd, start, end,
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
        reportedStart = start
        reportedEnd = end
        idle()
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun field(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any) {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments")
        method.isAccessible = true
        method.invoke(service, *args)
    }

    private companion object {
        const val WAIT_S = 10L
    }
}
