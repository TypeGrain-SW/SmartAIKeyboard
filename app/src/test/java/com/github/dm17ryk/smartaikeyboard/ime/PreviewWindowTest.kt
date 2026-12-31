package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/**
 * The previews in the keyboard's own window (#1137), in the window Android gives the keyboard: one above the top row
 * shows whole, over the app, and the app neither moves nor loses its touches for it.
 */
@RunWith(RobolectricTestRunner::class)
class PreviewWindowTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private var controller: ServiceController<LlmKeyboardService>? = null
    private val service get() = controller!!.get()
    private lateinit var input: View
    private val decor: View get() = service.window.window!!.decorView
    private val container: LinearLayout get() = input.findViewById(R.id.keyboard_container)
    private val keys: DynamicKeyboardView
        get() = LlmKeyboardService::class.java.getDeclaredField("dyn").apply { isAccessible = true }.get(service) as DynamicKeyboardView

    @After
    fun tearDown() {
        stop()
        ctx.getSharedPreferences(TypingPrefs.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences(StylePrefs.FILE, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun stop() {
        controller?.let { service.onFinishInputView(true); service.onFinishInput(); it.destroy(); idle() }
        controller = null
    }

    /** The keyboard in its own window, as Android shows it. */
    private fun start(device: Device, look: Look = Look.LIGHT, style: KeyboardStyle = KeyboardStyle()) {
        applyScreen(device, look)
        StylePrefs.save(ctx, style.copy(entrance = false))
        controller = Robolectric.buildService(LlmKeyboardService::class.java).create()
        val field = EditorInfo().apply { inputType = EditorInfo.TYPE_CLASS_TEXT; packageName = "com.example.notes" }
        service.onStartInput(field, false)
        input = service.onCreateInputView()
        service.setInputView(input)
        decor.findViewById<View>(android.R.id.inputArea).visibility = View.VISIBLE
        // Dialog.show, without the system's window token this window waits for.
        val dialog = service.window
        dialog.javaClass.getDeclaredField("mWindowState").apply { isAccessible = true }.setInt(dialog, 1)
        dialog.show()
        service.onStartInputView(field, false)
        idle()
        keys.pauseLights()
        idle()
        assertTrue("the window is laid out", decor.height > 0 && container.height > 0)
    }

    private fun insets() = InputMethodService.Insets().also(service::onComputeInsets).run { Triple(contentTopInsets, visibleTopInsets, touchableInsets) }

    private fun topOf(v: View) = IntArray(2).also(v::getLocationInWindow)[1]

    /** The keys of the top row, by their touch surfaces. */
    private fun topRow(): List<View> = descendants(container.getChildAt(0)).filterIsInstance<TextView>()
        .filter { it.text.length == 1 && it.parent is FrameLayout }.map { (it.parent as FrameLayout).getChildAt(0) }.distinct().toList()

    private fun send(key: View, action: Int) {
        val now = SystemClock.uptimeMillis()
        MotionEvent.obtain(now, now, action, key.width / 2f, key.height / 2f, 0).also { key.dispatchTouchEvent(it); it.recycle() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
    }

    private fun preview(): View? = keys.previewForTests

    private fun assertTopRowWhole(name: String) {
        val before = insets()
        val size = decor.width to decor.height
        assertEquals("$name: the app ends where the keyboard begins", topOf(input), before.first)
        assertEquals("$name: touches above it are the app's", Triple(topOf(input), topOf(input), InputMethodService.Insets.TOUCHABLE_INSETS_VISIBLE), before)
        val shadow = (8 * ctx.resources.displayMetrics.density).toInt()
        val row = topRow()
        assertTrue("$name: ${row.size} keys", row.size >= 3)
        for (key in listOf(row.first(), row[row.size / 2], row.last())) {
            send(key, MotionEvent.ACTION_DOWN)
            val shown = preview()
            assertNotNull("$name: a preview", shown)
            shown!!
            assertTrue("$name: whole at the top: ${shown.y}", shown.y >= shadow)
            assertTrue("$name: whole at the sides: ${shown.x}, ${shown.width}px of ${decor.width}", shown.x >= 0 && shown.x + shown.width <= decor.width)
            assertEquals("$name: on its key", topOf(key.parent as View).toFloat(), shown.y + shown.height, 0.5f)
            assertEquals("$name: the app stays", before, insets())
            assertEquals("$name: the window stays", size, decor.width to decor.height)
            send(key, MotionEvent.ACTION_CANCEL)
            assertNull("$name: gone", preview())
        }
        assertNull("$name: no other window", shadowOf(service.application).latestPopupWindow)
    }

    @Test
    fun `a preview above the top row is whole on every screen, and the app stays`() {
        for (device in listOf(Device.PHONE, Device.PHONE_LAND, Device.TABLET8, Device.TABLET8_LAND)) for (look in listOf(Look.LIGHT, Look.RTL)) {
            start(device, look)
            assertTopRowWhole("${device.id} ${look.id}")
            stop()
        }
    }

    @Test
    fun `a preview above the top row is whole in every size and layout`() {
        val styles = mapOf(
            "tall" to KeyboardStyle(heightPct = 140), "low" to KeyboardStyle(heightPct = 80),
            "no digits" to KeyboardStyle(numberRow = false), "large" to KeyboardStyle(largeKeysLayout = true),
            "large, tall" to KeyboardStyle(largeKeysLayout = true, heightPct = 140), "mechanical" to KeyboardStyle(mechanical = true),
        )
        for ((name, style) in styles) for (device in listOf(Device.PHONE, Device.PHONE_LAND, Device.TABLET8)) {
            start(device, style = style)
            assertTopRowWhole("$name ${device.id}")
            stop()
        }
    }

    @Test
    fun `the window keeps its size from page to page`() {
        start(Device.PHONE)
        val top = topOf(input)
        for (page in listOf("NUM", "SYM", "PAD", "ALPHA")) {
            show(page)
            assertEquals(page, top, topOf(input))
            assertTopRowWhole(page)
        }
    }

    @Test
    fun `no room is kept without previews, nor in Android's full-screen text box`() {
        start(Device.PHONE, style = KeyboardStyle(keyPreview = false))
        assertEquals(0, topOf(input))
        stop()
        start(Device.PHONE_LAND)
        assertTrue(topOf(input) > 0)
        val area = decor.findViewById<View>(android.R.id.inputArea)
        service.onConfigureWindow(service.window.window!!, true, false)
        assertEquals("the window is as tall as the screen", 0, (area.layoutParams as LinearLayout.LayoutParams).topMargin)
        service.onConfigureWindow(service.window.window!!, false, false)
        idle()
        assertTopRowWhole("after the full screen")
    }

    @Test
    fun `a preview goes on up, on another page, in another language and when the keyboard hides`() {
        start(Device.PHONE)
        fun held(what: String, end: (View) -> Unit) {
            val key = topRow()[4]
            send(key, MotionEvent.ACTION_DOWN)
            assertNotNull("$what: a preview", preview())
            end(key)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            assertNull(what, preview())
        }
        held("up") { send(it, MotionEvent.ACTION_UP) }
        held("page") { show("NUM") }
        show("ALPHA")
        held("language") { call("handleLang", 1) }
        held("hidden") { service.onWindowHidden() }
    }

    private fun show(page: String) {
        val mode = LlmKeyboardService::class.java.getDeclaredField("mode").apply { isAccessible = true }
        mode.set(service, mode.type.enumConstants.first { (it as Enum<*>).name == page })
        LlmKeyboardService::class.java.getDeclaredMethod("rerender").apply { isAccessible = true }.invoke(service)
        idle()
    }

    private fun call(name: String, step: Int) {
        LlmKeyboardService::class.java.getDeclaredMethod(name, Int::class.javaPrimitiveType).apply { isAccessible = true }.invoke(service, step)
        idle()
    }

    @Test
    fun `the keys are kept drawn from the first press until the keyboard goes away, not at rest nor under a moving light`() {
        start(Device.PHONE)
        assertTrue("a window drawn by the graphics chip", container.isHardwareAccelerated)
        assertEquals("at rest (#1143)", View.LAYER_TYPE_NONE, container.layerType)
        val key = topRow().first()
        send(key, MotionEvent.ACTION_DOWN)
        assertEquals("while typing", View.LAYER_TYPE_HARDWARE, container.layerType)
        send(key, MotionEvent.ACTION_CANCEL)
        assertEquals("until it goes away", View.LAYER_TYPE_HARDWARE, container.layerType)
        keys.pauseLights()
        assertEquals("gone", View.LAYER_TYPE_NONE, container.layerType)
        stop()

        // Its frames never end: they come 16 ms apart, or waiting for the last one would hang.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        start(Device.PHONE, style = KeyboardStyle(lights = LightEffect.WAVE))
        send(topRow().first(), MotionEvent.ACTION_DOWN)
        assertEquals("under a light that never rests", View.LAYER_TYPE_NONE, container.layerType)
        send(topRow().first(), MotionEvent.ACTION_CANCEL)
    }
}