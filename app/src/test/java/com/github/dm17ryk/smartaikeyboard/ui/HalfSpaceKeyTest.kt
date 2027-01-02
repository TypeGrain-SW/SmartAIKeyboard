package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.ime.TestPacks
import com.github.dm17ryk.smartaikeyboard.layout.ScriptMarks
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The Persian half-space key types on the release itself, as a letter does (#1291). */
@RunWith(RobolectricTestRunner::class)
class HalfSpaceKeyTest {
    private val controller = Robolectric.buildActivity(Activity::class.java)
    private val activity = controller.setup().get()
    private val typed = mutableListOf<String>()
    private lateinit var keyboard: DynamicKeyboardView

    @Before
    fun setUp() {
        TestPacks.install(activity, "fa")
        val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(keys) })
        keyboard = DynamicKeyboardView(activity) { ev -> ev.text?.let(typed::add) }.apply {
            style = KeyboardStyle(entrance = false, keyPreview = false)
            scriptMarks = ScriptMarks.of("fa")
            buildInto(keys, KeyboardLanguages(activity).layouts("fa").single().spec)
            pauseLights()
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        keyboard.pauseLights()
        controller.close()
        TestPacks.clear(activity)
    }

    private val halfSpace: View get() = keyboard.lensTargetsForTests.single { it.nameRes == R.string.key_name_half_space }.view
    private val letter: View get() = keyboard.lensTargetsForTests.first { it.character && it.label() == "خ" }.view

    private fun touch(key: View, action: Int, x: Float = key.width / 2f) {
        val now = SystemClock.uptimeMillis()
        key.dispatchTouchEvent(MotionEvent.obtain(now, now, action, x, key.height / 2f, 0))
    }

    @Test
    fun `a finger that slides off the key still types it`() {
        touch(halfSpace, MotionEvent.ACTION_DOWN)
        touch(halfSpace, MotionEvent.ACTION_MOVE, x = halfSpace.width * 4f)
        touch(halfSpace, MotionEvent.ACTION_UP, x = halfSpace.width * 4f)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(ScriptMarks.HALF_SPACE), typed)
    }

    @Test
    fun `it comes before the next letter when the phone is busy`() {
        shadowOf(Looper.getMainLooper()).pause()
        for (key in listOf(halfSpace, letter)) {
            touch(key, MotionEvent.ACTION_DOWN)
            touch(key, MotionEvent.ACTION_UP)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(ScriptMarks.HALF_SPACE, "خ"), typed)
    }

    @Test
    fun `a click of a screen reader types it once, a cancelled touch nothing`() {
        touch(halfSpace, MotionEvent.ACTION_DOWN)
        touch(halfSpace, MotionEvent.ACTION_CANCEL)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(emptyList<String>(), typed)
        halfSpace.performClick()
        assertEquals(listOf(ScriptMarks.HALF_SPACE), typed)
    }
}
