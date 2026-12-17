package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.widget.Button
import android.widget.ImageView
import android.widget.ScrollView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.sticker.CutSession
import com.github.dm17ryk.smartaikeyboard.sticker.Edge
import com.github.dm17ryk.smartaikeyboard.sticker.StickerCutView
import com.github.dm17ryk.smartaikeyboard.sticker.StickerLook
import com.github.dm17ryk.smartaikeyboard.sticker.StickerMakerActivity
import com.github.dm17ryk.smartaikeyboard.sticker.StickerRender
import com.github.dm17ryk.smartaikeyboard.sticker.StickerStore
import com.github.dm17ryk.smartaikeyboard.sticker.toBitmap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The sticker maker (#541) on a phone, light, dark and Hebrew: My stickers with three stickers, the
 * cut step with a lasso cut made, and the edge and shadow step. The picture is a made-up badge on a
 * blue cloth, drawn here: no real emblem.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StickerScreenshotTest(private val look: Look) {

    @get:Rule
    val relay = RelayShown()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun wipe() {
        File(app.filesDir, StickerStore.DIR).deleteRecursively()
    }

    @Test
    fun myStickers() {
        applyScreen(Device.PHONE, look)
        val picture = badgePicture()
        listOf(
            StickerLook(edge = Edge.WHITE, edgePx = 8, shadow = 0.4f),
            StickerLook(edge = Edge.COLOR, edgeColor = 0xFF1E88E5.toInt(), edgePx = 6, shadow = 0f),
            StickerLook(edge = Edge.NONE, shadow = 0.6f),
        ).forEach { look -> assertNotNull(StickerStore.save(app, sticker(picture, look))) }

        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.STICKERS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val described = activity.getString(R.string.sticker_item, 1)
            idleUntil("the stickers' pictures") {
                descendants(activity.window.decorView).filterIsInstance<ImageView>()
                    .filter { it.contentDescription?.toString()?.startsWith(described.dropLast(1)) == true }
                    .toList()
                    .let { cells -> cells.size == 3 && cells.all { it.drawable != null } }
            }
            capture(activity, "settings/stickers/${Device.PHONE.id}_${look.id}")
            val scroll = descendants(activity.window.decorView).filterIsInstance<ScrollView>().first()
            val problems = LayoutChecks.page(scroll, activity.resources.displayMetrics.density) +
                LayoutChecks.ellipsized(scroll) + LayoutChecks.rightToLeft(scroll)
            assertEquals("layout problems on My stickers", emptyList<String>(), problems)
        }
        idle()
    }

    @Test
    fun makerSteps() {
        applyScreen(Device.PHONE, look)
        Robolectric.buildActivity(StickerMakerActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            activity.start(badgePicture())
            idle()
            val cut = activity.cutForTests!!
            cut.lasso(badgeOutline())
            descendants(activity.window.decorView).filterIsInstance<StickerCutView>().first().invalidate()
            idle()
            capture(activity, "settings/sticker_maker/cut_${Device.PHONE.id}_${look.id}")

            val next = activity.getString(R.string.sticker_next)
            descendants(activity.window.decorView).filterIsInstance<Button>().first { it.text.toString() == next }.performClick()
            idleUntil("the sticker preview") {
                descendants(activity.window.decorView).filterIsInstance<ImageView>().any { it.drawable != null }
            }
            capture(activity, "settings/sticker_maker/style_${Device.PHONE.id}_${look.id}")
        }
        idle()
    }

    private fun sticker(picture: Bitmap, look: StickerLook): Bitmap {
        val px = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
        val cut = CutSession(px, picture.width, picture.height)
        cut.lasso(badgeOutline())
        return StickerRender.render(px, cut.mask, look)!!.toBitmap()
    }

    companion object {
        private const val SIZE = 480

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks(): List<Look> = listOf(Look.LIGHT, Look.DARK, Look.RTL)

        /** The badge's shield, a little outside its drawn edge, as a lasso would go round it. */
        private fun shield(grow: Float): Path = Path().apply {
            val l = 120f - grow
            val r = 360f + grow
            val t = 90f - grow
            moveTo(l, t)
            lineTo(r, t)
            lineTo(r, 250f)
            quadTo(r, 350f, 240f, 400f + grow)
            quadTo(l, 350f, l, 250f)
            close()
        }

        fun badgeOutline(): FloatArray {
            val pts = ArrayList<Float>()
            val m = android.graphics.PathMeasure(shield(6f), true)
            val pos = FloatArray(2)
            var d = 0f
            while (d < m.length) {
                m.getPosTan(d, pos, null)
                pts += pos[0]
                pts += pos[1]
                d += 6f
            }
            return pts.toFloatArray()
        }

        /** A made-up striped shield with a star and "TG" on dark blue cloth: our own design. */
        fun badgePicture(): Bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), 0xFF1B2638.toInt(), 0xFF0E1522.toInt(), Shader.TileMode.CLAMP) })
            val weave = Paint().apply { color = 0x14FFFFFF }
            for (i in 0 until SIZE step 6) c.drawLine(i.toFloat(), 0f, 0f, i.toFloat(), weave)
            val shield = shield(0f)
            c.drawPath(shield, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE7B53B.toInt() })
            val inner = shield(-12f)
            c.save()
            c.clipPath(inner)
            c.drawColor(0xFF8BBDE7.toInt())
            val stripe = Paint().apply { color = 0xFF791D37.toInt() }
            var x = 120f
            while (x < 360f) { c.drawRect(x, 0f, x + 24f, SIZE.toFloat(), stripe); x += 48f }
            c.restore()
            c.drawPath(inner, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 8f; color = 0xFF14141A.toInt() })
            val star = Path().apply {
                for (i in 0 until 10) {
                    val a = Math.toRadians(-90.0 + i * 36.0)
                    val rad = if (i % 2 == 0) 34.0 else 14.0
                    val px = (240 + rad * Math.cos(a)).toFloat()
                    val py = (160 + rad * Math.sin(a)).toFloat()
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }
            c.drawPath(star, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE7B53B.toInt() })
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 96f
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
            }
            text.style = Paint.Style.STROKE
            text.strokeWidth = 14f
            text.color = 0xFF14141A.toInt()
            c.drawText("TG", 240f, 300f, text)
            text.style = Paint.Style.FILL
            text.color = 0xFFFFFFFF.toInt()
            c.drawText("TG", 240f, 300f, text)
        }
    }
}
