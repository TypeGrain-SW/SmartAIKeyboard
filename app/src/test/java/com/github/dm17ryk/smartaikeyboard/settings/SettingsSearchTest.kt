package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogStore
import com.github.dm17ryk.smartaikeyboard.screenshots.CatalogScreens
import com.github.dm17ryk.smartaikeyboard.screenshots.CatalogShot
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer

/** The search on the settings home (#60): what it finds, and the way there and back. */
@RunWith(RobolectricTestRunner::class)
class SettingsSearchTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private fun found(typed: String): List<SearchEntry> = SettingsLookup(app).find(typed).map { it.entry }

    private fun assertFinds(typed: String, label: Int, top: Int = 5) {
        val labels = found(typed).map { it.title(app) }
        assertTrue("\"$typed\" does not find \"${app.getString(label)}\" among its first $top: ${labels.take(8)}", app.getString(label) in labels.take(top))
    }

    @Test
    fun `other words, forms and small slips find a setting`() {
        for (typed in listOf("vibration", "VIBRATION", "haptics", "buzz", "vibrate", "vibr", "vibartion")) assertFinds(typed, R.string.vibration_title, top = 8)
        assertFinds("one-handed mode", R.string.typing_mode_section)
        assertFinds("one hand", R.string.typing_mode_section)
        assertFinds("copy", R.string.typing_clipboard_history, top = 8)
        assertFinds("dark", R.string.look_mode_heading)
        assertFinds("wifi", R.string.packs_wifi_only, top = 8)
        assertFinds("digits", R.string.number_row_switch)
        for (typed in listOf("first steps", "getting started")) assertFinds(typed, R.string.wizard_again)
        // The page's name narrows down.
        assertFinds("typing comma", R.string.comma_key_switch)
    }

    @Test
    @Config(qualifiers = "ru")
    fun `it searches in Russian`() {
        for (typed in listOf("вибрация", "вибрацию", "Виброотклик", "жужжание", "вибрцаия")) assertFinds(typed, R.string.vibration_title, top = 8)
        assertFinds("одной рукой", R.string.typing_mode_section)
        assertFinds("темная", R.string.look_mode_heading)
        assertFinds("тёмная", R.string.look_mode_heading)
        assertFinds("шрифты", R.string.look_font_heading)
        assertFinds("первые шаги", R.string.wizard_again)
        assertFinds("начало работы", R.string.wizard_again)
    }

    @Test
    @Config(qualifiers = "iw")
    fun `it searches in Hebrew`() {
        for (typed in listOf("רטט", "הרטט", "זמזום", "ויברציה")) assertFinds(typed, R.string.vibration_title, top = 8)
        assertFinds("יד אחת", R.string.typing_mode_section)
        assertFinds("גופן", R.string.look_font_heading)
        assertFinds("צעדים ראשונים", R.string.wizard_again)
        assertFinds("תחילת העבודה", R.string.wizard_again)
    }

    @Test
    fun `no result shows a place left open in its text`() {
        val all = SettingsIndex.entries(app).mapNotNull { e -> SettingsLookup(app, listOf(e)).find(e.title(app)).singleOrNull() }
        assertTrue(all.size > 100)
        assertEquals(emptyList<String>(), all.map { it.title + it.about }.filter { Regex("%\\d?\\$?[sd]").containsMatchIn(it) })
    }

    @Test
    fun `nothing is found for a word no setting has`() {
        assertEquals(emptyList<SearchEntry>(), found("xylophone"))
        assertEquals(emptyList<SearchEntry>(), found("vibration xylophone"))
        assertEquals(emptyList<SearchEntry>(), found("  … "))
    }

    @Test
    fun `a page's name finds the page, not all it holds`() {
        val found = found("lights")
        assertTrue(found.first().wholePage && found.first().page == SettingsPage.LIGHTS)
    }

    private fun views(a: SettingsActivity) = descendants(a.window.decorView).filter { it.isShown }
    private fun texts(a: SettingsActivity) = views(a).filterIsInstance<TextView>().map { it.text.toString() }.toList()
    private fun field(a: SettingsActivity) = views(a).filterIsInstance<EditText>().first { it.hint == app.getString(R.string.search_hint) }
    private fun back(a: SettingsActivity) { a.onBackPressedDispatcher.onBackPressed(); idle() }
    private fun type(a: SettingsActivity, text: String) { field(a).setText(text); idle() }
    private fun home(check: (SettingsActivity) -> Unit) {
        FirstRunHelp.step(app).markShown()
        Robolectric.buildActivity(SettingsActivity::class.java).use { c -> val a = c.setup().get(); idle(); check(a) }
    }

    @After
    fun animationsOnAgain() = systemAnimations(true)

    @Test
    fun `with animations on the ring fades too, and leaves what was there`() = home { a ->
        a.openFound(SettingsIndex.entries(a).single { it.label == R.string.help_all_pages })
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8))
        val row = descendants(a.window.decorView).single { it.getTag(R.id.spotlight) != null }
        assertTrue("the row lost its touch ripple", row.isClickable && row.foreground is RippleDrawable)
    }

    @Test
    fun `a tap opens the page at the setting, and Back returns to the results with the word kept`() = home { a ->
        systemAnimations(false)
        type(a, "buzz")
        assertFalse("the list still shows", app.getString(R.string.home_restore_button) in texts(a))
        val title = app.getString(R.string.page_vibration) + " › " + app.getString(R.string.vibration_title)
        val row = generateSequence<View>(views(a).filterIsInstance<TextView>().first { it.text.toString() == title }) { it.parent as? View }.first { it.isClickable }
        assertEquals(Button::class.java.name, row.createAccessibilityNodeInfo().className)
        row.performClick()
        idle()
        assertTrue(app.getString(R.string.vibration_release) in texts(a))
        val marked = descendants(a.window.decorView).single { it.getTag(R.id.spotlight) != null }
        assertNotNull(marked.foreground)
        // Only for a moment.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8))
        assertEquals(null, marked.foreground)
        back(a)
        assertEquals("buzz", field(a).text.toString())
        assertTrue(title in texts(a))
        back(a)
        assertEquals("", field(a).text.toString())
        assertTrue(app.getString(R.string.home_restore_button) in texts(a))
        assertFalse("Back leaves Settings now", a.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    @Test
    @Config(qualifiers = "ru")
    fun `a setting stays where it was shown when the learned words arrive above it`() = learnedWordsArrive(animations = false)

    @Test
    @Config(qualifiers = "ru")
    fun `it stays there with animations on too`() = learnedWordsArrive(animations = true)

    @Test
    @Config(qualifiers = "ru")
    fun `it keeps its place when two things arrive right after it was shown, with animations on`() =
        staysInSight(R.string.dict_forget_button, animations = true, pushedDown = true, afterMs = 260) { a ->
            arriveAbove(a, 200)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60))
            arriveAbove(a, 200)
        }

    @Test
    fun `a page the user touched is not moved by what arrives`() = shown(R.string.dict_forget_button) { a, scroll ->
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 0)
        scroll.dispatchTouchEvent(down)
        down.action = MotionEvent.ACTION_CANCEL
        scroll.dispatchTouchEvent(down)
        // The setting stays in view: only the touch keeps the page from following it (#1195).
        val before = scroll.scrollY
        arriveAbove(a, 200)
        assertEquals(before, scroll.scrollY)
    }

    @Test
    @Config(qualifiers = "ru")
    fun `Enter on a result gives its setting the keyboard's focus`() = filters { f ->
        f.due()
        assertTrue(f.button.isFocused)
        assertEquals(1, f.readerFocuses())
    }

    @Test
    @Config(qualifiers = "ru")
    fun `a setting built anew before the focus is given gets it`() = filters { f ->
        f.redraw()
        assertEquals(0, f.readerFocuses())
        f.due()
        assertTrue(f.button.isFocused)
        assertEquals(1, f.readerFocuses())
    }

    @Test
    @Config(qualifiers = "ru")
    fun `a setting built anew while it has the focus gets it again, once`() = filters { f ->
        f.due()
        f.redraw()
        assertTrue(f.button.isFocused)
        assertEquals(2, f.readerFocuses())
        f.redraw()
        assertEquals(2, f.readerFocuses())
    }

    @Test
    @Config(qualifiers = "ru")
    fun `a screen reader that moved on to a control redrawn with it is not pulled back`() = notPulledBack { f ->
        val sort = f.a.getString(R.string.models_sort, CatalogUi.sort.label(f.a))
        assertTrue(views(f.a).filterIsInstance<Button>().single { it.text.toString() == sort }.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
    }

    @Test
    @Config(qualifiers = "ru")
    fun `a screen reader that moved on to a part of a view is not pulled back`() = notPulledBack { f ->
        val grid = SwatchGridView(f.a, listOf(1, 2), listOf("one", "two")) {}
        (f.scroll.getChildAt(0) as ViewGroup).addView(grid, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        idle()
        assertTrue("the part did not take the focus", grid.accessibilityNodeProvider.performAction(0, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
    }

    @Test
    @Config(qualifiers = "ru")
    fun `a keyboard that moved on is not pulled back`() = notPulledBack { f ->
        assertTrue(views(f.a).filterIsInstance<Button>().first { it !== f.button && it.isShown }.requestFocus())
    }

    @Test
    @Config(qualifiers = "ru")
    fun `a key ends it`() = notPulledBack { f -> f.key(KeyEvent.KEYCODE_SHIFT_LEFT) }

    @Test
    @Config(qualifiers = "ru")
    fun `a touch on the header ends it`() = notPulledBack { f ->
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL)) f.a.dispatchTouchEvent(MotionEvent.obtain(0, 0, action, 1f, 1f, 0))
    }

    /** The user does [something] after Filters got the focus: Filters built anew does not take it again. */
    private fun notPulledBack(something: (Filters) -> Unit) = filters { f ->
        f.due()
        assertEquals("it never had the focus: the test checks nothing", 1, f.readerFocuses())
        something(f)
        f.redraw()
        assertFalse("pulled back", f.button.isFocused)
        assertEquals(1, f.readerFocuses())
    }

    /** Filters on the Models page, just opened from the search with the keyboard (#1195). */
    private inner class Filters(val a: SettingsActivity) {
        val button get() = views(a).filterIsInstance<Button>().single { it.text.toString() == a.getString(R.string.models_filters) }
        val scroll get() = generateSequence<View>(button) { it.parent as? View }.filterIsInstance<ScrollView>().first()

        fun key(code: Int) { for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) a.dispatchKeyEvent(KeyEvent(action, code)) }

        /** How often Android let the screen reader's focus go to Filters: it tells of it only then. */
        fun readerFocuses() = shadowOf(a.getSystemService(AccessibilityManager::class.java)).sentAccessibilityEvents
            .count { it.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED && it.contentDescription?.toString() == a.getString(R.string.models_filters) }

        fun due() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SCROLLED_MS))

        /** The page draws its controls anew, as when the catalogue arrives. */
        fun redraw() {
            val old = button
            old.performClick()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            assertTrue("it was not built anew: the test checks nothing", button !== old)
            assertTrue("it has no ring: the test checks nothing", button.foreground is GradientDrawable)
        }
    }

    private fun filters(check: (Filters) -> Unit) = home { a ->
        catalogue { _ ->
            systemAnimations(false)
            shadowOf(a.getSystemService(AccessibilityManager::class.java)).apply {
                setEnabled(true)
                setTouchExplorationEnabled(true)
            }
            val name = a.getString(R.string.models_filters)
            type(a, name)
            val title = views(a).filterIsInstance<TextView>().first { it !is EditText && it.text.toString().endsWith(name) }
            val row = generateSequence<View>(title) { it.parent as? View }.first { it.isClickable }
            assertTrue(row.requestFocus())
            val f = Filters(a)
            f.key(KeyEvent.KEYCODE_ENTER)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            check(f)
        }
    }

    /** A screen reader and keys scroll without a touch. */
    @Test
    fun `a setting scrolled out of sight without a touch is not brought back`() = shown(R.string.dict_forget_button) { a, scroll ->
        arriveAbove(a, 2000)
        assertTrue("it was not held: the test checks nothing", scroll.scrollY >= 2000)
        scroll.scrollTo(0, 0)
        arriveAbove(a, 200)
        assertEquals(0, scroll.scrollY)
    }
    /** The learned words come late, as on a slow phone (#1183): their languages' row is above the Removed list. */
    private fun learnedWordsArrive(animations: Boolean) {
        PersonalData.resetForTest()
        val gate = CountDownLatch(1)
        PersonalData.of(app).with("ru", { gate.await(20, TimeUnit.SECONDS) }) {}
        try {
            staysInSight(R.string.learned_removed_section, animations, pushedDown = true) { a ->
                assertTrue(app.getString(R.string.learned_loading) in texts(a))
                gate.countDown()
                PersonalData.of(app).await()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200)) // some frames
                assertFalse(app.getString(R.string.learned_loading) in texts(a))
            }
        } finally {
            gate.countDown()
            PersonalData.resetForTest()
        }
    }

    @Test
    @Config(qualifiers = "ru")
    fun `the Filters button built anew when the catalogue arrives is still pointed out`() = catalogueArrives(R.string.models_filters, pushedDown = false)

    @Test
    @Config(qualifiers = "ru")
    fun `a button built anew out of sight gets no ring`() = home { a ->
        catalogue { answer ->
            systemAnimations(false)
            a.openFound(SettingsIndex.entries(a).single { it.label == R.string.models_filters })
            idle()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SCROLLED_MS))
            val marked = views(a).single { it.getTag(R.id.spotlight) != null }
            val scroll = generateSequence(marked) { it.parent as? View }.filterIsInstance<ScrollView>().first()
            scroll.scrollTo(0, Int.MAX_VALUE / 2)
            val top = Rect().also { scroll.offsetDescendantRectToMyCoords(marked, it) }.top
            assertTrue("it is still in sight: the test checks nothing", top + marked.height <= scroll.scrollY)
            answer()
            val filters = views(a).filterIsInstance<Button>().single { it.text.toString() == a.getString(R.string.models_filters) }
            assertTrue("it was not built anew: the test checks nothing", filters !== marked)
            assertFalse(filters.foreground is GradientDrawable)
        }
    }

    @Test
    @Config(qualifiers = "ru")
    fun `a button built anew after the ring faded gets no ring`() = home { a ->
        catalogue { answer ->
            a.openFound(SettingsIndex.entries(a).single { it.label == R.string.models_filters })
            idle()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SLOW_MS))
            answer()
            val filters = views(a).filterIsInstance<Button>().single { it.text.toString() == a.getString(R.string.models_filters) }
            assertFalse(filters.foreground is GradientDrawable)
        }
    }

    @Test
    @Config(qualifiers = "ru")
    fun `Add your own stays where it was shown when the picks for the phone arrive above it`() = catalogueArrives(R.string.models_add_own, pushedDown = true)

    @Test
    @Config(qualifiers = "ru")
    fun `it stays there when the catalogue takes long`() = catalogueArrives(R.string.models_add_own, pushedDown = true, afterMs = SLOW_MS)

    @Test
    @Config(qualifiers = "ru")
    fun `the button that resets the model stays there too`() = catalogueArrives(R.string.models_reset, pushedDown = true)
    /** The model catalogue answers only after the setting was pointed out, as on a slow connection (#1183). */
    private fun catalogueArrives(label: Int, pushedDown: Boolean, afterMs: Long = SCROLLED_MS, then: (SettingsActivity) -> Unit = {}) = catalogue { answer ->
        staysInSight(label, animations = false, pushedDown, afterMs) { a ->
            answer()
            then(a)
        }
    }

    /** Runs [check] with a model catalogue that answers when [check] says so. */
    private fun catalogue(check: (answer: () -> Unit) -> Unit) {
        CatalogScreens.prepare(app, CatalogShot.LIST)
        NativeLlm.obstacleSource = { null } // a phone that runs the models has picks
        var work: Runnable? = null
        CatalogStore.runForTests = { work = it }
        try {
            check {
                assertTrue(CatalogStore.loading)
                work!!.run()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600)) // the page looks twice a second
                assertTrue(CatalogStore.view!!.models.isNotEmpty())
            }
        } finally {
            NativeLlm.obstacleSource = null
            CatalogScreens.clear()
        }
    }

    /** Puts something [height] high at the top of the open page, as what loads late does. */
    private fun arriveAbove(a: SettingsActivity, height: Int) {
        val marked = views(a).single { it.getTag(R.id.spotlight) != null }
        val scroll = generateSequence(marked) { it.parent as? View }.filterIsInstance<ScrollView>().first()
        (scroll.getChildAt(0) as ViewGroup).addView(View(a), 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
        idle()
    }

    private fun shown(label: Int, check: (SettingsActivity, ScrollView) -> Unit) = home { a ->
        systemAnimations(false)
        a.openFound(SettingsIndex.entries(a).single { it.label == label })
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SCROLLED_MS))
        val marked = views(a).single { it.getTag(R.id.spotlight) != null }
        check(a, generateSequence(marked) { it.parent as? View }.filterIsInstance<ScrollView>().first())
    }
    /** Opens the setting [label], lets the rest of its page [arrive], and expects it at the same place of the screen, with its ring. */
    private fun staysInSight(label: Int, animations: Boolean, pushedDown: Boolean, afterMs: Long = SCROLLED_MS, arrive: (SettingsActivity) -> Unit) = home { a ->
        systemAnimations(animations)
        // The frames of the animations wait for the test's clock, which else runs on to their end.
        if (animations) {
            ShadowChoreographer.setPaused(true)
            ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        }
        a.openFound(SettingsIndex.entries(a).single { it.label == label })
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(afterMs))
        fun marked() = views(a).filter { it.getTag(R.id.spotlight) != null }.toList().also { assertEquals("pointed out", 1, it.size) }.single()
        val scroll = generateSequence(marked()) { it.parent as? View }.filterIsInstance<ScrollView>().first()
        fun top() = Rect().also { scroll.offsetDescendantRectToMyCoords(marked(), it) }.top
        val before = top()
        val seen = before - scroll.scrollY
        assertTrue("not on the screen at first: $seen of ${scroll.height}", seen in 0 until scroll.height)
        arrive(a)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SCROLLED_MS))
        if (pushedDown) assertTrue("nothing came above it, the test checks nothing: at $before, then at ${top()}, scrolled to ${scroll.scrollY}, the page is ${scroll.getChildAt(0).height} high", top() > before)
        if (afterMs < SLOW_MS) assertTrue("the ring is gone", marked().foreground is GradientDrawable)
        assertEquals("it moved on the screen", seen, top() - scroll.scrollY)
    }

    @Test
    fun `a setting on the home list itself is shown there, and Back returns to the results`() = home { a ->
        type(a, "defaults")
        a.openFound(SettingsIndex.entries(a).single { it.label == R.string.home_restore_button })
        idle()
        assertTrue(app.getString(R.string.home_restore_button) in texts(a))
        back(a)
        assertEquals("defaults", field(a).text.toString())
    }

    @Test
    fun `the page a result opened leads on, and back the same way`() = home { a ->
        type(a, "autocorrect")
        a.openFound(SettingsIndex.entries(a).single { it.wholePage && it.page == SettingsPage.LEARNED_WORDS })
        idle()
        // Not to Dictionary, its parent, which was never open.
        back(a)
        assertEquals("autocorrect", field(a).text.toString())
        a.openFound(SettingsIndex.entries(a).single { it.wholePage && it.page == SettingsPage.DICTIONARY })
        a.open(SettingsPage.LEARNED_WORDS)
        idle()
        back(a)
        assertTrue(app.getString(R.string.dict_forget_button) in texts(a))
        back(a)
        assertEquals("autocorrect", field(a).text.toString())
    }

    @Test
    fun `the number of results is read out, and one line says when there are none`() = home { a ->
        type(a, "buzz")
        val n = found("buzz").size
        val count = views(a).filterIsInstance<TextView>().single { it.text.toString() == app.resources.getQuantityString(R.plurals.search_found, n, n) }
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, count.accessibilityLiveRegion)
        type(a, "xylophone")
        assertEquals(app.getString(R.string.search_nothing), count.text.toString())
        assertTrue(count.isShown)
    }

    @Test
    fun `the cross empties the field and brings the list back`() = home { a ->
        val cross = descendants(a.window.decorView).single { it.contentDescription == app.getString(R.string.search_clear) }
        assertFalse(cross.isVisible)
        type(a, "buzz")
        cross.performClick()
        idle()
        assertTrue(app.getString(R.string.home_restore_button) in texts(a))
    }

    @Test
    fun `what is typed is not learned, kept or logged`() {
        FirstRunHelp.step(app).markShown()
        val saved = Bundle()
        Robolectric.buildActivity(SettingsActivity::class.java).use { c ->
            val a = c.setup().get()
            idle()
            type(a, "secretword")
            assertTrue(field(a).imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
            c.saveInstanceState(saved)
        }
        val parcel = android.os.Parcel.obtain()
        parcel.writeBundle(saved)
        val bytes = parcel.marshall()
        parcel.recycle()
        assertFalse("saved with the screen", "secretword" in String(bytes, Charsets.UTF_16LE) || "secretword" in String(bytes.drop(1).toByteArray(), Charsets.UTF_16LE) || "secretword" in String(bytes))
        val kept = app.dataDir.walkTopDown().filter { it.isFile && "secretword" in it.readText() }.toList()
        assertEquals("written to a file", emptyList<java.io.File>(), kept)
    }

    @Test
    fun `turning the phone keeps the word and its results`() {
        FirstRunHelp.step(app).markShown()
        Robolectric.buildActivity(SettingsActivity::class.java).use { c ->
            c.setup(); idle()
            type(c.get(), "buzz")
            c.recreate(); idle()
            assertEquals("buzz", field(c.get()).text.toString())
        }
    }

    private companion object {
        /** The page has scrolled to its setting by then. */
        const val SCROLLED_MS = 900L

        /** Longer than a search result's ring lasts. */
        const val SLOW_MS = 5_000L
    }
}
