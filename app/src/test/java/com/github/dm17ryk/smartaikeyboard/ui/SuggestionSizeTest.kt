package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.backup.AppBackupStore
import com.github.dm17ryk.smartaikeyboard.backup.BackupContents
import com.github.dm17ryk.smartaikeyboard.backup.BackupFile
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.SuggestionSize
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** Larger suggestions (#27): every word is seen whole, in a bar as high as they need, in every shape of the keyboard. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text widths
@ConscryptMode(ConscryptMode.Mode.OFF) // the JVM's JCE for the backup, see BackupFileTest
class SuggestionSizeTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val plain = KeyboardStyle(entrance = false)

    private val words = mapOf(
        "en" to listOf("the", "internationalization", "characteristically"),
        "ru" to listOf("превысокомногорассмотрительствующий", "электрокардиографический", "достопримечательностями"),
        "he" to listOf("שלום", "וכשלהתאקלמויותיכם", "האינדיבידואליסטיות"),
    )

    /** Phrases break at their spaces, so two lines hold less of them. */
    private val phrases = mapOf(
        "en" to listOf("how was your day?", "see you tomorrow morning", "thank you very much"),
        "ru" to listOf("как прошёл день?", "спасибо большое за помощь", "до скорой встречи"),
        "he" to listOf("איך עבר היום שלך?", "תודה רבה על העזרה", "להתראות מחר בבוקר"),
    )

    private fun on(style: KeyboardStyle, device: Device = Device.PHONE, look: Look = Look.LIGHT, language: String = "en", hand: OneHandedMode = OneHandedMode.OFF, check: (KeyboardHarness) -> Unit) {
        applyScreen(device, look)
        StylePrefs.save(app, style)
        KeyboardHarness(look).use { it.start(language, hand); it.showTyping(); check(it) }
    }

    private fun slots(k: KeyboardHarness): List<TextView> = (k.strip as ViewGroup).let { s -> (0 until s.childCount).map(s::getChildAt) }.filterIsInstance<TextView>().take(3)

    private fun show(k: KeyboardHarness, items: List<String>, emoji: String? = null) {
        val strip = k.strip as SuggestionStripView
        // The new field's own suggestions come from another thread: arriving late, they take the strip off the bar again.
        k.toolbar.setTyping(true)
        strip.show(items.mapIndexed { i, w -> SuggestionStripView.Item(w, highlighted = i == 1) })
        strip.showEmoji(emoji)
        // Laid out here and now: were the main thread let run, the keyboard's own late suggestions could take the words' place.
        // The whole keyboard, not the strip alone: put in the bar since the last layout, it has no width of its own yet (#1216).
        val input = k.input
        input.measure(View.MeasureSpec.makeMeasureSpec(input.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(input.height, View.MeasureSpec.EXACTLY))
        input.layout(input.left, input.top, input.right, input.bottom)
        assertTrue("the strip is laid out", strip.width > 0 && strip.parent != null)
    }

    private fun whole(what: String, k: KeyboardHarness) = slots(k).forEach { tv ->
        val lines = tv.layout ?: error("$what: ${tv.text} is not laid out")
        for (i in 0 until lines.lineCount) assertEquals("$what: ${tv.text} is cut", 0, lines.getEllipsisCount(i))
        assertEquals("$what: ${tv.text} is cut", tv.text.length, lines.getLineEnd(lines.lineCount - 1))
        assertTrue("$what: ${tv.text} in ${lines.lineCount} lines", lines.lineCount <= 2)
        assertTrue("$what: ${tv.text} is wider than its slot", (0 until lines.lineCount).all { lines.getLineMax(it) <= tv.width - tv.paddingLeft - tv.paddingRight + 0.5f })
        assertTrue("$what: ${tv.text} is higher than the bar: ${lines.height} of ${tv.height}", lines.height <= tv.height)
    }

    @Test
    fun `no word is cut in any size, language and shape`() {
        val shapes = listOf(
            Triple(Device.PHONE, Look.LIGHT, OneHandedMode.OFF), Triple(Device.PHONE_LAND, Look.LIGHT, OneHandedMode.OFF),
            Triple(Device.PHONE, Look.LIGHT, OneHandedMode.RIGHT), Triple(Device.PHONE, Look.LARGE_FONT, OneHandedMode.OFF),
            Triple(Device.PHONE, Look.LARGEST_FONT, OneHandedMode.RIGHT), Triple(Device.TABLET8_LAND, Look.LIGHT, OneHandedMode.OFF),
        )
        for (size in SuggestionSize.entries.drop(1)) for ((device, look, hand) in shapes) {
            on(plain.copy(suggestionSize = size), device, look, hand = hand) { k ->
                for ((language, list) in words.toList() + phrases.toList()) for (emoji in listOf(null, "\uD83D\uDE00")) {
                    val what = "$size ${device.id} ${look.id} $hand $language"
                    show(k, list, emoji)
                    whole(what, k)
                    if (emoji != null) {
                        val tv = descendants(k.strip as View).filterIsInstance<TextView>().first { it.text.toString() == emoji }
                        assertTrue("$what: the emoji is wider than its place", tv.paint.measureText(emoji) <= tv.width)
                        assertTrue("$what: the emoji is higher than the bar", tv.layout.height <= tv.height)
                    }
                }
            }
        }
    }

    /** The highlighted word never touches the edges of its pill: at least [SuggestionStripView.PILL_SIDE] of its size is free at each side. */
    @Test
    fun `the highlighted word keeps its free space in the pill`() {
        val short = mapOf(
            "en" to listOf("help", "thanks", "tomorrow"),
            "ru" to listOf("как", "привык", "спасибо"),
            "he" to listOf("שלומך", "להתראות", "בהצלחה"),
        )
        for (size in SuggestionSize.entries) for ((device, look) in listOf(Device.PHONE to Look.LIGHT, Device.PHONE_LAND to Look.LIGHT, Device.PHONE to Look.LARGE_FONT)) {
            on(plain.copy(suggestionSize = size), device, look) { k ->
                val density = k.input.resources.displayMetrics.density
                // The default bar cuts a long word, as it always did.
                val all = short.toList() + if (size == SuggestionSize.DEFAULT) emptyList() else words.toList() + phrases.toList()
                for ((language, list) in all) for (word in list) {
                    if (size == SuggestionSize.DEFAULT && (look != Look.LIGHT || word.length > 7)) continue
                    show(k, listOf("a", word, "b"))
                    whole("$size ${device.id} ${look.id} $language", k)
                    val tv = slots(k)[1]
                    val bold = android.graphics.Paint(tv.paint).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD }
                    val pill = tv.width - 2 * (4 * density).toInt()
                    val lines = tv.layout
                    val wide = (0 until lines.lineCount).maxOf { bold.measureText(tv.text.substring(lines.getLineStart(it), lines.getLineEnd(it)).trim()) }
                    val free = (pill - wide) / 2
                    assertTrue("$size ${device.id} ${look.id} $word: $free px free at each side, text ${tv.textSize}", free >= SuggestionStripView.PILL_SIDE * tv.textSize - 1f)
                }
            }
        }
    }

    @Test
    fun `short words take the chosen size, the row and the keyboard grow with it`() {
        var before = 0
        for (size in SuggestionSize.entries) on(plain.copy(suggestionSize = size)) { k ->
            show(k, listOf("a", "the", "to"))
            val density = k.input.resources.displayMetrics.density
            for (tv in slots(k)) assertEquals("$size ${tv.text}", size.textSp * density, tv.textSize, 0.5f)
            val row = k.input.findViewById<View>(R.id.suggestion_strip)
            assertEquals("$size", (size.rowDp * density + 0.5f).toInt(), row.height)
            assertTrue("$size: the keyboard is not higher", k.input.height > before)
            before = k.input.height
        }
    }

    @Test
    fun `every shape and skin keeps its keys under the higher bar`() {
        fun check(what: String, k: KeyboardHarness, style: KeyboardStyle) {
            val density = k.input.resources.displayMetrics.density
            val row = k.input.findViewById<View>(R.id.suggestion_strip)
            assertEquals(what, KeyboardSize.toolbarRowPx(style, density), row.height)
            assertTrue("$what: the keys start above the bar's end", k.keysContainer.top >= row.bottom)
        }
        val large = plain.withLargeKeys()
        for ((name, device, base) in listOf(Triple("sideways", Device.PHONE_LAND, plain), Triple("large keys", Device.PHONE, large), Triple("tablet", Device.TABLET10, plain))) {
            val style = base.copy(suggestionSize = SuggestionSize.LARGEST)
            on(style, device) { check(name, it, style) }
        }
        for (skin in Skins.ALL) {
            val style = plain.withSkin(skin).copy(suggestionSize = SuggestionSize.LARGEST)
            on(style) { k -> check(skin.id, k, style); show(k, words.getValue("ru")); whole(skin.id, k) }
        }
    }

    @Test
    fun `the default bar is as it was`() = on(plain) { k ->
        show(k, words.getValue("ru"))
        val density = k.input.resources.displayMetrics.density
        for (tv in slots(k)) { assertEquals(16f * density, tv.textSize, 0.01f); assertEquals(1, tv.maxLines) }
        assertEquals((40 * density + 0.5f).toInt(), k.input.findViewById<View>(R.id.suggestion_strip).height)
    }

    @Test
    fun `the size is kept, and a backup brings it back`() {
        assertEquals(SuggestionSize.DEFAULT, KeyboardStyle.fromMap(emptyMap()).suggestionSize)
        assertEquals(SuggestionSize.DEFAULT, KeyboardStyle.fromMap(mapOf(KeyboardStyle.SUGGESTION_SIZE to "HUGE")).suggestionSize)
        val mine = KeyboardStyle(suggestionSize = SuggestionSize.LARGER)
        StylePrefs.save(app, mine)
        assertEquals(mine, StylePrefs.load(app))
        val bytes = BackupFile.write(AppBackupStore.collect(app), null)
        StylePrefs.save(app, KeyboardStyle())
        AppBackupStore.restore(app, BackupContents.plan(BackupFile.read(bytes, null, BackupContents.schema)))
        assertEquals(mine, StylePrefs.load(app))
    }
}
