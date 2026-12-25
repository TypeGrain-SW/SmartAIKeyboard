package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * A Large keys page's letters (#768) are as large, and sit where they sit, whatever page was built before it: the size
 * of the user's letters must not hang on the page shown before. The pages are built in one order and in the other,
 * and every letter and hint must come out the same, px for px. And one keyboard view shows each page, the symbols and
 * the letters with Large keys off too, as a new view shows it.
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

    /**
     * One keyboard view shows each page as a new view shows it: a Large keys page whose faces held its letters to a
     * normal key's size left that size on the view, and the symbols page built after it, or the letters with Large keys
     * off, had every label capped to it (#768).
     */
    @Test
    fun oneViewShowsEachPageAsANewViewDoes() {
        applyScreen(Device.PHONE, Look.DARK)
        RuntimeEnvironment.setQualifiers("+ru")
        val steps = listOf(
            Step(large = true, letters = true),
            Step(large = true, letters = false),
            Step(large = true, letters = true),
            Step(large = false, letters = true),
            Step(large = false, letters = false),
        )
        // Pearl rose's letters are held to a normal key's size; laser's take rows of their own sizes (#825).
        for (skin in listOf("pearl_rose", "laser")) {
            val fresh = steps.map { step -> onView { activity, keys, view -> build(activity, keys, view, skin, step) } }
            val reused = onView { activity, keys, view -> steps.map { build(activity, keys, view, skin, it) } }
            steps.forEachIndexed { i, step -> assertEquals("$skin step $i: $step", fresh[i], reused[i]) }
            if (skin == "laser") assertTrue("laser: rows of their own", fresh.first().contains(ROWS))
        }
    }

    /** A page of the reused view: Large keys on or off, the Russian letters or the symbols. */
    private data class Step(val large: Boolean, val letters: Boolean)

    /** [block] run on a new keyboard view in a new activity, with the container its pages are built in. */
    private fun <T> onView(block: (Activity, LinearLayout, DynamicKeyboardView) -> T): T {
        var result: T? = null
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            result = block(activity, keys, DynamicKeyboardView(activity) { })
        }
        idle()
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    /**
     * Builds [step]'s page on [view] ([skin] in his look, hints on), and says whether its letter rows took sizes of
     * their own, and how far its one size reached a normal letter's.
     */
    private fun build(activity: Activity, keys: LinearLayout, view: DynamicKeyboardView, skin: String, step: Step): List<String> {
        val base = KeyboardStyle(entrance = false, showHints = true, lighting = LightingStyle(reflections = false))
        val look = Skins.byId(skin)!!.let { base.withSkin(it) }
            .copy(mechanical = true, glowLegends = true, letterStyle = LetterStyle.BLOCK, font = LegendFont.MONO)
        view.apply {
            style = (if (step.large) look.withLargeKeys() else look).shown(systemNight = true)
            langLabel = "x"
            val spec = KeyboardLoader.load(activity, if (step.letters) LegendPage.RU.xml else R.xml.symbols)
            buildInto(keys, if (step.letters) letterPage(spec) else spec)
            pauseLights()
        }
        idle()
        return labels(keys, dropBottomRow = false) + listOfNotNull(ROWS.takeIf { view.rowsOfOwnSize }, "of normal ${view.largeSizeOfNormal}")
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
            result = labels(keys, dropBottomRow = true)
        }
        idle()
        return result
    }

    /** The labels and hints of [keys]' rows (the bottom row's too, unless [dropBottomRow]) as shown. */
    private fun labels(keys: LinearLayout, dropBottomRow: Boolean): List<String> {
        val rows = (0 until keys.childCount).map { keys.getChildAt(it) }.let { if (dropBottomRow) it.dropLast(1) else it }
        return rows.flatMap { descendants(it).filterIsInstance<FrameLayout>().toList() }.flatMap { cell ->
            (0 until cell.childCount).map { cell.getChildAt(it) }.filterIsInstance<TextView>().map {
                "${it.text} ${it.textSize} ${it.textScaleX} ${it.translationY}"
            }
        }
    }

    private companion object {
        /** A page's mark that its letter rows took sizes of their own (#825). */
        const val ROWS = "rows of their own"

        /**
         * Round faces at and above a normal key's size, letter rows of their own (laser ru, #825), a rimmed key's
         * round face (steam_walnut, #779), a square one, and a honeycomb.
         */
        val CASES = listOf(
            Case("pearl_rose", his = true, language = "ru", hints = true),
            Case("steam_walnut", his = false, language = "ru", hints = true),
            Case("laser", his = true, language = "he", hints = false),
            Case("space_mission", his = true, language = "ru", hints = true),
            Case("newyear_red_gold", his = false, language = "ru", hints = true),
            Case("honey_dark", his = false, language = "ru", hints = true),
            Case("laser", his = true, language = "ru", hints = true),
            Case("bronze", his = false, language = "en", hints = true),
        )
    }
}
