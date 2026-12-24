package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import android.os.Looper
import com.github.dm17ryk.smartaikeyboard.ime.LongPressPicks
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** "Forget everything learned" clears the long-press picks (#120) with the learned words. */
@RunWith(RobolectricTestRunner::class)
class ForgetLearnedTest {
    @After
    fun letGo() = PersonalData.resetForTest()

    @Test
    fun `forgetting everything learned also forgets which long-press options were picked`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val picks = LongPressPicks.of(ctx)
        repeat(2) { picks.picked("English", "a", "ä") }
        val words = java.io.File(java.io.File(ctx.filesDir, UserWords.DICT_DIR), "en.txt").apply { parentFile?.mkdirs(); writeText("quokka\n") }
        assertEquals("ä", picks.order("English", "a", listOf("@", "ä")).first())

        var all: Boolean? = null
        forgetEverythingLearned(ctx) { all = it }
        PersonalData.of(ctx).await() // the owner's thread, then the answer on the main thread
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(true, all)

        assertEquals(emptyMap<String, Int>(), LongPressPicks.of(ctx).counts("English", "a"))
        assertEquals(listOf("@", "ä"), LongPressPicks.of(ctx).order("English", "a", listOf("@", "ä")))
        assertFalse("the saved words go too", words.exists())
    }

    @Test
    fun `restore defaults keeps the picks, which are learned data, and turns the switch off`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val picks = LongPressPicks.of(ctx)
        repeat(2) { picks.picked("English", "a", "ä") }
        TypingPrefs(ctx).longPressByUse = true

        SettingsReset.restore(ctx)

        assertEquals(mapOf("ä" to 2), LongPressPicks.of(ctx).counts("English", "a"))
        assertEquals(false, TypingPrefs(ctx).longPressByUse)
    }
}
