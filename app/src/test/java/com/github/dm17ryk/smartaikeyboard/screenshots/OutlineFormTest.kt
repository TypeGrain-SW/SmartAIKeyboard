package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CapOutline
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * Every part of a skinned key takes one form of its outline (#876): its shadow, its body with the walls, and its face.
 * A circle or an oval pill becomes a pill on a wide key, an orb an oval, a hexagon key a long hexagon, each by the
 * width and height of its box; each part chose by its own box, and a box a little over the ratio and another a little
 * under it took two forms. Honeycomb light's mechanical Enter drew a long hexagon for its body and a standing one for its
 * face: the body's dark corners stood out above and below the orange face. Checked on every key of the English, Russian
 * and Hebrew pages, for every skin, flat and mechanical, with normal and Large keys.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OutlineFormTest(private val skinId: String, private val mechanical: Boolean, private val large: Boolean) {

    @Test
    fun everyPartTakesOneForm() {
        val mixed = PAGES.flatMap { page -> mixedKeys(page).map { "${page.id} $it" } }
        assertTrue("$this: keys whose parts take two forms of their outline: $mixed", mixed.isEmpty())
    }

    /** The keys of [page] whose parts took two forms of their outline, each with its parts' forms. */
    private fun mixedKeys(page: LegendPage): List<String> {
        applyScreen(Device.PHONE, Look.DARK)
        page.language?.let { RuntimeEnvironment.setQualifiers("+${if (it == "he") "iw" else it}") }
        val found = Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                val base = KeyboardStyle(entrance = false, showHints = true, lighting = LightingStyle(reflections = false))
                val look = base.withSkin(Skins.byId(skinId)!!).copy(mechanical = mechanical)
                style = (if (large) look.withLargeKeys() else look).shown(systemNight = true)
                langLabel = "English"
                buildInto(keys, KeyboardLoader.load(activity, page.xml))
                pauseLights()
            }
            idle()
            // Drawn once, so each key builds its parts' outlines as the keyboard shows them.
            val picture = Bitmap.createBitmap(keys.width, keys.height, Bitmap.Config.ARGB_8888)
            keys.draw(Canvas(picture))
            descendants(keys).filterIsInstance<FrameLayout>().mapNotNull { cell ->
                val cap = cell.getChildAt(0)?.background as? KeycapDrawable ?: return@mapNotNull null
                val outline = cap.capOutline ?: return@mapNotNull null
                val forms = SLOTS.filter { outline.built(it.first) }.map { (slot, name) -> "$name ${if (outline.wideAt[slot]) "wide" else "narrow"}" }
                val name = (0 until cell.childCount).map { cell.getChildAt(it) }.filterIsInstance<TextView>()
                    .firstOrNull { it.text.isNotBlank() }?.text ?: "${cell.width}x${cell.height} key"
                if (forms.map { it.substringAfter(' ') }.distinct().size > 1) "$name: $forms" else null
            }.toList()
        }
        idle()
        return found
    }

    override fun toString() = "$skinId ${if (mechanical) "mechanical" else "flat"}${if (large) " large" else ""}"

    companion object {
        /** The pages of the three languages: their keys' widths differ, Enter's among them. */
        private val PAGES = listOf(LegendPage.EN, LegendPage.RU, LegendPage.HE)

        private val SLOTS = listOf(CapOutline.SHADOW to "shadow", CapOutline.SIDE to "body", CapOutline.FACE to "face")

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} mechanical={1} large={2}")
        fun cases(): List<Array<Any>> = Skins.ALL.flatMap { skin ->
            listOf(false, true).flatMap { m -> listOf(false, true).map { l -> arrayOf<Any>(skin.id, m, l) } }
        }
    }
}
