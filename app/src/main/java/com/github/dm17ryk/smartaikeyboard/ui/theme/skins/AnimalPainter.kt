package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.withTranslation
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class AnimalArt { PAWS, PIGGY }

/** Animal keys (#528). All geometry is local to the face, so a press only translates the drawing. */
internal class AnimalPainter(private val art: AnimalArt, private val role: KeyRole, private val density: Float) {
    private class Layer(val path: Path, val paint: Paint)
    private val layers = mutableListOf<Layer>()
    private var width = -1f
    private var height = -1f
    var builds = 0
        private set

    val badge = role !in KeyRole.LETTERS
    val paw = art == AnimalArt.PAWS && !badge && role != KeyRole.SPACE
    /** Only letters wear ears. The numeric pad has a space icon instead of a space bar. */
    var enabled = true

    fun draw(canvas: Canvas, face: RectF) {
        if (!enabled || face.isEmpty) return
        if (width != face.width() || height != face.height()) {
            width = face.width()
            height = face.height()
            layers.clear()
            builds++
            when {
                badge -> animal()
                role == KeyRole.SPACE -> space()
                paw -> print(width / 2, padCenter(width, height), pawSize(width, height), Skins528.PAD, 0xFFE8688A.toInt())
                role == KeyRole.LETTER -> ears()
            }
        }
        canvas.withTranslation(face.left, face.top) {
            for (i in layers.indices) {
                val layer = layers[i]
                drawPath(layer.path, layer.paint)
            }
        }
    }

    /** One path can have a fill, a rounded outline, or both. All paints are made at build time. */
    private fun layer(path: Path, ink: Int, stroke: Float = 0f, shader: Shader? = null) {
        layers.add(Layer(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            if (stroke > 0f) {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
            }
            this.shader = shader
        }))
    }

    private fun oval(x: Float, y: Float, rx: Float, ry: Float, ink: Int, edge: Int = 0) {
        val path = Path().apply { addOval(x - rx, y - ry, x + rx, y + ry, Path.Direction.CW) }
        layer(path, ink)
        if (edge != 0) layer(path, edge, density * 0.48f)
    }

    private fun line(x: Float, y: Float, x2: Float, y2: Float, ink: Int, stroke: Float) {
        layer(Path().apply { moveTo(x, y); lineTo(x2, y2) }, ink, stroke)
    }

    private fun print(x: Float, y: Float, size: Float, pad: Int, beans: Int) {
        oval(x, y, size * 0.325f, size * 0.26f, pad)
        for (side in -1..1 step 2) {
            val dx = size * side
            oval(x + dx * 0.19f, y + size * 0.07f, size * 0.17f, size * 0.17f, pad)
            oval(x + dx * 0.37f, y - size * 0.28f, size * 0.105f, size * 0.128f, beans)
            oval(x + dx * 0.135f, y - size * 0.43f, size * 0.112f, size * 0.137f, beans)
        }
    }

    /**
     * Two floppy ears, as on the mockup: the base 24 units (of a 128-unit key) down the face, the tip
     * [EAR_RISE] units above its top edge, so the keyboard lets these keys draw past their cells
     * ([earsReachPast]). The inner ear is the outer one shrunk towards a point 16 units down.
     */
    private fun ears() {
        val unit = min(height / 128f, width / 88f)
        for (side in -1..1 step 2) {
            val dx = width * side
            val x = width / 2 + dx * 0.27f
            fun ear(scale: Float) = Path().apply {
                val span = dx * scale
                val y = 16 * unit
                val s = unit * scale
                moveTo(x - span * 0.15f, y + 8 * s)
                quadTo(x - span * 0.04f, y - 30 * s, x + span * 0.26f, y - (16 + EAR_RISE) * s)
                quadTo(x + span * 0.22f, y - 2 * s, x + span * 0.15f, y + 8 * s)
                close()
            }
            val outline = ear(1f)
            layer(outline, 0xFFF2A2B4.toInt())
            layer(outline, PIG_EDGE, 0.45f * density)
            layer(ear(0.6f), 0xFFE27C94.toInt())
        }
    }

    /**
     * The space bar: paw prints walking in from both sides, or a snout on the left. The language name and
     * the swipe arrows stay as on every skin, so the prints leave the arrows' ends free (the mockup's
     * outermost two are where the arrows are) and the name keeps right of the snout ([snoutRight]).
     */
    private fun space() {
        val cy = height / 2
        if (art == AnimalArt.PAWS) {
            val size = min(height * 0.26f, width * 0.071f)
            val pink = 0xFFF6A8BA.toInt()
            for (i in TRAIL_X.indices) {
                print(width * TRAIL_X[i], cy + TRAIL_Y[i] * height, size, pink, pink)
            }
        } else {
            val h = snoutHeight(width, height)
            val x = width * SNOUT_X
            oval(x, cy, SNOUT_HALF_WIDTH * h, 0.55f * h, 0xFFF496AA.toInt(), 0xFFD47088.toInt())
            for (side in -1..1 step 2) oval(x + side * 0.3f * h, cy, 0.13f * h, 0.2f * h, 0xFFB04864.toInt())
        }
    }

    private enum class Animal(val body: Int, val edge: Int) {
        CAT(0xFFF4A65C.toInt(), 0xFFC87434.toInt()),
        CORGI(0xFFEC9646.toInt(), 0xFFBE6828.toInt()),
        BUNNY(0xFFF2EEF6.toInt(), 0xFFBAB0C6.toInt()),
        PANDA(0xFFFCFCFC.toInt(), 0xFF28282E.toInt()),
        BEAR(0xFF9E6842.toInt(), 0xFF6C4226.toInt()),
        PIG(0xFFF8B2BE.toInt(), PIG_EDGE),
    }

    private fun animal() {
        val a = if (art == AnimalArt.PIGGY) Animal.PIG else when (role) {
            KeyRole.SHIFT -> Animal.CAT
            KeyRole.DELETE -> Animal.CORGI
            KeyRole.MODE -> Animal.BUNNY
            KeyRole.EMOJI -> Animal.PANDA
            else -> Animal.BEAR
        }
        val x = width / 2
        val y = height * 0.57f
        val rx = min(width * 0.4f, height * 0.5f)
        val ry = height * 0.3f
        val top = y - ry
        if (a == Animal.CAT || a == Animal.PIG) {
            val tail = Path()
            if (a == Animal.CAT) {
                tail.moveTo(x, top + ry * 0.25f)
                tail.quadTo(x + 0.05f * rx, 0.02f * height, x + 0.42f * rx, 0.12f * height)
            } else {
                // A tightening spiral with a short stem behind the body.
                tail.moveTo(x, top + 0.1f * ry)
                for (i in 0..40) {
                    val f = i / 40f
                    val angle = PI * (2.3f * f - 0.5f)
                    val r = 0.3f * ry * (1f - 0.6f * f)
                    tail.lineTo(x + 0.04f * rx + r * cos(angle).toFloat(), top - 0.3f * ry + r * sin(angle).toFloat())
                }
            }
            // As thick as the mockup's: a cat's tail 0.2 of the body's half-width, a pig's curl half that,
            // thin enough that the curl stays open.
            val stroke = rx * if (a == Animal.CAT) 0.2f else 0.1f
            layer(tail, a.edge, stroke + density)
            layer(tail, a.body, stroke)
        }
        oval(x, y, rx, ry, a.body, a.edge)
        for (side in -1..1 step 2) {
            val cx = x + side * 0.42f * rx
            val cy = y - 0.32f * ry
            val radius = min(rx, ry) * 0.42f
            val shine = RadialGradient(cx, cy, radius, 0x70FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            layer(Path().apply { addCircle(cx, cy, radius, Path.Direction.CW) }, Color.WHITE, shader = shine)
        }
        if (a != Animal.CORGI) {
            val crease = if (a == Animal.PANDA) 0x88AAAAB2.toInt() else (a.edge and 0xFFFFFF) or 0x80000000.toInt()
            line(x, y + 0.3f * ry, x, y + 0.86f * ry, crease, density * 0.4f)
        }
        when (a) {
            Animal.CAT -> for (i in -1..1) {
                val dx = i * rx * 0.22f
                line(x + dx, top + ry * 0.06f, x + dx * 0.75f, top + ry * 0.30f, 0xFFD67E3A.toInt(), rx * 0.083f)
            }
            Animal.CORGI -> {
                val fluff = Path().apply {
                    moveTo(x, y - ry * 0.02f)
                    for (side in -1..1 step 2) {
                        val dx = rx * side
                        cubicTo(x + dx * 0.12f, y - ry * 0.43f, x + dx * 0.68f, y - ry * 0.28f, x + dx * 0.63f, y + ry * 0.12f)
                        cubicTo(x + dx * 0.6f, y + ry * 0.46f, x + dx * 0.15f, y + ry * 0.57f, x, y + ry * 0.94f)
                        close()
                        moveTo(x, y - ry * 0.02f)
                    }
                }
                layer(fluff, 0xFFFFFAF2.toInt())
                oval(x, top + ry * 0.08f, rx * 0.13f, ry * 0.11f, a.body, a.edge)
            }
            Animal.BUNNY, Animal.PANDA -> {
                val r = rx * if (a == Animal.BUNNY) 0.2f else 0.13f
                val py = y - 0.42f * ry
                for (pass in 0..1) {
                    val spread = r * (0.70f - pass * 0.08f)
                    val size = r * (0.50f - pass * 0.06f)
                    for (i in 0..8) {
                        val angle = 2 * PI * i / 9
                        oval(x + spread * cos(angle).toFloat(), py + spread * sin(angle).toFloat(),
                            size, size, if (pass == 0) 0xFFD2CCD8.toInt() else Color.WHITE)
                    }
                }
                oval(x, py, r * 0.7f, r * 0.7f, Color.WHITE)
            }
            Animal.BEAR -> oval(x, y - 0.45f * ry, 0.15f * rx, 0.13f * ry, 0xFFB68E71.toInt(), a.edge)
            Animal.PIG -> Unit
        }
        for (side in -1..1 step 2) {
            val fx = x + side * rx * 0.5f
            val fy = y + ry * 0.84f
            val foot = when (a) {
                Animal.PANDA -> 0xFF2C2C34.toInt()
                Animal.BUNNY -> Color.WHITE
                else -> a.body
            }
            oval(fx, fy, rx * 0.27f, ry * 0.22f, foot, a.edge)
            if (a == Animal.PIG) {
                line(fx, fy - ry * 0.2f, fx, fy + ry * 0.2f, a.edge, density * 0.5f)
            } else {
                val sole = 0xFFF8A6B6.toInt()
                oval(fx, fy + ry * 0.05f, rx * 0.12f, ry * 0.09f, sole)
                for (i in -1..1) oval(fx + i * rx * 0.13f, fy - ry * 0.1f, rx * 0.045f, ry * 0.05f, sole)
            }
        }
        val r = badgeRadius(width, height)
        oval(1.22f * r, 1.22f * r, r, r, Color.WHITE, 0xFFE2C4CE.toInt())
    }

    companion object {
        private const val PIG_EDGE = 0xFFD4788C.toInt()
        /** How far a pig's ear tip rises above its key, in units of a 128-unit key. */
        private const val EAR_RISE = 8f

        /** Whether keys of [art] draw past the top of their cells (the pig's ears). */
        fun earsReachPast(art: AnimalArt?): Boolean = art == AnimalArt.PIGGY

        /** The space bar's paw prints, across and up or down by its width and height (see [space]). */
        private val TRAIL_X = floatArrayOf(0.15f, 0.24f, 0.76f, 0.85f)
        private val TRAIL_Y = floatArrayOf(0.14f, -0.14f, 0.14f, -0.14f)

        /** The snout's middle, across the space bar's face, and its half-width in snout heights. */
        private const val SNOUT_X = 0.31f
        private const val SNOUT_HALF_WIDTH = 0.85f

        private fun snoutHeight(w: Float, h: Float) = min(h * 0.42f, w * 0.13f)

        /** How far from the left of a space bar face [w] x [h] its snout reaches. */
        fun snoutRight(w: Float, h: Float): Float = w * SNOUT_X + SNOUT_HALF_WIDTH * snoutHeight(w, h)

        fun badgeRadius(w: Float, h: Float) = min(w * 0.205f, h * 0.135f)
        fun pawSize(w: Float, h: Float) = min(w * 0.93f, h * 0.86f)
        fun padCenter(w: Float, h: Float) = h * 0.48f + pawSize(w, h) * 0.16f

        /** Scattered tiny prints, made only when the deck cache misses. */
        fun pattern(canvas: Canvas, density: Float) {
            val random = SeededRandom(528)
            val step = 29f * density
            val stamp = AnimalPainter(AnimalArt.PAWS, KeyRole.LETTER, density)
            stamp.print(0f, 0f, 7.4f * density, 0x55F6B0C2, 0x55F6B0C2)
            for (row in 0..(canvas.height / step).toInt() + 1) {
                for (col in 0..(canvas.width / step).toInt() + 1) {
                    val x = col + (row % 2) * 0.5f + random.next() * 0.28f - 0.14f
                    val y = row + random.next() * 0.28f - 0.14f
                    canvas.withTranslation(x * step, y * step) {
                        rotate(random.next() * 68f - 34f)
                        for (layer in stamp.layers) drawPath(layer.path, layer.paint)
                    }
                }
            }
        }
    }
}
