package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.PlayAgeSignal
import com.github.dm17ryk.smartaikeyboard.ime.CorrectorRepository
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.google.android.material.materialswitch.MaterialSwitch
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * "Suggest rude words" on the autocorrect page (#907): off at first, turned on only after "I am 18 or
 * older", asked each time, and refused to who is younger; the keyboard follows it.
 */
@RunWith(RobolectricTestRunner::class)
class RudeWordsSettingsTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val open = mutableListOf<ActivityController<SettingsActivity>>()

    @Before
    fun firstRunDone() {
        FirstRunHelp.step(app).markShown()
    }

    @After
    fun clear() {
        open.forEach { runCatching { it.pause().stop().destroy() } }
        idle()
        AgeGate.playSignal = PlayAgeSignal.NONE
    }

    private fun page(): SettingsActivity {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.AUTOCORRECT.name)
        val controller = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup()
        idle()
        open += controller
        return controller.get()
    }

    private fun switch(activity: SettingsActivity): MaterialSwitch = descendants(activity.window.decorView)
        .filterIsInstance<MaterialSwitch>().single { it.text == activity.getString(R.string.rude_words_switch) }

    private fun tap(switch: MaterialSwitch) {
        switch.performClick()
        idle()
    }

    private fun dialog(): AlertDialog? = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }

    private fun answer(button: Int) {
        dialog()!!.getButton(button).performClick()
        idle()
    }

    private fun assertOff(switch: MaterialSwitch) {
        assertFalse("shown on", switch.isChecked)
        assertFalse("saved on", TypingPrefs(app).offerRudeWords)
    }

    private val refusal get() = app.getString(R.string.rude_words_adults, ADULT_AGE)

    @Test
    fun `off at first, on after 18 or older, asked again after it was turned off`() {
        val switch = switch(page())
        assertOff(switch)
        tap(switch)
        assertTrue(dialog()!!.findViewById<TextView>(android.R.id.message)!!.text.contains("18"))
        assertFalse("on before the answer", TypingPrefs(app).offerRudeWords)
        answer(DialogInterface.BUTTON_POSITIVE)
        assertTrue(switch.isChecked)
        assertTrue(TypingPrefs(app).offerRudeWords)
        // A page opened later shows it on, and asks nothing by itself.
        assertTrue(switch(page()).isChecked)
        assertNull(dialog())

        tap(switch)
        assertNull("off asks nothing", dialog())
        assertOff(switch)
        tap(switch)
        assertNotNull("asked again", dialog())
    }

    @Test
    fun `younger or a closed question leaves it off`() {
        val switch = switch(page())
        tap(switch)
        answer(DialogInterface.BUTTON_NEGATIVE)
        assertOff(switch)
        assertEquals(refusal, ShadowToast.getTextOfLatestToast())
        tap(switch)
        dialog()!!.cancel()
        idle()
        assertOff(switch)
    }

    @Test
    fun `who said they are younger than 16 is refused without a question`() {
        AgeGate.answer(app, oldEnough = false)
        val switch = switch(page())
        tap(switch)
        assertNull(dialog())
        assertOff(switch)
        assertEquals(refusal, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a younger answer elsewhere, or Google Play's signal, turns it off`() {
        TypingPrefs(app).offerRudeWords = true
        AgeGate.answer(app, oldEnough = true)
        assertTrue("16 or older changes nothing", TypingPrefs(app).offerRudeWords)
        AgeGate.answer(app, oldEnough = false)
        assertFalse(TypingPrefs(app).offerRudeWords)

        AgeGate.answer(app, oldEnough = true)
        TypingPrefs(app).offerRudeWords = true
        AgeGate.playSignal = PlayAgeSignal { true }
        assertFalse("no data switch was on", AgeGate.enforce(app))
        assertFalse(TypingPrefs(app).offerRudeWords)
    }

    @Test
    fun `the keyboard loads the list, hides its words and follows the setting`() {
        val repository = CorrectorRepository(app)
        repository.configure(strength = 0.0, usePersonal = true)
        repository.request("en", CorrectorRepository.Keys(TestData.letterRows("en"), TestData.shiftKey("en")))
        val deadline = System.currentTimeMillis() + LOAD_TIMEOUT_MS
        while (repository.get("en") == null && System.currentTimeMillis() < deadline) Thread.sleep(50)
        val corrector = repository.get("en")
        assertNotNull("en loaded", corrector)
        corrector!!
        val rude = TestData.rudeWords("en")
        val plain = TestData.corrector("en")
        fun offersRude(typed: String) = corrector.correct(typed).suggestions.any { rude.rudeIn(it.text).isNotEmpty() }
        // The start of a rude word, for which the keyboard without the list offers one.
        val typed = TestData.lexicon("en").words().filter { it in rude }.map { it.dropLast(1) }
            .first { t -> t !in rude && plain.correct(t).suggestions.any { rude.rudeIn(it.text).isNotEmpty() } }

        assertFalse("off at first", offersRude(typed))
        repository.configure(strength = 0.0, usePersonal = true, offerRude = true)
        assertTrue("on", offersRude(typed))
        repository.configure(strength = 0.0, usePersonal = true, offerRude = false)
        assertFalse("off again", offersRude(typed))
        idle()
    }

    private companion object {
        const val LOAD_TIMEOUT_MS = 120_000L
    }
}
