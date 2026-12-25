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
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * A Large keys page's letters (#768) are as large, and sit where they sit, whatever page was built before it: the size
 * of the user's letters must not hang on the page shown before. The pages are built in one order and in the other,
 * and every letter and hint must come out the same, px for px.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeKeysOrderTest {

    /** A page: a skin, whether in his look (mechanical, glowing BLOCK letters, MONO font), its language, and hints. */
    private data class Case(val skin: String, val his: Boolean, val language: String, val hints: Boolean)

    @Test
    fun aPageIsTheSameWhateverPageCameBefore() {
        val forward = CASES.associateWith { shown(it) }
        val backward = CASES.reversed().associateWith { shown(it) }
        for (case in CASES) assertEquals("$case", forward.getValue(case), backward.getValue(case))
    }

    /** Each letter key's letter and hint as shown: text, size, width, and where it sits, px. */
    private fun shown(case: Case): List<String> {
        applyScreen(Device.PHONE, Look.DARK)
        RuntimeEnvironment.setQualifiers("+${if (case.language == "he") "iw" else case.language}")
        val xml = when (case.language) {
            "ru" -> LegendPage.RU.xml
            "he" -> LegendPage.HE.xml
            else -> LegendPage.EN.xml
        }
        var result = emptyList<String>()
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            val base = KeyboardStyle(entrance = false, showHints = case.hints, lighting = LightingStyle(reflections = false))
            val skinned = Skins.byId(case.skin)?.let { base.withSkin(it) } ?: base
            val look = if (case.his) {
                skinned.copy(mechanical = true, glowLegends = true, letterStyle = LetterStyle.BLOCK, font = LegendFont.MONO)
            } else {
                skinned.copy(glowLegends = true)
            }
            DynamicKeyboardView(activity) { }.apply {
                style = look.withLargeKeys().shown(systemNight = true)
                langLabel = "x"
                buildInto(keys, letterPage(KeyboardLoader.load(activity, xml)))
                pauseLights()
            }
            idle()
            val rows = (0 until keys.childCount).map { keys.getChildAt(it) }.dropLast(1)
            result = rows.flatMap { descendants(it).filterIsInstance<FrameLayout>().toList() }.flatMap { cell ->
                (0 until cell.childCount).map { cell.getChildAt(it) }.filterIsInstance<TextView>().map {
                    "${it.text} ${it.textSize} ${it.textScaleX} ${it.translationY}"
                }
            }
        }
        idle()
        return result
    }

    private companion object {
        /** Round faces at and above a normal key's size, a square one, and a honeycomb, each a few times. */
        val CASES = listOf(
            Case("pearl_rose", his = true, language = "ru", hints = true),
            Case("laser", his = true, language = "he", hints = false),
            Case("space_mission", his = true, language = "ru", hints = true),
            Case("newyear_red_gold", his = false, language = "ru", hints = true),
            Case("honey_dark", his = false, language = "ru", hints = true),
            Case("laser", his = true, language = "ru", hints = true),
            Case("bronze", his = false, language = "en", hints = true),
        )
    }
}
