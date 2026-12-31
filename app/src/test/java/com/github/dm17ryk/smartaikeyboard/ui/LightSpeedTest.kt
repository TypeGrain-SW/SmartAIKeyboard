package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.backup.AppBackupStore
import com.github.dm17ryk.smartaikeyboard.backup.BackupContents
import com.github.dm17ryk.smartaikeyboard.backup.BackupFile
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightPress
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowChoreographer

/** The speed of the light effects (#51): the same lights at another time, in as many frames. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF) // the JVM's JCE for the backup, see BackupFileTest
class LightSpeedTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val at = 7_654_321L

    /** Frames come only as the test moves the clock ([run]): an effect that never ends would hold it otherwise. */
    @Before
    fun frames() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    /** Lets [ms] pass, frame by frame. */
    private fun run(ms: Long) = repeat((ms / 16).toInt()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }

    @Test
    fun `at another speed an effect is itself at another time`() {
        for (effect in LightEffect.entries.filter { it.animated }) for (x in listOf(0.1f, 0.55f)) for (y in listOf(0.2f, 0.9f)) {
            assertEquals(effect.name, KeyLights.light(effect, x, y, at), KeyLights.light(effect, x, y, at, speedPct = 100))
            assertEquals(effect.name, KeyLights.light(effect, x, y, at / 2), KeyLights.light(effect, x, y, at, speedPct = 50))
            assertEquals(effect.name, KeyLights.light(effect, x, y, at * 2), KeyLights.light(effect, x, y, at, speedPct = 200))
        }
    }

    @Test
    fun `a ripple's ring runs at the speed and fades in its own time, the other lights have none`() {
        val press = listOf(LightPress(0.5f, 0.5f, at))
        // 200 ms after the press the ring is 0.52 away; 400 ms after it at half the speed, but fainter.
        val near = 0.5f + 0.52f / 2.4f
        assertTrue(KeyLights.light(LightEffect.RIPPLE, near, 0.5f, at + 200, press) ushr 24 > 200)
        assertTrue(KeyLights.light(LightEffect.RIPPLE, near, 0.5f, at + 400, press, 50) ushr 24 in 100..200)
        for (speed in listOf(25, 200)) {
            assertEquals(0, KeyLights.light(LightEffect.RIPPLE, near, 0.5f, at + KeyLights.PRESS_LIFE_MS + 1, press, speed))
            for (still in LightEffect.entries.filter { !it.moves }) {
                assertEquals(still.name, KeyLights.light(still, 0.5f, 0.5f, at + 300, press), KeyLights.light(still, 0.5f, 0.5f, at + 300, press, speed))
            }
        }
        assertEquals(setOf(LightEffect.NONE, LightEffect.STATIC, LightEffect.WHITE, LightEffect.REACTIVE), LightEffect.entries.filterNot { it.moves }.toSet())
    }

    /** How often a key is drawn again in [ms] with [effect] at [speed], after a press. */
    private fun redraws(effect: LightEffect, speed: Int, ms: Long): Int {
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val style = KeyboardStyle(lights = effect, lightSpeedPct = speed)
        val cap = style.keycap(style.theme.letter, activity.resources.displayMetrics.density)
        var count = 0
        val key = object : View(activity) {
            override fun invalidateDrawable(d: Drawable) { if (d === cap) count++; super.invalidateDrawable(d) }
        }.apply { background = cap }
        val keys = LinearLayout(activity).apply { addView(key, LinearLayout.LayoutParams(100, 120)) }
        activity.setContentView(keys)
        run(160)
        check(key.width > 0) { "the key has no place, so no light" }
        val lights = KeyLightAnimator().apply {
            reset(keys)
            setUp(style)
            register(cap, style.theme.letter)
            start()
        }
        run(200)
        cap.onLightPress?.invoke(true)
        cap.onLightPress?.invoke(false)
        count = 0
        run(ms)
        lights.stop()
        return count
    }

    @Test
    fun `no speed draws more frames`() {
        for (effect in LightEffect.entries.filter { it.moves }) {
            for (speed in listOf(25, 100, 200)) {
                val drawn = redraws(effect, speed, 1000)
                println("light frames ${effect.name} at $speed%: $drawn in 1 s")
                // One frame in 33 ms at most, whatever the speed.
                assertTrue("$effect at $speed%: $drawn", drawn <= 1000 / 33 + 2)
            }
        }
        assertTrue("a wave is drawn on and on", redraws(LightEffect.WAVE, 25, 1000) > 5)
        // The slowest ripple is over as soon as ever: nothing is drawn after its life.
        assertTrue("a ripple is drawn", redraws(LightEffect.RIPPLE, 25, 2000) > 5)
        assertEquals(redraws(LightEffect.RIPPLE, 25, 2000), redraws(LightEffect.RIPPLE, 25, 4000))
    }

    @Test
    fun `the speed is kept, and a backup brings it back`() {
        assertEquals(100, KeyboardStyle.fromMap(emptyMap()).lightSpeedPct)
        val mine = KeyboardStyle(lights = LightEffect.WAVE, lightSpeedPct = 150)
        StylePrefs.save(app, mine)
        assertEquals(mine, StylePrefs.load(app))
        val bytes = BackupFile.write(AppBackupStore.collect(app), null)
        StylePrefs.save(app, KeyboardStyle())
        AppBackupStore.restore(app, BackupContents.plan(BackupFile.read(bytes, null, BackupContents.schema)))
        assertEquals(mine, StylePrefs.load(app))
        // A value from elsewhere becomes one the slider offers.
        fun read(v: String) = KeyboardStyle.fromMap(mapOf(KeyboardStyle.LIGHT_SPEED to v)).lightSpeedPct
        assertEquals(listOf(25, 200, 125), listOf(read("0"), read("900"), read("133")))
    }

    @Test
    fun `the page has the slider only for an effect that moves`() {
        FirstRunHelp.step(app).markShown()
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.LIGHTS.name)
        for (effect in LightEffect.entries) {
            StylePrefs.save(app, KeyboardStyle(lights = effect))
            Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
                val activity = controller.setup().get()
                idle()
                val label = activity.getString(R.string.lights_effect_speed)
                val caption = descendants(activity.window.decorView).filterIsInstance<TextView>().single { it.text.startsWith("$label:") }
                assertEquals("$label: 100%", caption.text.toString())
                assertEquals(effect.name, if (effect.moves) View.VISIBLE else View.GONE, (caption.parent as ViewGroup).visibility)
            }
            idle()
        }
        assertNotEquals(0, LightEffect.entries.count { it.moves })
    }
}
