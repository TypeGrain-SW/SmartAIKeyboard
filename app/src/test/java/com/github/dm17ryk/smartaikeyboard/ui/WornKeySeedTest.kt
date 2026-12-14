package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimColor
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimFinish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A worn rim's marks belong to the key (#435): Shift and Enter keep theirs while their icon changes
 * (Shift on, Caps Lock, Search or Send), and every function key's come from what the key is, not from
 * its icon's resource id, which can change from one build to the next.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
class WornKeySeedTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val worn = KeyboardStyle(shape = KeyShape.TYPEWRITER, rimColor = RimColor.COPPER, rimFinish = RimFinish.WORN, entrance = false)

    @Test
    fun `Shift keeps its marks as its icon changes`() {
        val keyboard = build(EditorInfo.IME_ACTION_UNSPECIFIED)
        val before = iconSeeds(keyboard.second)
        assertTrue("Shift's seed is its own: $before", SpecialKey.SHIFT.wearSeed in before)
        keyboard.first.setAutoShift(true) // Shift on: its icon changes
        idle()
        assertEquals("seeds with Shift on", before, iconSeeds(keyboard.second))
    }

    @Test
    fun `Enter keeps its marks whatever the editor's action`() {
        val plain = iconSeeds(build(EditorInfo.IME_ACTION_UNSPECIFIED).second)
        assertTrue("Enter's seed is its own: $plain", SpecialKey.ENTER.wearSeed in plain)
        for (action in listOf(EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_DONE)) {
            assertEquals("seeds for action $action", plain, iconSeeds(build(action).second))
        }
    }

    @Test
    fun `a key's seed comes from its name`() {
        assertEquals("SHIFT".hashCode(), SpecialKey.SHIFT.wearSeed)
        assertEquals("ENTER".hashCode(), SpecialKey.ENTER.wearSeed)
    }

    /** The keyboard built with the worn rim for an editor whose Enter action is [action], and its root. */
    private fun build(action: Int): Pair<DynamicKeyboardView, ViewGroup> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = worn
        keyboard.enterAction = action
        keyboard.buildInto(container, KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId))
        keyboard.pauseLights()
        idle()
        return keyboard to container
    }

    /** The wear seed of every key with an icon (Shift, Delete, emoji, Enter), top to bottom. */
    private fun iconSeeds(root: View): List<Int> = when (root) {
        is ImageButton -> listOfNotNull((root.background as? KeycapDrawable)?.wearSeed)
        is ViewGroup -> (0 until root.childCount).flatMap { iconSeeds(root.getChildAt(it)) }
        else -> emptyList()
    }
}
