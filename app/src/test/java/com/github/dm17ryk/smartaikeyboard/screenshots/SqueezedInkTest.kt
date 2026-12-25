package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.graphics.RectF
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.FaceArea
import com.github.dm17ryk.smartaikeyboard.ui.KeyFit
import com.github.dm17ryk.smartaikeyboard.ui.letters.LetterPaths
import com.github.dm17ryk.smartaikeyboard.ui.letters.StyledLegendView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.max

/**
 * A large page measures its wide letters at several widths (#768), and worked out each width's ink by building the
 * letter's paths again. They are now worked out from the paths at the full width ([LetterPaths.boundsAt]): here they
 * agree with the paths built at that width within [HALF_PX], for every drawn letter style, and so does how far the
 * owner's look and a bubble skin's faces hold them.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SqueezedInkTest {

    @Test
    fun narrowerInkIsWorkedOutAsDrawn() {
        val context = RuntimeEnvironment.getApplication()
        val failed = mutableListOf<String>()
        var checked = 0
        for (style in LetterStyle.entries) {
            if (style == LetterStyle.NORMAL || style == LetterStyle.RINGS) continue
            for (letter in LETTERS.map { it.toString() }) for (scaleX in SCALES) {
                val full = LetterPaths.of(context, letter, style, PX) ?: continue
                val drawn = LetterPaths.of(context, letter, style, PX, scaleX)?.bounds ?: continue
                val worked = full.boundsAt(scaleX)
                checked++
                if (apart(drawn, worked) > HALF_PX) failed += "$style $letter at $scaleX: drawn $drawn, worked out $worked"
            }
        }
        assertTrue("no letters measured", checked > 0)
        assertTrue(failed.joinToString("; "), failed.isEmpty())
    }

    @Test
    fun facesHoldTheWorkedOutInkAsTheDrawn() {
        applyScreen(Device.PHONE, Look.DARK)
        RuntimeEnvironment.setQualifiers("+ru")
        val failed = mutableListOf<String>()
        var checked = 0
        for (skin in SKINS) Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                val base = KeyboardStyle(entrance = false, showHints = true, lighting = LightingStyle(reflections = false))
                val skinned = Skins.byId(skin)?.let { base.withSkin(it) } ?: error("no skin $skin")
                val look = skinned.copy(mechanical = true, glowLegends = true, letterStyle = LetterStyle.BLOCK, font = LegendFont.MONO)
                style = look.withLargeKeys().shown(systemNight = true)
                langLabel = "x"
                buildInto(keys, letterPage(KeyboardLoader.load(activity, LegendPage.RU.xml)))
                pauseLights()
            }
            idle()
            for (cell in descendants(keys).filterIsInstance<FrameLayout>()) {
                val cap = cell.getChildAt(0)?.background as? KeycapDrawable ?: continue
                val main = (0 until cell.childCount).map { cell.getChildAt(it) }.filterIsInstance<StyledLegendView>().firstOrNull() ?: continue
                val face = cap.restingSkinFace(cell.width, cell.height, offLights = true) ?: continue
                val shown = main.text.toString()
                if (shown.length != 1 || !shown[0].isLetter()) continue
                for (form in listOf(shown.lowercase(), shown.uppercase())) for (scaleX in SCALES) {
                    val drawn = main.pathsAt(form, main.textSize, scaleX)?.bounds ?: continue
                    val worked = main.inkAt(form, main.textSize, scaleX) ?: continue
                    // The letter's baseline a little under the face's centre, as a large key draws it.
                    val down = BASELINE_DOWN * main.textSize
                    val drawnShare = share(face, drawn, down)
                    val workedShare = share(face, worked, down)
                    checked++
                    // How far apart the two put the letter's farthest corner, px.
                    val reach = max(max(abs(drawn.left), abs(drawn.right)), max(abs(drawn.top), abs(drawn.bottom)))
                    if (abs(drawnShare - workedShare) * reach > HALF_PX || apart(drawn, worked) > HALF_PX) {
                        failed += "$skin $form at $scaleX: drawn $drawn held at $drawnShare, worked out $worked at $workedShare"
                    }
                }
            }
        }
        idle()
        assertTrue("no faces measured", checked > 0)
        assertTrue(failed.joinToString("; "), failed.isEmpty())
    }

    /** How much of its size a face holds a letter at, its baseline [down] px under the face's centre. */
    private fun share(face: FaceArea, ink: RectF, down: Float): Float =
        KeyFit.faceShare(face, listOf(KeyFit.Ink(ink.left, ink.top + down, ink.right, ink.bottom + down)), 0f, 0f, GAP_PX, upTo = MAX_SHARE)
            .let { if (it == Float.MAX_VALUE) 0f else it }

    private fun apart(a: RectF, b: RectF): Float =
        maxOf(abs(a.left - b.left), abs(a.top - b.top), abs(a.right - b.right), abs(a.bottom - b.bottom))

    private companion object {
        /** The letters of the English, Russian and Hebrew pages, small and capital. */
        const val LETTERS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ" +
            "абвгдеёжзийклмнопрстуфхцчшщъыьэюяАБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ" + "אבגדהוזחטיכלמנסעפצקרשתךםןףץ"
        /** The widths a large page measures a wide letter at, from the narrowest ([DynamicKeyboardView.LARGE_MIN_SCALE_X]). */
        val SCALES = List(10) { 0.8f + it * 0.02f }
        /** A large key's letter's size, px, on the owner's phone. */
        const val PX = 160f
        const val HALF_PX = 0.5f
        /** A glow kept on the face, px, about as a large key keeps. */
        const val GAP_PX = 4f
        /** How far under the face's centre a letter's baseline is put, per px of its size. */
        const val BASELINE_DOWN = 0.35f
        /** The largest share a face is searched to: far over what a key holds. */
        const val MAX_SHARE = 4f
        /** The owner's skin and a bubble's round face. */
        val SKINS = listOf("space_mission", "bubble_sculpted")
    }
}
