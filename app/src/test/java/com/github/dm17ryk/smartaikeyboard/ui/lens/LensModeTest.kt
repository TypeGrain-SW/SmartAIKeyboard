package com.github.dm17ryk.smartaikeyboard.ui.lens

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.ime.LensSpeech
import com.github.dm17ryk.smartaikeyboard.ime.PadKind
import com.github.dm17ryk.smartaikeyboard.layout.CurrencyKey
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.GapFrame
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowTextToSpeech
import java.time.Duration
import java.util.Locale

/**
 * Lens mode on the real keys (#401): the focus follows the finger, the lens is above it, lifting types the
 * key in focus, a hold opens the extra characters picked the same way, and no gesture runs meanwhile.
 */
@RunWith(RobolectricTestRunner::class)
class LensModeTest {

    private lateinit var controller: ActivityController<Activity>
    private lateinit var activity: Activity
    private lateinit var keyboard: DynamicKeyboardView
    private lateinit var keys: LinearLayout
    private val events = mutableListOf<DynamicKeyboardView.KeyEvent>()
    private val voice = FakeVoice()

    private val lens get() = keyboard.lensForTests

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java)
        activity = controller.setup().get()
        keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(keys) })
        keyboard = DynamicKeyboardView(activity) { events += it }
        keyboard.lensMode = true
        build(KeyboardStyle(entrance = false, keyPreview = false))
    }

    @After
    fun tearDown() {
        keyboard.pauseLights()
        controller.close()
    }

    /** Every key's frame by what the lens names it, found once the keys are built. */
    private val frames = mutableMapOf<String, View>()

    private fun build(style: KeyboardStyle, page: () -> Unit = { keyboard.buildInto(keys, KeyboardLoader.load(activity, R.xml.layout_en_qwerty)) }) {
        keyboard.style = style
        page()
        idle()
        // A finger on each frame in turn, in lens mode: the key in focus names it.
        frames.clear()
        for (frame in descendants(keys).filterIsInstance<GapFrame>()) {
            down(frame)
            lens.focusedLabel?.let { frames.putIfAbsent(it, frame) }
            send(frame, MotionEvent.ACTION_CANCEL, centreOf(frame))
        }
        assertFalse(keyboard.lensOpen)
    }

    @Test
    fun `the focus is the key under the finger and follows it, nothing typed meanwhile`() {
        down(key("q"))
        assertTrue(keyboard.lensOpen)
        assertEquals("q", lens.focusedLabel)
        move(key("w"))
        assertEquals("w", lens.focusedLabel)
        move(key("p"))
        assertEquals("p", lens.focusedLabel)
        move(key("a"))
        assertEquals("a", lens.focusedLabel)
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
    }

    @Test
    fun `lifting types the key in focus as a tap on its centre`() {
        down(key("q"))
        move(key("g"))
        up(key("g"))
        assertFalse(keyboard.lensOpen)
        val typed = events.single()
        assertEquals("g", typed.text)
        // Scored as a touch on its centre, and marked as a pick: the touch model learns nothing from it
        // (PersonalLearningTest: letters picked with the lens).
        assertEquals(Touch(0f, 0f, picked = true), typed.touch)
        assertNull("no hold, so the log shows no landing", typed.holdMs)
    }

    @Test
    fun `a function key does its tap`() {
        tap(name(R.string.key_name_delete))
        assertEquals(SpecialKey.DELETE, events.single().special)
        events.clear()
        tap(name(R.string.key_name_enter))
        assertEquals(SpecialKey.ENTER, events.single().special)
        events.clear()
        tap(name(R.string.key_name_space))
        assertEquals(SpecialKey.SPACE, events.single().special)
    }

    @Test
    fun `the emoji key is back, and the lens picks it`() {
        tap(name(R.string.key_name_emoji))
        assertEquals(SpecialKey.EMOJI, events.single().special)
    }

    @Test
    fun `lifting off the keys cancels`() {
        val start = key("q")
        down(start)
        val above = screenOf(keys).let { floatArrayOf(it[0] + 50f, it[1] - 40f) }
        moveTo(start, above)
        upAt(start, above)
        assertFalse(keyboard.lensOpen)
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
    }

    @Test
    fun `a hold opens the extra characters, and sliding to one and lifting types it`() {
        val c = key("c")
        down(c)
        idleFor(keyboard.style.lensHoldMs.toLong())
        assertTrue("open after the lens's hold time", lens.extrasOpen)
        val cells = lens.extraCells
        assertTrue(cells.size >= 2)
        assertNull("the finger is still on the key", lens.focusedExtra)
        val second = toScreen(cells[1].centre)
        moveTo(c, second)
        val picked = lens.focusedExtra
        assertNotNull(picked)
        upAt(c, second)
        assertFalse(keyboard.lensOpen)
        assertEquals(picked, events.single().text)
    }

    @Test
    fun `the extra characters open at 1000 ms by default, not at 999, whatever the ordinary long press is (#682)`() {
        for (longPress in listOf(KeyboardStyle.LONG_PRESS_RANGE.first, KeyboardStyle.LONG_PRESS_RANGE.last)) {
            build(keyboard.style.copy(longPressMs = longPress))
            val c = key("c")
            down(c)
            idleFor(999)
            assertFalse("still closed at 999 ms", lens.extrasOpen)
            idleFor(1)
            assertTrue("open at 1000 ms", lens.extrasOpen)
            upAt(c, centreOf(c))
        }
    }

    @Test
    fun `the time set for the lens is the one it waits (#682)`() {
        for (ms in listOf(KeyboardStyle.LENS_HOLD_RANGE.first, KeyboardStyle.LENS_HOLD_RANGE.last)) {
            build(keyboard.style.copy(lensHoldMs = ms))
            val c = key("c")
            down(c)
            idleFor(ms - 1L)
            assertFalse("still closed before $ms ms", lens.extrasOpen)
            idleFor(1)
            assertTrue("open at $ms ms", lens.extrasOpen)
            upAt(c, centreOf(c))
        }
    }

    @Test
    fun `another key starts the hold again, shaking on the same key does not (#682)`() {
        val c = key("c")
        down(c)
        idleFor(900)
        // By the clock: each frame drawn meanwhile moves it a little too.
        val since = SystemClock.uptimeMillis()
        move(key("e"))
        idleFor(500)
        // The finger shakes on "e": the count goes on.
        val e = centreOf(key("e"))
        for (d in listOf(3f, -3f, 2f, 0f)) moveTo(c, floatArrayOf(e[0] + d, e[1] - d))
        idleFor(since + 999 - SystemClock.uptimeMillis())
        assertFalse("999 ms on the new key", lens.extrasOpen)
        idleFor(1)
        assertTrue("1000 ms on the new key, shaking included", lens.extrasOpen)
        assertEquals("e", lens.focusedLabel)
    }

    @Test
    fun `with the extra characters open, lifting away from them cancels`() {
        val c = key("c")
        down(c)
        idleFor(keyboard.style.lensHoldMs.toLong())
        assertTrue(lens.extrasOpen)
        upAt(c, centreOf(c))
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
    }

    @Test
    fun `a hold on a key without extra characters does nothing more`() {
        val space = keyNamed(name(R.string.key_name_space))
        down(space)
        idleFor(keyboard.style.lensHoldMs.toLong())
        assertFalse(lens.extrasOpen)
        up(space)
        assertEquals(SpecialKey.SPACE, events.single().special)
    }

    @Test
    fun `a capital auto caps put in is marked as the sentence's when picked with the lens (#605)`() {
        keyboard.setAutoShift(true)
        tap("u")
        val typed = events.single()
        assertEquals("U", typed.text)
        assertTrue("the corrector is told the capital is auto caps', as for a finger's tap", typed.autoCapital)
    }

    @Test
    fun `a capital from the user's own Shift is not marked as auto caps' when picked with the lens`() {
        tap(name(R.string.key_name_shift))
        events.clear()
        tap("u")
        val typed = events.single()
        assertEquals("U", typed.text)
        assertFalse(typed.autoCapital)
    }

    @Test
    fun `an extra character picked with the lens under auto caps is marked as the sentence's too`() {
        keyboard.setAutoShift(true)
        val c = key("c")
        down(c)
        idleFor(keyboard.style.lensHoldMs.toLong())
        assertTrue(lens.extrasOpen)
        val first = toScreen(lens.extraCells[0].centre)
        moveTo(c, first)
        upAt(c, first)
        assertTrue(events.single().autoCapital)
    }

    @Test
    fun `no gestures in lens mode - a slide on the space bar or from Delete only moves the focus`() {
        // Sliding along the space bar to Enter: no cursor moves or language switch, Enter is typed.
        slide(keyNamed(name(R.string.key_name_space)), keyNamed(name(R.string.key_name_enter)))
        assertEquals(listOf(SpecialKey.ENTER), events.map { it.special })
        events.clear()
        // Sliding left from Delete to "n": no words deleted, "n" is typed.
        slide(keyNamed(name(R.string.key_name_delete)), key("n"))
        assertEquals(listOf("n"), events.map { it.text })
        events.clear()
        // Sliding up from "b" past the top of the keys and back: no slide to the symbols, "b" is typed.
        val b = key("b")
        down(b)
        val top = screenOf(keys)[1].toFloat()
        moveTo(b, floatArrayOf(centreOf(b)[0], top + 2f))
        idleFor(30)
        moveTo(b, centreOf(b))
        up(b)
        assertEquals(listOf("b"), events.map { it.text })
    }

    /** A finger down on [from], slid in steps to [to] and lifted there. */
    private fun slide(from: View, to: View) {
        down(from)
        val a = centreOf(from)
        val z = centreOf(to)
        for (step in 1..STEPS) {
            val t = step / STEPS.toFloat()
            moveTo(from, floatArrayOf(a[0] + (z[0] - a[0]) * t, a[1] + (z[1] - a[1]) * t))
            idleFor(30)
        }
        upAt(from, z)
    }

    @Test
    fun `a second finger is ignored while one is down`() {
        down(key("q"))
        // A second finger on "p": its own frame gets its touches.
        val p = key("p")
        send(p, MotionEvent.ACTION_DOWN, centreOf(p))
        assertEquals("q", lens.focusedLabel)
        send(p, MotionEvent.ACTION_UP, centreOf(p))
        assertTrue(keyboard.lensOpen)
        up(key("q"))
        assertEquals("q", events.single().text)
    }

    @Test
    fun `two fingers on the space bar - only the first moves the focus, and its lift types`() {
        val space = keyNamed(name(R.string.key_name_space))
        val enter = centreOf(keyNamed(name(R.string.key_name_enter)))
        val n = centreOf(key("n"))
        val first = centreOf(space)
        val second = floatArrayOf(first[0] + 20f, first[1])
        pointers(space, MotionEvent.ACTION_DOWN, 0 to first)
        pointers(space, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0 to first, 1 to second)
        // The second finger moves to "n": the focus stays; the first moves to Enter: the focus follows it.
        pointers(space, MotionEvent.ACTION_MOVE, 0 to first, 1 to n)
        assertEquals(name(R.string.key_name_space), lens.focusedLabel)
        pointers(space, MotionEvent.ACTION_MOVE, 0 to enter, 1 to n)
        assertEquals(name(R.string.key_name_enter), lens.focusedLabel)
        // The first finger lifts on Enter: Enter is typed, the lens closes.
        pointers(space, MotionEvent.ACTION_POINTER_UP, 0 to enter, 1 to n)
        assertFalse(keyboard.lensOpen)
        assertEquals(listOf(SpecialKey.ENTER), events.map { it.special })
        // The second finger's moves and lift do nothing more.
        pointers(space, MotionEvent.ACTION_MOVE, 1 to first)
        pointers(space, MotionEvent.ACTION_UP, 1 to first)
        assertEquals(listOf(SpecialKey.ENTER), events.map { it.special })
    }

    @Test
    fun `two fingers on the space bar - the first lifting off the keys cancels, whatever the second does`() {
        val space = keyNamed(name(R.string.key_name_space))
        val first = centreOf(space)
        val second = floatArrayOf(first[0] + 20f, first[1])
        val above = screenOf(keys).let { floatArrayOf(it[0] + 50f, it[1] - 40f) }
        pointers(space, MotionEvent.ACTION_DOWN, 0 to first)
        pointers(space, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0 to first, 1 to second)
        pointers(space, MotionEvent.ACTION_MOVE, 0 to above, 1 to second)
        pointers(space, MotionEvent.ACTION_POINTER_UP, 0 to above, 1 to second)
        assertFalse(keyboard.lensOpen)
        pointers(space, MotionEvent.ACTION_UP, 1 to second)
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
    }

    @Test
    fun `a lift the system cancelled (a rejected palm) types nothing`() {
        val space = keyNamed(name(R.string.key_name_space))
        val first = centreOf(space)
        val second = floatArrayOf(first[0] + 20f, first[1])
        pointers(space, MotionEvent.ACTION_DOWN, 0 to first)
        pointers(space, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0 to first, 1 to second)
        pointers(space, MotionEvent.ACTION_POINTER_UP, FLAG_CANCELED, 0 to first, 1 to second)
        assertFalse(keyboard.lensOpen)
        pointers(space, MotionEvent.ACTION_UP, 1 to second)
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
        // One finger, its lift cancelled.
        val q = key("q")
        pointers(q, MotionEvent.ACTION_DOWN, 0 to centreOf(q))
        assertTrue(keyboard.lensOpen)
        pointers(q, MotionEvent.ACTION_UP, FLAG_CANCELED, 0 to centreOf(q))
        assertFalse(keyboard.lensOpen)
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
    }

    @Test
    fun `closed while a finger is down (the field changed), its lift types nothing`() {
        val q = key("q")
        down(q)
        move(key("w"))
        keyboard.closeLens()
        assertFalse(keyboard.lensOpen)
        move(key("e"))
        up(key("e"))
        assertFalse(keyboard.lensOpen)
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
        // The next touch is a new one.
        tap("r")
        assertEquals(listOf("r"), events.map { it.text })
    }

    @Test
    fun `off the keys past the hold time and back, a hold opens the extra characters again`() {
        val c = key("c")
        down(c)
        val above = screenOf(keys).let { floatArrayOf(centreOf(c)[0], it[1] - 40f) }
        moveTo(c, above)
        assertNull("no key in focus off the keys", lens.focusedLabel)
        idleFor(keyboard.style.lensHoldMs.toLong())
        assertFalse(lens.extrasOpen)
        moveTo(c, centreOf(c))
        assertEquals("c", lens.focusedLabel)
        idleFor(keyboard.style.lensHoldMs.toLong())
        assertTrue("a new hold on the key", lens.extrasOpen)
    }

    @Test
    fun `the currency key's extra characters - lifting in place types none`() {
        build(keyboard.style) { keyboard.buildInto(keys, CurrencyKey.applyTo(KeyboardLoader.load(activity, R.xml.digits), "$")) }
        // Its options open in three rows (here below the key; where none fits, over it: LensSessionTest).
        val currency = key("$")
        down(currency)
        idleFor(keyboard.style.lensHoldMs.toLong())
        assertTrue(lens.extrasOpen)
        assertTrue("three rows of options", lens.extraCells.map { it.top }.distinct().size >= 3)
        assertNull("none in focus as they open", lens.focusedExtra)
        moveTo(currency, centreOf(currency).let { floatArrayOf(it[0] + 1f, it[1] + 1f) })
        assertNull("not picked by staying put", lens.focusedExtra)
        up(currency)
        assertFalse(keyboard.lensOpen)
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
    }

    @Test
    fun `on the number pad's top row the lens is beside the finger, never over it`() {
        build(keyboard.style) { keyboard.buildPadInto(keys, KeyboardLoader.load(activity, PadKind.NUMBER.layout), 3) }
        val two = key("2")
        down(two)
        val frame = lens.frame!!
        val finger = centreIn(two)
        assertTrue("beside: $frame, finger at ${finger.toList()}", finger[0] < frame.left || finger[0] > frame.right)
        up(two)
        assertEquals("2", events.single().text)
        events.clear()
        // Near the key's right edge: still "2", and the lens shows the middle of the key, where "2" is drawn.
        val edge = centreOf(two).let { floatArrayOf(screenOf(two)[0] + two.width - 3f, it[1]) }
        send(two, MotionEvent.ACTION_DOWN, edge)
        assertEquals("2", lens.focusedLabel)
        val shown = lens.shownArea!!
        val middle = centreIn(two)[0]
        val label = 0.15f * two.width
        assertTrue("the label's middle in view: $shown, key middle at $middle", shown.left <= middle - label && shown.right >= middle + label)
        upAt(two, edge)
        assertEquals("2", events.single().text)
    }

    @Test
    fun `lifting in the room below the keys cancels`() {
        // Responsive keys off and a taller keyboard: an empty strip under the keys, still in their container.
        build(keyboard.style.copy(responsiveKeys = false, heightPct = KeyboardStyle.HEIGHT_RANGE.last))
        val space = keyNamed(name(R.string.key_name_space))
        val rowsBottom = screenOf(space)[1] + space.height
        val keysBottom = screenOf(keys)[1] + keys.height
        assertTrue("room below the keys: $rowsBottom < $keysBottom", keysBottom - rowsBottom > 10)
        down(space)
        val strip = floatArrayOf(centreOf(space)[0], keysBottom - 4f)
        moveTo(space, strip)
        upAt(space, strip)
        assertFalse(keyboard.lensOpen)
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
    }

    @Test
    fun `the lens is above the finger, as far as the setting says`() {
        val space = keyNamed(name(R.string.key_name_space))
        val finger = centreIn(space)
        val density = activity.resources.displayMetrics.density
        build(keyboard.style.copy(lensOffsetDp = 0))
        down(keyNamed(name(R.string.key_name_space)))
        val low = lens.frame!!
        up(keyNamed(name(R.string.key_name_space)))
        build(keyboard.style.copy(lensOffsetDp = 40))
        down(keyNamed(name(R.string.key_name_space)))
        val high = lens.frame!!
        assertEquals("the lens's bottom at the finger", finger[1], low.bottom, 1f)
        assertEquals("40 dp higher", 40f * density, low.bottom - high.bottom, 1f)
        assertTrue("above the finger", high.bottom < finger[1])
    }

    @Test
    fun `on the top row the lens is beside the finger`() {
        val t = key("t")
        down(t)
        val frame = lens.frame!!
        val finger = centreIn(t)
        assertTrue("beside: $frame, finger at ${finger.toList()}", finger[0] < frame.left || finger[0] > frame.right)
    }

    @Test
    fun `lens mode off, the keys type as usual`() {
        keyboard.lensMode = false
        val q = key("q")
        down(q)
        assertFalse(keyboard.lensOpen)
        up(q)
        assertEquals("q", events.single().text)
    }

    @Test
    fun `with TalkBack exploring by touch, lens mode stays out of the way`() {
        val a11y = activity.getSystemService(AccessibilityManager::class.java)
        shadowOf(a11y).setEnabled(true)
        shadowOf(a11y).setTouchExplorationEnabled(true)
        val q = key("q")
        down(q)
        assertFalse(keyboard.lensOpen)
        up(q)
        assertEquals("q", events.single().text)
    }

    @Test
    fun `the voice hears the key in focus, the extras opening and the extra in focus`() {
        keyboard.lensVoice = voice
        down(key("q"))
        move(keyNamed(name(R.string.key_name_delete)))
        assertEquals(listOf("key q 0", "key ${name(R.string.key_name_delete)} ${R.string.key_name_delete}"), voice.said)
        up(keyNamed(name(R.string.key_name_delete)))
        voice.said.clear()
        val c = key("c")
        down(c)
        idleFor(keyboard.style.lensHoldMs.toLong())
        moveTo(c, toScreen(lens.extraCells[0].centre))
        assertEquals(listOf("key c 0", "extras", "extra ${lens.focusedExtra}"), voice.said)
    }

    @Test
    fun `off the keys the focus is lost, and a cancelled lift stops the voice`() {
        keyboard.lensVoice = voice
        val q = key("q")
        down(q)
        val above = screenOf(keys).let { floatArrayOf(it[0] + 50f, it[1] - 40f) }
        moveTo(q, above)
        assertEquals(listOf("key q 0", "lost"), voice.said)
        upAt(q, above)
        assertEquals(listOf("key q 0", "lost", "stop"), voice.said)
    }

    @Test
    fun `a lift on another key than the last move types that key, after showing and saying it`() {
        keyboard.lensVoice = voice
        val q = key("q")
        down(q)
        upAt(q, centreOf(key("w"))) // the last move was on "q"; the lift lands on "w"
        assertEquals(listOf("key q 0", "key w 0"), voice.said)
        assertEquals(listOf("w"), events.map { it.text })
    }

    @Test
    fun `a lift on another extra character than the last move types that one, after saying it`() {
        keyboard.lensVoice = voice
        val c = key("c")
        down(c)
        idleFor(keyboard.style.lensHoldMs.toLong())
        val cells = lens.extraCells
        moveTo(c, toScreen(cells[0].centre))
        val first = lens.focusedExtra!!
        moveTo(c, toScreen(cells[1].centre))
        val second = lens.focusedExtra!!
        moveTo(c, toScreen(cells[0].centre))
        voice.said.clear()
        upAt(c, toScreen(cells[1].centre))
        assertEquals(listOf("extra $second"), voice.said)
        assertEquals(listOf(second), events.map { it.text })
        assertTrue(first != second)
    }

    @Test
    fun `a key in focus while the speech engine starts is not said once the finger left the keys and lifted`() {
        ShadowTextToSpeech.addVoice(Voice("en-local", Locale.US, Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, false, emptySet()))
        keyboard.lensVoice = LensSpeech(activity, language = { "en" }, allowed = { true })
        val starting = ShadowTextToSpeech.getLastTextToSpeechInstance()
        val q = key("q")
        down(q) // "q" waits for the engine
        val above = screenOf(keys).let { floatArrayOf(it[0] + 50f, it[1] - 40f) }
        moveTo(q, above)
        upAt(q, above)
        shadowOf(starting).onInitListener.onInit(TextToSpeech.SUCCESS)
        assertEquals(emptyList<String>(), shadowOf(starting).spokenTextList)
        // Still on a key as the engine starts: that key is said.
        keyboard.lensVoice = LensSpeech(activity, language = { "en" }, allowed = { true })
        val next = ShadowTextToSpeech.getLastTextToSpeechInstance()
        down(key("w"))
        shadowOf(next).onInitListener.onInit(TextToSpeech.SUCCESS)
        assertEquals(listOf("w"), shadowOf(next).spokenTextList)
        up(key("w"))
    }

    @Test
    fun `Delete held before lens mode stops repeating at its lift, while a lens touch goes on (both through the keys)`() {
        keyboard.lensMode = false
        val delete = centreOf(keyNamed(name(R.string.key_name_delete)))
        // The lens finger goes to the space bar: no extra characters open while it stays down.
        val space = centreOf(keyNamed(name(R.string.key_name_space)))
        pointers(keys, MotionEvent.ACTION_DOWN, 0 to delete)
        idleFor(1000)
        assertTrue("Delete repeats while held", events.count { it.special == SpecialKey.DELETE } >= 2)
        // Lens mode turned on (its toolbar button), then a second finger on the space bar: a lens touch.
        keyboard.lensMode = true
        pointers(keys, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0 to delete, 1 to space)
        assertTrue(keyboard.lensOpen)
        assertEquals(name(R.string.key_name_space), lens.focusedLabel)
        // Delete lifts first: its key sees the lift and stops.
        pointers(keys, MotionEvent.ACTION_POINTER_UP, 0 to delete, 1 to space)
        val deletes = events.count { it.special == SpecialKey.DELETE }
        idleFor(1500)
        assertEquals("no more deletes after the lift", deletes, events.count { it.special == SpecialKey.DELETE })
        assertTrue(keyboard.lensOpen)
        pointers(keys, MotionEvent.ACTION_UP, 1 to space)
        assertFalse(keyboard.lensOpen)
        assertEquals("the lens typed a space", SpecialKey.SPACE, events.last().special)
    }

    @Test
    fun `with the largest offset, the lens beside the finger keeps its room`() {
        build(keyboard.style.copy(lensOffsetDp = KeyboardStyle.LENS_OFFSET_RANGE.last))
        val t = key("t")
        down(t)
        val frame = lens.frame!!
        val finger = centreIn(t)
        assertTrue("beside: $frame, finger at ${finger.toList()}", finger[0] < frame.left || finger[0] > frame.right)
        assertTrue("at least two keys wide: $frame, key ${t.width}", frame.width >= 2f * t.width)
    }

    @Test
    fun `a letter is typed as the lens showed it, also when Shift went off meanwhile`() {
        keyboard.setAutoShift(true)
        val a = key("a")
        down(a)
        assertEquals("A", lens.focusedLabel)
        keyboard.setAutoShift(false) // the editor moved the cursor: auto-Shift is off now
        up(a)
        assertEquals("A", events.single().text)
    }

    @Test
    fun `an extra character is typed as the lens showed it, also when Shift went off meanwhile`() {
        keyboard.setAutoShift(true)
        val c = key("c")
        down(c)
        idleFor(keyboard.style.lensHoldMs.toLong())
        assertTrue(lens.extrasOpen)
        // The first of its options that is a letter.
        val letter = lens.extraCells.map { toScreen(it.centre) }.firstOrNull { cell ->
            moveTo(c, cell)
            lens.focusedExtra.orEmpty().any(Char::isLetter)
        } ?: error("no letter among the extra characters")
        val shown = lens.focusedExtra!!
        assertEquals("a capital, as Shift is on", shown.uppercase(), shown)
        keyboard.setAutoShift(false) // the editor moved the cursor: auto-Shift is off now
        upAt(c, letter)
        assertEquals(shown, events.single().text)
    }

    /** Records what the lens would say. */
    private class FakeVoice : LensVoice {
        val said = mutableListOf<String>()
        override fun keyFocused(label: String, nameRes: Int) { said += "key $label $nameRes" }
        override fun extrasOpened() { said += "extras" }
        override fun extraFocused(text: String) { said += "extra $text" }
        override fun focusLost() { said += "lost" }
        override fun stop() { said += "stop" }
    }

    private fun name(res: Int) = activity.getString(res)

    /** The frame of the letter key typing [label]. */
    private fun key(label: String): View = keyNamed(label)

    /** The frame of the key the lens names [label]. */
    private fun keyNamed(label: String): View = frames[label] ?: error("no key \"$label\" in ${frames.keys}")

    private fun tap(label: String) {
        val frame = keyNamed(label)
        down(frame)
        up(frame)
    }

    /** The frame the finger went down on: Android sends it the finger's moves and lift, wherever it goes. */
    private var finger: View? = null

    private fun down(view: View) {
        finger = view
        send(view, MotionEvent.ACTION_DOWN, centreOf(view))
    }

    /** The finger moves to [view]'s centre, or lifts there. */
    private fun move(view: View) = moveTo(finger!!, centreOf(view))
    private fun up(view: View) = upAt(finger!!, centreOf(view))

    /** The finger that went down on [source] moves to [raw]: its frame gets the move, as Android sends it. */
    private fun moveTo(source: View, raw: FloatArray) = send(source, MotionEvent.ACTION_MOVE, raw)
    private fun upAt(source: View, raw: FloatArray) = send(source, MotionEvent.ACTION_UP, raw)

    /** A touch on [view] at [raw], a point on the screen. */
    private fun send(view: View, action: Int, raw: FloatArray) {
        val now = SystemClock.uptimeMillis()
        val ev = MotionEvent.obtain(now, now, action, raw[0], raw[1], 0)
        val at = screenOf(view)
        ev.offsetLocation(-at[0].toFloat(), -at[1].toFloat())
        view.dispatchTouchEvent(ev)
        ev.recycle()
        idle()
    }

    /** A touch of several fingers on [view]: each a pointer id and where it is on the screen. */
    private fun pointers(view: View, action: Int, vararg fingers: Pair<Int, FloatArray>) = pointers(view, action, 0, *fingers)

    /** As [pointers], with the event's [flags] (as FLAG_CANCELED, a rejected palm). */
    private fun pointers(view: View, action: Int, flags: Int, vararg fingers: Pair<Int, FloatArray>) {
        val now = SystemClock.uptimeMillis()
        val props = fingers.map { (id, _) ->
            MotionEvent.PointerProperties().apply { this.id = id; toolType = MotionEvent.TOOL_TYPE_FINGER }
        }.toTypedArray()
        val coords = fingers.map { (_, p) -> MotionEvent.PointerCoords().apply { x = p[0]; y = p[1]; pressure = 1f; size = 1f } }.toTypedArray()
        val ev = MotionEvent.obtain(now, now, action, fingers.size, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, flags)
        val at = screenOf(view)
        ev.offsetLocation(-at[0].toFloat(), -at[1].toFloat())
        view.dispatchTouchEvent(ev)
        ev.recycle()
        idle()
    }

    private fun screenOf(view: View): IntArray = IntArray(2).also(view::getLocationOnScreen)

    private fun centreOf(view: View): FloatArray =
        screenOf(view).let { floatArrayOf(it[0] + view.width / 2f, it[1] + view.height / 2f) }

    /** [view]'s centre in the keys' px, where the lens is drawn. */
    private fun centreIn(view: View): FloatArray {
        val c = centreOf(view)
        val k = screenOf(keys)
        return floatArrayOf(c[0] - k[0], c[1] - k[1])
    }

    /** A point of the keys' px on the screen. */
    private fun toScreen(p: LensPoint): FloatArray = screenOf(keys).let { floatArrayOf(it[0] + p.x, it[1] + p.y) }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private companion object {
        const val STEPS = 6
        /** MotionEvent.FLAG_CANCELED (API 33). */
        const val FLAG_CANCELED = 0x20
    }
}
