package com.github.dm17ryk.smartaikeyboard.settings

import android.graphics.Rect
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import com.github.dm17ryk.smartaikeyboard.screenshots.AppDialog
import com.github.dm17ryk.smartaikeyboard.screenshots.DialogWords
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.onSmallPhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * The app's dialogs with a field and the keyboard open, as the system shows them (#1239). Robolectric has no
 * keyboard, so the keyboard's insets go through Android's own WindowLayout, which gives a real window its
 * frame from what the window asked for; a window that did not ask to be made smaller is only moved.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DialogKeyboardInsetsTest {

    @Test
    fun `upright at a normal font`() = check(1f, 360, 640)

    @Test
    fun `upright at a 200 percent font`() = check(2f, 360, 640)

    @Test
    fun `sideways at a normal font`() = check(1f, 640, 360)

    @Test
    fun `sideways at a 200 percent font`() = check(2f, 640, 360)

    /** Android 17 does not always tell a dialog its new size: it asks for it when the keyboard has settled. */
    @Test
    fun `the window is laid out again when the keyboard has settled`() = onSmallPhone("en", 1f) { activity ->
        val dialog = AppDialog.NEVER_SUGGEST.open(activity)
        val decor = dialog.window!!.decorView
        fun end(types: Int) = View::class.java.getDeclaredMethod("dispatchWindowInsetsAnimationEnd", WindowInsetsAnimation::class.java)
            .apply { isAccessible = true }.invoke(decor, WindowInsetsAnimation(types, null, 0))
        val panel = dialog.findViewById<View>(androidx.appcompat.R.id.parentPanel)!!
        end(WindowInsets.Type.statusBars())
        assertFalse("the bars do not matter", panel.isLayoutRequested)
        end(WindowInsets.Type.ime())
        assertTrue("the keyboard does", panel.isLayoutRequested)
        dialog.dismiss()
    }

    private fun check(fontScale: Float, width: Int, height: Int) {
        val found = mutableListOf<String>()
        for (language in listOf("en", "ru", "iw")) {
            for (which in AppDialog.entries) {
                onSmallPhone(language, fontScale, height, width) { activity ->
                    val dialog = which.open(activity)
                    found += problems(dialog, width, height).map { "$which, $language: $it" }
                    dialog.dismiss()
                }
            }
        }
        assertEquals("", found.joinToString("\n"))
    }

    private fun problems(dialog: AlertDialog, width: Int, height: Int): List<String> {
        val decor = dialog.window!!.decorView
        val density = decor.resources.displayMetrics.density
        val fields = descendants(decor).filterIsInstance<EditText>().filter { it.isShown }.toList()
        if (fields.isEmpty()) return emptyList()
        fields.first().requestFocus()
        idle()
        val keyboardTop = height - if (width > height) KEYBOARD_SIDEWAYS_DP else KEYBOARD_DP
        val frame = frameWithKeyboard(decor, (width * density).toInt(), (height * density).toInt(), (keyboardTop * density).toInt())
        // The system gives the window the frame's size, and the views lay themselves out in it.
        dialog.window!!.setLayout(frame.width(), frame.height())
        idle()
        val seen = (keyboardTop * density).toInt() - frame.top
        val found = mutableListOf<String>()
        fun inView(view: View, name: String) {
            val shown = Rect().takeIf { view.getGlobalVisibleRect(it) } ?: Rect()
            val inWindow = IntArray(2).also { view.getLocationInWindow(it) }[1]
            val covered = inWindow + view.height > seen
            if (covered || shown.height() < view.height) {
                found += "$name shows ${shown.height() / density} of ${view.height / density} dp${if (covered) ", under the keyboard" else ""}"
            }
        }
        fun reachable(view: View, name: String) {
            view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true)
            idle()
            inView(view, name)
        }
        inView(fields.first(), "without scrolling, the field in use")
        fields.forEachIndexed { i, field ->
            field.requestFocus()
            reachable(field, "field $i")
        }
        DialogWords.BUTTONS.mapNotNull { dialog.getButton(it) as Button? }.filter { it.isShown }
            .forEach { reachable(it, "'${it.text}'") }
        return found
    }

    /** The frame that Android gives the window of [decor] when the keyboard covers the screen from [keyboardTop] down. */
    private fun frameWithKeyboard(decor: View, width: Int, height: Int, keyboardTop: Int): Rect {
        val root = View::class.java.getMethod("getViewRootImpl").invoke(decor)!!
        // The window's wishes as the system gets them: the adjust mode is settled by now.
        val asked = root.javaClass.getDeclaredField("mWindowAttributes").apply { isAccessible = true }.get(root) as WindowManager.LayoutParams
        val screen = Rect(0, 0, width, height)
        val state = Class.forName("android.view.InsetsState").getConstructor().newInstance()
        state.javaClass.getMethod("setDisplayFrame", Rect::class.java).invoke(state, screen)
        val source = Class.forName("android.view.InsetsSource")
        val ime = state.javaClass.getMethod("getOrCreateSource", Int::class.java, Int::class.java)
            .invoke(state, source.getField("ID_IME").getInt(null), WindowInsets.Type.ime())
        source.getMethod("setFrame", Rect::class.java).invoke(ime, Rect(0, keyboardTop, width, height))
        source.getMethod("setVisible", Boolean::class.java).invoke(ime, true)
        val frames = Class.forName("android.window.ClientWindowFrames").getConstructor().newInstance()
        val layout = Class.forName("android.view.WindowLayout")
        layout.methods.first { it.name == "computeFrames" }.invoke(
            layout.getConstructor().newInstance(), asked, state, Rect(screen), screen, WINDOWING_MODE_FULLSCREEN,
            decor.width, decor.height, WindowInsets.Type.ime() or WindowInsets.Type.systemBars(), 1f, frames,
        )
        return Rect(frames.javaClass.getField("frame").get(frames) as Rect)
    }

    private companion object {
        const val KEYBOARD_DP = 300
        const val KEYBOARD_SIDEWAYS_DP = 200
        const val WINDOWING_MODE_FULLSCREEN = 1
    }
}
