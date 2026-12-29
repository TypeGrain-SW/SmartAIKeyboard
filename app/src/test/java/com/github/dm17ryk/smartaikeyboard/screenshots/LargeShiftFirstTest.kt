package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * A large keys page first fitted with Shift already on (a sentence's start) is drawn as one that got Shift after
 * (#729): the smaller capitals must not take the comma, the full stop or a hint along.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeShiftFirstTest {

    @Test
    fun aPageFittedWithShiftOnIsDrawnAsOneShiftedLater() {
        for (page in listOf(LegendPage.LARGE_SHIFT, LegendPage.RU_LARGE_SHIFT)) {
            assertEquals(page.id, sizes(page, shiftFirst = false), sizes(page, shiftFirst = true))
        }
    }

    /** Every text on the keys with its size, key by key. */
    private fun sizes(page: LegendPage, shiftFirst: Boolean): String {
        applyScreen(Device.PHONE, Look.DARK)
        page.language?.let { RuntimeEnvironment.setQualifiers("+$it") }
        var result = ""
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            val board = DynamicKeyboardView(activity) { }.apply {
                style = KeyboardStyle(entrance = false, lighting = LightingStyle(reflections = false)).withLargeKeys().shown(systemNight = true)
                langLabel = "x"
                buildInto(keys, letterPage(KeyboardLoader.load(activity, page.xml)))
                if (shiftFirst) setAutoShift(true)
                pauseLights()
            }
            idle()
            if (!shiftFirst) board.setAutoShift(true)
            idle()
            result = descendants(keys).filterIsInstance<TextView>().filter { it.text.isNotBlank() }
                .joinToString("\n") { "${it.text} ${it.textSize}" }
        }
        idle()
        return result
    }
}
