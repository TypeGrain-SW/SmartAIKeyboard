package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * What a screen reader is told about each key (#1211): a key with a picture or a function instead of a
 * letter has a name of its own from the app's texts, on every page of every language, and the name follows
 * the picture (Shift's state, Enter's action).
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
class KeyNamesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private enum class Page { LETTERS, NUM, SYM, PAD_NUMBER, PAD_PHONE, PAD_DATE }

    /** A built page and its keyboard, with what its keys sent since the last [take]. */
    private class Built(val keyboard: DynamicKeyboardView, val keys: List<View>, val sent: MutableList<String>) {
        fun take(): List<String> = sent.toList().also { sent.clear() }
    }

    @Test
    fun `every key of every page and language has a name`() = checkAll()

    @Test
    @Config(qualifiers = "+ru")
    fun `every key has a name in Russian`() = checkAll()

    @Test
    @Config(qualifiers = "+iw")
    fun `every key has a name in Hebrew`() = checkAll()

    private fun checkAll() {
        val pages = KeyboardLanguage.all(context).map { Page.LETTERS to it } + Page.entries.filter { it != Page.LETTERS }.map { it to null }
        for ((page, language) in pages) for (tablet in listOf(false, true)) for (blank in listOf(false, true)) {
            val built = build(page, language, tablet, KeyboardStyle(blankKeys = blank))
            val what = "$page ${language?.label.orEmpty()} tablet=$tablet blank=$blank"
            assertTrue("$what: keys", built.keys.size > 10)
            built.keys.forEachIndexed { i, key ->
                // A letter or sign is read from what is written on it, or, where it is drawn blank (only
                // the letter pages are), from its own name; any other key says what it does.
                val name = if (key is FrameLayout && key !is SpaceBarView && !(blank && page == Page.LETTERS)) written(key) else key.contentDescription?.toString()
                assertTrue("$what: key $i (${key.javaClass.simpleName} ${written(key)}) has no name", !name.isNullOrBlank())
            }
        }
    }

    @Test
    fun `each function key says what it does`() {
        val english = KeyboardLanguage.all(context).first { it.spec.lang == "en" }
        fun names(page: Page, tablet: Boolean = false) = functionNames(build(page, english.takeIf { page == Page.LETTERS }, tablet))
        val space = "Space, ${english.name}"
        assertEquals(listOf("Shift off", "Delete", "Numbers", "Emoji", space, "Enter"), names(Page.LETTERS))
        assertEquals(
            listOf("Shift off", "Delete", "Numbers", "Emoji", "Cursor left", space, "Cursor right", "Enter"),
            names(Page.LETTERS, tablet = true),
        )
        assertEquals(listOf("More symbols", "Delete", "Back to letters", "Emoji", space, "Enter"), names(Page.NUM))
        assertEquals(listOf("Numbers", "Delete", "Back to letters", "Emoji", space, "Enter"), names(Page.SYM))
        assertEquals(listOf("Delete", "Enter", "Back to letters", "Space"), names(Page.PAD_NUMBER))
        assertEquals(listOf("Delete", "Enter", "Back to letters"), names(Page.PAD_PHONE))
    }

    @Test
    fun `Shift says its state as it changes`() {
        val built = build(Page.LETTERS, KeyboardLanguage.all(context).first { it.spec.lang == "en" })
        val shift = built.keys.filterIsInstance<ImageButton>().first()
        assertEquals("Shift off", shift.contentDescription)
        touch(shift, holdMs = 0)
        assertEquals("Shift on", shift.contentDescription)
        touch(shift, holdMs = 0)
        assertEquals("Shift off", shift.contentDescription)
        touch(shift, holdMs = 1_000)
        assertEquals("Caps Lock on", shift.contentDescription)
        touch(shift, holdMs = 0)
        assertEquals("Shift off", shift.contentDescription)
        built.keyboard.setAutoShift(true)
        assertEquals("Shift on", shift.contentDescription)
    }

    @Test
    fun `Enter says what it does in the field`() {
        val actions = mapOf(
            EditorInfo.IME_ACTION_UNSPECIFIED to "Enter",
            EditorInfo.IME_ACTION_NONE to "Enter",
            EditorInfo.IME_ACTION_SEARCH to "Search",
            EditorInfo.IME_ACTION_SEND to "Send",
            EditorInfo.IME_ACTION_GO to "Go",
            EditorInfo.IME_ACTION_NEXT to "Next",
            EditorInfo.IME_ACTION_DONE to "Done",
        )
        for ((action, name) in actions) for (page in listOf(Page.NUM, Page.PAD_NUMBER)) {
            val built = build(page, null, enterAction = action)
            val names = functionNames(built)
            assertTrue("$page, action $action: $name in $names", name in names)
        }
    }

    @Test
    fun `a screen reader's click on any key does what a tap does, once`() {
        val pages = KeyboardLanguage.all(context).map { Page.LETTERS to it } + Page.entries.filter { it != Page.LETTERS }.map { it to null }
        for ((page, language) in pages) for (tablet in listOf(false, true)) {
            val built = build(page, language, tablet)
            built.keys.forEachIndexed { i, key ->
                val what = "$page ${language?.label.orEmpty()} tablet=$tablet key $i (${key.contentDescription ?: written(key)})"
                // A letter's touches go to its keycap, under the label.
                val touched = if (key is FrameLayout && key !is SpaceBarView) key.getChildAt(0) else key
                val isShift = key.contentDescription == "Shift off"
                touch(touched, holdMs = 0)
                val tapped = built.take()
                if (isShift) {
                    assertEquals("$what: tapped", "Shift on", key.contentDescription)
                    touch(touched, holdMs = 0)
                } else {
                    assertEquals("$what: a tap sends one key: $tapped", 1, tapped.count { !it.startsWith("down ") })
                }
                val node = key.createAccessibilityNodeInfo()
                assertTrue("$what: not clickable for a screen reader", node.isClickable)
                assertTrue("$what: its node has no name", !node.contentDescription.isNullOrBlank())
                val offered = key.createAccessibilityNodeInfo().actionList.mapNotNull { it.label?.toString() }
                val extras = built.keyboard.lensTargetsForTests.single { it.view === touched }.extras()
                assertEquals("$what: the long press's characters", extras, offered)
                click(key)
                assertEquals("$what: clicked", tapped, built.take())
                if (isShift) {
                    assertEquals("$what: clicked", "Shift on", key.contentDescription)
                    click(key)
                    assertEquals("$what: clicked again", "Shift off", key.contentDescription)
                }
            }
        }
    }

    @Test
    fun `a long click on Shift is Caps Lock and a key offers its other characters`() {
        val built = build(Page.LETTERS, KeyboardLanguage.all(context).first { it.spec.lang == "en" })
        val shift = built.keys.filterIsInstance<ImageButton>().first()
        assertTrue(shift.createAccessibilityNodeInfo().isLongClickable)
        shift.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null)
        assertEquals("Caps Lock on", shift.contentDescription)
        shift.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null)
        assertEquals("Shift off", shift.contentDescription)

        val e = built.keys.first { it.createAccessibilityNodeInfo().contentDescription?.toString() == "e" }
        fun offered() = e.createAccessibilityNodeInfo().actionList.filter { it.label != null }
        val small = offered()
        assertTrue("e offers nothing", small.isNotEmpty())
        built.take()
        e.performAccessibilityAction(small.last().id, null)
        assertEquals(listOf("down e", "${small.last().label} auto=false"), built.take())
        // As Shift shows them, and the key's name with them.
        click(shift)
        assertEquals("E", e.createAccessibilityNodeInfo().contentDescription.toString())
        assertEquals(small.map { it.label.toString().uppercase() }, offered().map { it.label.toString() })
    }

    private fun click(key: View) {
        key.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null)
        idle()
    }

    private fun functionNames(built: Built): List<String?> =
        built.keys.filter { it is ImageButton || it is Button || it is SpaceBarView }.map { it.contentDescription?.toString() }

    private fun written(key: View): String = when (key) {
        is TextView -> key.text.toString()
        is ViewGroup -> (0 until key.childCount).joinToString("") { written(key.getChildAt(it)) }
        else -> ""
    }

    private fun touch(key: View, holdMs: Long) {
        val down = SystemClock.uptimeMillis()
        key.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, 1f, 1f, 0))
        if (holdMs > 0) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(holdMs))
        key.dispatchTouchEvent(MotionEvent.obtain(down, down + holdMs, MotionEvent.ACTION_UP, 1f, 1f, 0))
        idle()
    }

    /** [page] set up as the keyboard sets it up; its keys row by row, left to right. */
    private fun build(
        page: Page,
        language: KeyboardLanguage?,
        tablet: Boolean = false,
        style: KeyboardStyle = KeyboardStyle(),
        enterAction: Int = EditorInfo.IME_ACTION_UNSPECIFIED,
    ): Built {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val sent = mutableListOf<String>()
        // Without where and when the finger was: a click has no finger.
        val keyboard = DynamicKeyboardView(activity) { sent += "${it.special ?: it.text} auto=${it.autoCapital}" }
        keyboard.onKeyDown = { sent += "down $it" }
        keyboard.style = style.copy(entrance = false)
        keyboard.onTablet = tablet
        keyboard.enterAction = enterAction
        language?.let { keyboard.langLabel = it.name }
            ?: run { keyboard.langLabel = KeyboardLanguage.all(context).first { it.spec.lang == "en" }.name }
        val spec: KeyboardSpec = when (page) {
            Page.LETTERS -> KeyboardLoader.load(context, language!!.resId)
            Page.NUM -> KeyboardLoader.load(context, R.xml.digits)
            Page.SYM -> KeyboardLoader.load(context, R.xml.symbols)
            Page.PAD_NUMBER -> KeyboardLoader.load(context, R.xml.pad_number)
            Page.PAD_PHONE -> KeyboardLoader.load(context, R.xml.pad_phone)
            Page.PAD_DATE -> KeyboardLoader.load(context, R.xml.pad_datetime)
        }
        if (page == Page.NUM || page == Page.SYM) {
            keyboard.symbolPage = true
            keyboard.bottomModeLabel = "ABC"
            keyboard.bottomModeToggle = SpecialKey.MODE_ALPHA
            keyboard.leftEdgeLabel = if (page == Page.NUM) "{&=" else "123"
            keyboard.leftEdgeToggle = if (page == Page.NUM) SpecialKey.MODE_SYM else SpecialKey.MODE_NUM
        }
        if (page >= Page.PAD_NUMBER) keyboard.buildPadInto(container, spec, 3) else keyboard.buildInto(container, spec)
        keyboard.pauseLights()
        idle()
        val keys = (0 until container.childCount).map { container.getChildAt(it) }.filterIsInstance<LinearLayout>().flatMap { row ->
            // Each key sits in a frame that takes the gaps round it.
            (0 until row.childCount).map { (row.getChildAt(it) as ViewGroup).getChildAt(0) }
        }
        return Built(keyboard, keys, sent)
    }
}
