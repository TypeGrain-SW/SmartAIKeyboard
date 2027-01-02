package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.RectF
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.ime.TestPacks
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec
import com.github.dm17ryk.smartaikeyboard.layout.ScriptMarks
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The comma key's small microphone (#1281): there while the key's long press offers voice typing, in every layout the
 * app ships and every key shape that has room for a mark, and gone with the other small marks. The key still types a
 * comma and keeps its long press.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
class CommaKeyMarkTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val styles = listOf(
        "flat" to KeyboardStyle(),
        "mechanical" to KeyboardStyle(mechanical = true),
    )

    private fun View.mark(): View? = all().singleOrNull { it is ImageView }
    private fun View.marked() = mark()?.visibility == View.VISIBLE

    @Test
    fun `the comma key has the mark in every layout, and none without voice typing`() {
        for (language in KeyboardLanguage.all(context)) for ((name, style) in styles) {
            val spec = KeyboardLoader.load(context, language.resId)
            assertTrue("${language.label}, $name", commaCell(spec, style, symbolPage = false).marked())
            assertFalse("${language.label}, $name, a password", commaCell(spec, style, symbolPage = false, voice = false).marked())
        }
    }

    @Test
    fun `the comma key has the mark on the 123 and symbols pages`() {
        for (page in listOf(R.xml.digits, R.xml.symbols)) for ((name, style) in styles) {
            assertTrue("page $page, $name", commaCell(KeyboardLoader.load(context, page), style, symbolPage = true).marked())
        }
    }

    @Test
    fun `in every key shape the mark is whole inside the key, and goes with the other marks`() {
        val spec = KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId)
        for (shape in KeyShape.entries) {
            val style = KeyboardStyle(shape = shape)
            val cell = commaCell(spec, style, symbolPage = false)
            assertEquals("$shape: as the other marks", style.cornerHints, cell.marked())
            cell.mark()?.let { m ->
                assertTrue("$shape: cut off", m.width > 0 && m.left + m.translationX >= 0 && m.right + m.translationX <= cell.width)
                assertTrue("$shape: cut off", m.top + m.translationY >= 0 && m.bottom + m.translationY <= cell.height)
            }
            assertFalse("$shape: marks are off", commaCell(spec, style.copy(showHints = false), symbolPage = false).marked())
        }
    }

    private fun View.comma() = all().filterIsInstance<TextView>().first { it.text.toString() in COMMAS }

    @Test
    fun `without the mark the comma is as a key that never had one`() {
        // At the height where the comma gives way to its mark.
        val spec = KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId)
        for (shape in KeyShape.entries) {
            val style = KeyboardStyle(shape = shape, heightPct = 70)
            val never = commaCell(spec, style, symbolPage = false, voice = false).comma()
            val cell = commaCell(spec, style, symbolPage = false)
            keyboard.onVoice = null
            idle()
            assertEquals("$shape: size", never.textSize, cell.comma().textSize, 0.01f)
            assertEquals("$shape: place", never.translationY, cell.comma().translationY, 0.01f)
        }
    }

    @Test
    fun `in a short split screen with large letters the mark gives way, not the comma`() {
        RuntimeEnvironment.setQualifiers("+w411dp-h400dp")
        val spec = KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId)
        for (font in listOf(1f, 1.3f, 2f)) {
            RuntimeEnvironment.setFontScale(font)
            val never = commaCell(spec, KeyboardStyle(), symbolPage = false, voice = false).comma()
            val cell = commaCell(spec, KeyboardStyle(), symbolPage = false)
            assertTrue("$font", cell.marked())
            assertEquals("$font: size", never.textSize, cell.comma().textSize, 0.01f)
            assertTrue("$font: the mark can be seen", cell.mark()!!.scaleX >= 0.5f)
        }
    }

    @Test
    fun `in every look the comma keeps its size and place beside its mark`() {
        val spec = KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId)
        val looks = KeyShape.entries.map { "$it" to KeyboardStyle(shape = it) } +
            KeyShape.entries.map { "$it, little rounded" to KeyboardStyle(shape = it, cornerPct = 30, depthPct = 90) } +
            Skins.ALL.map { it.id to KeyboardStyle().withSkin(it) } +
            Skins.ALL.map { "${it.id}, tall" to KeyboardStyle(heightPct = 130).withSkin(it) }
        val moved = looks.mapNotNull { (name, style) ->
            val never = commaCell(spec, style, symbolPage = false, voice = false).comma()
            val with = commaCell(spec, style, symbolPage = false).comma()
            val (size, place) = with.textSize / never.textSize to with.translationY - never.translationY
            "$name: $size of its size, $place px lower".takeIf { kotlin.math.abs(size - 1f) > 0.01f || kotlin.math.abs(place) > 0.5f }
        }
        assertEquals("", moved.joinToString("\n"))
    }

    @Test
    fun `a gem skin's plate goes with the mark`() {
        val spec = KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId)
        val skin = Skins.ALL.first { it.id == "crystal_rose" }
        val cell = commaCell(spec, KeyboardStyle().withSkin(skin), symbolPage = false)
        fun plate(): RectF {
            fun Any.get(name: String): Any = generateSequence<Class<*>>(javaClass) { it.superclass }
                .firstNotNullOf { c -> c.declaredFields.firstOrNull { it.name == name } }.apply { isAccessible = true }.get(this)!!
            val cap = cell.all().firstNotNullOf { it.background as? KeycapDrawable }
            return cap.get("skinCap").get("extras").get("gems").get("hint") as RectF
        }
        assertFalse("a plate under the mark", plate().isEmpty)
        keyboard.onVoice = null
        assertTrue("an empty plate", plate().isEmpty)
        keyboard.onVoice = { }
        assertFalse("the plate is back", plate().isEmpty)
    }

    @Test
    fun `the settings' preview shows the mark`() {
        val page = Robolectric.buildActivity(SettingsActivity::class.java, Intent(context, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.KEYS.name)).setup().get()
        idle()
        val preview = SettingsActivity::class.java.getDeclaredMethod("getPreviewKeyboard").apply { isAccessible = true }.invoke(page) as DynamicKeyboardView
        val mark = DynamicKeyboardView::class.java.getDeclaredField("voiceMark").apply { isAccessible = true }.get(preview) as Pair<*, *>
        assertEquals(View.VISIBLE, (mark.first as View).visibility)
    }

    @Test
    fun `the mark comes and goes with voice typing without new keys`() {
        val spec = KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId)
        val cell = commaCell(spec, KeyboardStyle(), symbolPage = false)
        keyboard.onVoice = null
        assertFalse(cell.marked())
        keyboard.onVoice = { }
        assertTrue(cell.marked())
    }

    @Test
    fun `the comma key still shows and types a comma and keeps its long press`() {
        val comma = commaCell(KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId), KeyboardStyle(), symbolPage = false)
        assertEquals(",", comma.all().filterIsInstance<TextView>().first().text.toString())
        val key = KeyboardLoader.load(context, R.xml.special_comma).rows.single().keys.single()
        assertEquals(",", key.label)
        assertTrue("the punctuation of the long press stays", key.options.containsAll(listOf("?", "!", ";", ":")))
    }

    /** Their comma is another key (#1291); the keys stand the same way on a phone that reads right to left. */
    @Test
    fun `the Arabic comma has the mark too, and keeps its size and place beside it`() {
        RuntimeEnvironment.setQualifiers("+ar-ldrtl")
        for (language in listOf("ar", "fa", "ur")) {
            TestPacks.install(context, language)
            val spec = KeyboardLanguages(context).layouts(language).single().spec
            val marks = ScriptMarks.of(language)
            for (style in listOf(KeyboardStyle(), KeyboardStyle(shape = KeyShape.ANTIQUE, cornerPct = 30, depthPct = 90)) + Skins.ALL.map { KeyboardStyle().withSkin(it) }) {
                val never = commaCell(spec, style, symbolPage = false, voice = false, marks = marks)
                val cell = commaCell(spec, style, symbolPage = false, marks = marks)
                val what = "$language, ${style.theme.id}"
                assertFalse("$what, a password", never.marked())
                assertEquals("$what: as the other marks", style.cornerHints, cell.marked())
                assertEquals("$what: size", never.comma().textSize, cell.comma().textSize, 0.01f)
                assertEquals("$what: place", never.comma().translationY, cell.comma().translationY, 0.5f)
            }
        }
        TestPacks.clear(context)
    }

    private lateinit var keyboard: DynamicKeyboardView

    /** Every view under this one, itself included. */
    private fun View.all(): List<View> = listOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).all() } } ?: emptyList())

    /** The cell of the comma key, in the bottom row of [spec] built in [style]. */
    private fun commaCell(spec: KeyboardSpec, style: KeyboardStyle, symbolPage: Boolean, voice: Boolean = true, marks: ScriptMarks? = null): View {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        keyboard = DynamicKeyboardView(activity) { }
        if (voice) keyboard.onVoice = { }
        keyboard.style = style.copy(entrance = false)
        keyboard.symbolPage = symbolPage
        keyboard.scriptMarks = marks
        keyboard.buildInto(container, spec)
        keyboard.pauseLights()
        idle()
        val width = activity.resources.displayMetrics.widthPixels
        container.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        container.layout(0, 0, width, container.measuredHeight)
        val bottom = container.getChildAt(container.childCount - 1) as LinearLayout
        return (0 until bottom.childCount).map { bottom.getChildAt(it) }
            .single { cell -> cell.all().filterIsInstance<TextView>().any { it.text.toString() in COMMAS } }
    }

    private companion object {
        val COMMAS = setOf(",", "\u060C")
    }
}
