package com.github.dm17ryk.smartaikeyboard.settings

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** The wizard's last page on a small phone (#1251): "Try it here" stays in sight above the open keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w320dp-h533dp-port-hdpi")
class WizardSmallScreenTest {
    private lateinit var controller: ActivityController<SettingsActivity>
    private val activity get() = controller.get()
    private val scroll get() = views<PageScrollView>().first()
    private val field get() = views<EditText>().first { it.isShown }
    private val done get() = views<Button>().first { it.isShown && it.text.toString() == activity.getString(R.string.common_done) }

    private inline fun <reified T : View> views() = descendants(activity.window.decorView).filterIsInstance<T>()

    @Before
    fun keyboardIsReady() {
        FirstRunHelp.keyboardReadyForTests = true
    }

    @After
    fun close() {
        runCatching { controller.pause().stop().destroy() }
        idle()
        RuntimeEnvironment.setFontScale(1f)
        WizardUi.open(WizardPage.KEYBOARD)
        FirstRunHelp.keyboardReadyForTests = null
    }

    private fun launch() {
        FirstRunHelp.wizard(ApplicationProvider.getApplicationContext()).finish() // opened below, not by itself
        controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        idle()
        WizardUi.open(WizardPage.READY)
        activity.open(SettingsPage.WIZARD)
        idle()
    }

    /** The keyboard with the navigation bar under it takes [dp] of the window; 0: it is closed. */
    private fun keyboard(dp: Int) {
        val px = (dp * activity.resources.displayMetrics.density).toInt()
        val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px)).build()
        ViewCompat.dispatchApplyWindowInsets(scroll.parent as View, insets)
        repeat(3) { idle() }
    }

    private fun inSight(view: View): Int = Rect().let { if (view.getGlobalVisibleRect(it)) it.height() else 0 }

    private fun pinned(view: View) = generateSequence(view.parent) { it.parent }.none { it === scroll }

    private fun theFieldStaysInSight(fontScale: Float) {
        RuntimeEnvironment.setFontScale(fontScale)
        launch()
        assertTrue("the button is not at the bottom at first", pinned(done))
        val side = Rect().also { done.getGlobalVisibleRect(it) }.left
        field.requestFocus()
        keyboard(HIGH_KEYBOARD_DP)
        assertEquals("the field is cut: ${scroll.height} px of page", field.height, inSight(field))
        assertFalse("the button still takes the field's room", pinned(done))

        // The button is one scroll away, as wide as before.
        scroll.scrollTo(0, (scroll.getChildAt(0) as ViewGroup).height)
        idle()
        assertTrue("the button is out of reach", inSight(done) > 0)
        assertEquals(side, Rect().also { done.getGlobalVisibleRect(it) }.left)

        keyboard(0)
        assertTrue("the button did not come back", pinned(done))
        assertEquals(done.height, inSight(done))
        assertEquals(side, Rect().also { done.getGlobalVisibleRect(it) }.left)
    }

    @Test
    fun `the field stays in sight above the keyboard`() = theFieldStaysInSight(1f)

    @Test
    fun `the field stays in sight at text size 200 too`() = theFieldStaysInSight(2f)

    @Test
    fun `where the whole field does not fit, the line being typed is in sight`() {
        RuntimeEnvironment.setFontScale(2f)
        launch()
        field.requestFocus()
        field.setText("hello")
        field.setSelection(5)
        keyboard(SHORTEST_DP)
        assertTrue("${scroll.height} px hold the whole field", scroll.height < field.height)
        val line = Rect().also { field.getFocusedRect(it) }
        val at = "scroll ${scroll.scrollY} of ${scroll.getChildAt(0).height}, ${scroll.height} px high; field ${field.top}..${field.bottom}, focus ${field.isFocused}, line $line"
        val seen = Rect().also { assertTrue(at, field.getLocalVisibleRect(it)) }
        assertTrue("the line $line is not in $seen", seen.top <= line.top + field.lineHeight / 4 && seen.bottom >= line.bottom - field.lineHeight / 4)
    }

    @Test
    fun `with room enough for both the button keeps its place`() {
        launch()
        field.requestFocus()
        keyboard(KEYBOARD_DP)
        assertTrue(pinned(done))
        assertEquals(field.height, inSight(field))
        assertEquals(done.height, inSight(done))
    }

    private companion object {
        /** On 480x800 at 240 dpi: the keys, the suggestions and the navigation bar. */
        const val KEYBOARD_DP = 315
        /** Higher keys: the field does not fit above the button any more. */
        const val HIGH_KEYBOARD_DP = 365

        /** So much of the window that the page has less than the field's height at text size 200 %. */
        const val SHORTEST_DP = 430
    }
}
