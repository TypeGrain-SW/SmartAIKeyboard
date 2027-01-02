package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.engine.ArabicLetters
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.ime.TestPacks
import com.github.dm17ryk.smartaikeyboard.layout.ScriptMarks
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** A vowel mark is shown on a stroke, or it could not be seen; the stroke is never typed (#1291). */
@RunWith(RobolectricTestRunner::class)
class VowelMarkPickTest {
    private val controller = Robolectric.buildActivity(Activity::class.java)
    private val activity = controller.setup().get()
    private val typed = mutableListOf<String>()
    private var wanted = ""
    private var keyboard: DynamicKeyboardView? = null

    @After
    fun tearDown() {
        keyboard?.pauseLights()
        controller.close()
        TestPacks.clear(activity)
    }

    @Test
    fun `a vowel mark picked by a long press or with the lens is typed without its stroke`() {
        for (lang in listOf("ar", "fa", "ur")) {
            val keys = show(lang)
            val spec = KeyboardLanguages(activity).layouts(lang).single().spec
            val marks = spec.rows.flatMap { it.keys }.flatMap { key -> key.options.filter { ScriptMarks.shown(it) != it }.map { key.label to it } }
            assertTrue("$lang has vowel marks", marks.any { ArabicLetters.isVowelMark(it.second.single()) })
            for ((label, mark) in marks) {
                wanted = mark
                assertEquals("$lang $label long press", mark, longPress(keys, label))
                val target = keyboard!!.lensTargetsForTests.first { it.character && it.label() == label }
                assertEquals("$lang $label lens label", ScriptMarks.shown(mark), target.extras().first())
                target.typeExtra(0)
                assertEquals("$lang $label lens", mark, typed.removeLastOrNull())
            }
        }
    }

    private fun show(lang: String): LinearLayout {
        keyboard?.pauseLights()
        TestPacks.install(activity, lang)
        val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(keys) })
        keyboard = DynamicKeyboardView(activity) { ev -> ev.text?.let(typed::add) }.apply {
            style = KeyboardStyle(entrance = false, keyPreview = false)
            // The mark under test stands first, over the key.
            longPressOrder = object : DynamicKeyboardView.LongPressOrder {
                override fun order(page: String, key: String, options: List<String>) = options.sortedByDescending { it == wanted }
                override fun picked(page: String, key: String, option: String) = assertEquals(wanted, option)
            }
            buildInto(keys, KeyboardLanguages(activity).layouts(lang).single().spec)
            pauseLights()
        }
        shadowOf(Looper.getMainLooper()).idle()
        return keys
    }

    private fun longPress(keys: LinearLayout, label: String): String {
        val cell = descendants(keys).filterIsInstance<TextView>().first { it.text.toString() == label }.parent as FrameLayout
        val key = cell.getChildAt(0)
        val at = SystemClock.uptimeMillis()
        key.dispatchTouchEvent(MotionEvent.obtain(at, at, MotionEvent.ACTION_DOWN, key.width / 2f, key.height / 2f, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        key.dispatchTouchEvent(MotionEvent.obtain(at, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, key.width / 2f, key.height / 2f, 0))
        shadowOf(Looper.getMainLooper()).idle()
        return typed.removeLastOrNull() ?: error("the long press on $label typed nothing")
    }
}
