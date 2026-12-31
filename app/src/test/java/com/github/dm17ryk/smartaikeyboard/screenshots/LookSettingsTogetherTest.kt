package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.backup.AppBackupStore
import com.github.dm17ryk.smartaikeyboard.backup.BackupContents
import com.github.dm17ryk.smartaikeyboard.backup.BackupFile
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardWindow
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.SuggestionSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode

/** The row gap and the space below (#26), larger suggestions (#27) and blank keys (#50), all on at once. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF) // the JVM's JCE for the backup, see BackupFileTest
class LookSettingsTogetherTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val plain = KeyboardStyle(entrance = false)
    private val spaced = plain.copy(rowGapDp = 14, spaceBelowDp = 30)
    private val all = spaced.copy(suggestionSize = SuggestionSize.LARGEST, blankKeys = true)

    /** What is measured: the bar's row, the area of the keys, the whole keyboard, a row of letters and every key's place. */
    private class Seen(val bar: Int, val keys: Int, val whole: Int, val letterRow: Int, val places: List<List<Int>>)

    private fun seen(style: KeyboardStyle, device: Device, check: (KeyboardHarness) -> Unit = {}): Seen {
        applyScreen(device, Look.LIGHT)
        StylePrefs.save(app, style)
        return KeyboardHarness(Look.LIGHT).use { k ->
            k.start("en")
            k.showTyping()
            check(k)
            val keys = k.keysContainer
            val bar = k.input.findViewById<View>(R.id.suggestion_strip)
            val density = keys.resources.displayMetrics.density
            val window = KeyboardWindow.area(k.window).copy(navBottomPx = 0)
            assertEquals("${device.id}: the bar", KeyboardSize.toolbarRowPx(style, density), bar.height)
            assertEquals("${device.id}: the photo frame's height", KeyboardSize.backdropHeightPx(style, density, window, 0), keys.height)
            assertTrue("${device.id}: the keys start above the bar's end", keys.top >= bar.bottom)
            val places = descendants(keys).filter { it.background != null && it !== keys }
                .map { v -> IntArray(2).also(v::getLocationInWindow).toList() + listOf(v.width, v.height) }.toList()
            val row = KeyboardSize.keyRowPx(style, density, KeyboardSize.windowFit(style, density, window.rowsPx))
            assertTrue("${device.id}: a row of $row px is too low", row >= KeyboardSize.minFittedRowPx(style, density))
            Seen(bar.height, keys.height, k.input.height, row, places)
        }
    }

    @Test
    fun `upright the keyboard grows by what each setting adds, and the keys keep their height`() {
        val usual = seen(plain, Device.PHONE)
        val spaces = seen(spaced, Device.PHONE)
        val words = seen(plain.copy(suggestionSize = SuggestionSize.LARGEST), Device.PHONE)
        val both = seen(all, Device.PHONE)
        assertTrue(spaces.whole > usual.whole && words.whole > usual.whole)
        assertEquals(usual.whole + (spaces.whole - usual.whole) + (words.whole - usual.whole), both.whole)
        assertEquals("the higher bar takes nothing from the keys", spaces.keys, both.keys)
        assertEquals(usual.letterRow, both.letterRow)
    }

    @Test
    fun `sideways the rows give way to both, down to a key that can still be hit`() {
        val usual = seen(plain, Device.PHONE_LAND)
        val spaces = seen(spaced, Device.PHONE_LAND)
        val both = seen(all, Device.PHONE_LAND)
        assertTrue("${usual.letterRow}, ${spaces.letterRow}, ${both.letterRow}", both.letterRow <= spaces.letterRow && spaces.letterRow <= usual.letterRow)
        assertTrue("the keyboard grows by more than the bar", both.whole - spaces.whole <= both.bar - spaces.bar)
    }

    @Test
    fun `blank keys lie where the keys with letters do, and the suggestions stay in sight`() {
        for (device in listOf(Device.PHONE, Device.PHONE_LAND)) {
            val lettered = seen(all.copy(blankKeys = false), device)
            val blank = seen(all, device) { k ->
                val strip = k.strip as SuggestionStripView
                strip.show(listOf("the", "thanks", "to").map { SuggestionStripView.Item(it, highlighted = it == "thanks") })
                val words = descendants(strip as ViewGroup).filterIsInstance<TextView>().filter { it.alpha > 0f }.map { it.text.toString() }.toList()
                assertTrue("${device.id}: $words", words.containsAll(listOf("the", "thanks", "to")))
                val drawn = descendants(k.keysContainer).filterIsInstance<TextView>().filter { it.alpha > 0f }.map { it.text.toString().lowercase() }.toSet()
                assertEquals("${device.id}: letters", emptySet<String>(), drawn intersect ('a'..'z').map { it.toString() }.toSet())
            }
            assertEquals("${device.id}: places", lettered.places, blank.places)
        }
    }

    @Test
    fun `all four are kept and backed up, and a style saved before them has none`() {
        val mine = KeyboardStyle(heightPct = 120, gapDp = 5, rowGapDp = 12, spaceBelowDp = 30, suggestionSize = SuggestionSize.LARGER, blankKeys = true)
        StylePrefs.save(app, mine)
        assertEquals(mine, StylePrefs.load(app))
        val bytes = BackupFile.write(AppBackupStore.collect(app), null)
        StylePrefs.save(app, KeyboardStyle())
        AppBackupStore.restore(app, BackupContents.plan(BackupFile.read(bytes, null, BackupContents.schema)))
        assertEquals(mine, StylePrefs.load(app))
        val new = setOf(KeyboardStyle.ROW_GAP, KeyboardStyle.SPACE_BELOW, KeyboardStyle.SUGGESTION_SIZE, KeyboardStyle.BLANK_KEYS)
        val old = mine.toMap()
        assertTrue(old.keys.containsAll(new))
        assertEquals(KeyboardStyle(heightPct = 120, gapDp = 5), KeyboardStyle.fromMap(old - new))
    }
}
