package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.ime.LongPressPicks
import com.github.dm17ryk.smartaikeyboard.ime.PickedFirstOrder
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import java.io.File
import java.time.Duration
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/** The keys i and ı go by the keyboard's language, whatever the phone's is (#1100). */
@RunWith(RobolectricTestRunner::class)
class TurkishKeysTest {

    private val phone = Locale.getDefault()
    private var controller: ActivityController<Activity>? = null
    private lateinit var keyboard: DynamicKeyboardView
    private lateinit var keys: LinearLayout
    private lateinit var picks: LongPressPicks
    private val typed = mutableListOf<String>()

    @After
    fun tearDown() {
        close()
        Locale.setDefault(phone)
    }

    private fun close() {
        if (controller == null) return
        keyboard.pauseLights()
        controller?.close()
        controller = null
    }

    /** The keyboard of [lang] on a phone set to [phoneTag]. */
    private fun open(lang: String, phoneTag: String) {
        close()
        Locale.setDefault(Locale.forLanguageTag(phoneTag))
        controller = Robolectric.buildActivity(Activity::class.java)
        val activity = controller!!.setup().get()
        picks = LongPressPicks.of(activity).apply { clear() }
        keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(keys) })
        keyboard = DynamicKeyboardView(activity) { ev -> ev.text?.let(typed::add) }.apply {
            style = KeyboardStyle(entrance = false, keyPreview = false)
            longPressOrder = PickedFirstOrder(picks, enabled = { true }, counting = { false })
            casing = Casing.of(lang)
            buildInto(keys, page(activity, lang))
            pauseLights()
        }
        idle()
    }

    private fun page(activity: Activity, lang: String): KeyboardSpec =
        if (lang == "en") KeyboardLoader.load(activity, R.xml.layout_en_qwerty)
        else File(TestData.moduleDir.absoluteFile.normalize().parentFile, "tools/langpacks/layouts/qwerty-tr.xml").inputStream().use(KeyboardLoader::load)

    @Test
    fun `Shift and the labels on the Turkish keyboard`() {
        for (tag in PHONES) {
            open("tr", tag)
            assertEquals(tag, listOf("i", "ı"), listOf(press("i"), press("ı")))
            keyboard.setAutoShift(true)
            assertTrue(tag, labels().containsAll(listOf("İ", "I")))
            assertEquals(tag, "İ", press("İ"))
            keyboard.setAutoShift(true)
            assertEquals(tag, "I", press("I"))
        }
    }

    @Test
    fun `Shift and the labels on the English keyboard`() {
        for (tag in PHONES) {
            open("en", tag)
            assertEquals(tag, "i", press("i"))
            keyboard.setAutoShift(true)
            assertTrue(tag, "I" in labels() && "İ" !in labels())
            assertEquals(tag, "I", press("I"))
        }
    }

    @Test
    fun `a long press with Shift gives the capital of the keyboard's language`() {
        for (tag in PHONES) for (lang in listOf("en", "tr")) for ((option, capital) in listOf("î" to "Î", "ı" to "I")) {
            open(lang, tag)
            repeat(2) { picks.picked(page(controller!!.get(), lang).name, "i", option) }
            keyboard.setAutoShift(true)
            assertEquals("$option, $lang on $tag", capital, press(Casing.of(lang).upper("i"), LONG_PRESS_MS))
        }
    }

    private fun labels(): List<String> = descendants(keys).filterIsInstance<TextView>().map { it.text.toString() }.toList()

    /** Presses the key whose label is exactly [label] for [ms]; returns what it typed. */
    private fun press(label: String, ms: Long = 20L): String {
        val tv = descendants(keys).filterIsInstance<TextView>().first { it.text.toString() == label }
        val key: View = (tv.parent as FrameLayout).getChildAt(0)
        val at = SystemClock.uptimeMillis()
        key.dispatchTouchEvent(MotionEvent.obtain(at, at, MotionEvent.ACTION_DOWN, key.width / 2f, key.height / 2f, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        key.dispatchTouchEvent(MotionEvent.obtain(at, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, key.width / 2f, key.height / 2f, 0))
        idle()
        return typed.removeLastOrNull() ?: error("the key $label typed nothing")
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private companion object {
        val PHONES = listOf("tr-TR", "en-US")
        /** Past the keyboard's long-press delay (300 ms). */
        const val LONG_PRESS_MS = 400L
    }
}
