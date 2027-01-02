package com.github.dm17ryk.smartaikeyboard.engine

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode

/** A letter brushed with Space is still put right where the rows are drawn farther apart (#788), as the app draws them. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class BrushedSpaceRowsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    /** [KeyboardView.rowStretch] of the [lang] letter page in [style], as the app tells it to the corrector. */
    private fun stretch(lang: String, style: KeyboardStyle): Double {
        applyScreen(Device.PHONE, Look.LIGHT)
        StylePrefs.save(app, style)
        return KeyboardHarness(Look.LIGHT).use { k ->
            k.start(lang)
            idle()
            k.keyboardView.rowStretch(k.keyboardView.letterPage(TestData.spec(lang)))
        }
    }

    @Test
    fun `a letter brushed with Space is put right with the Number row hidden and the rows far apart`() {
        val hidden = KeyboardStyle(entrance = false, numberRow = false)
        val wrong = ArrayList<String>()
        for ((name, style) in listOf("no Number row" to hidden, "no Number row, rows 16 dp apart" to hidden.withRowGap(16))) {
            for ((lang, before, typed, meant) in listOf(
                listOf("ru", "у", "меняю", "меня"), listOf("ru", "сих", "поря", "пор"),
                listOf("en", "thank", "youn", "you"), listOf("he", BigramModel.START, "אניס", "אני"),
            )) {
                val stretch = stretch(lang, style)
                val corrector = TestData.corrector(lang, withNames = true)
                corrector.useGeometry(KeyGeometry.standard(TestData.letterRows(lang), TestData.shiftKey(lang), stretch))
                val got = corrector.correct(typed, before).autoCorrection
                if (got != meant) wrong += "$name (%.3f): $before $typed is $got".format(stretch)
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
}
