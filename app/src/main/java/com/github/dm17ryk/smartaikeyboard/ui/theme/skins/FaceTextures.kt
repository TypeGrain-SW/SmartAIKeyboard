package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Shader
import kotlin.math.max

/**
 * The texture a skin lays over its key faces (#484, [CapEffect.Texture]): one tile of cloudy blotches of
 * its ink, made once and shared by every key; each key draws its own part of it (see [SkinCapPainter]). The
 * tile is mirrored past its edges, so a wide key shows no seam.
 */
internal object FaceTextures {
    /** The tile's side, in px. */
    const val TILE = 256

    private data class Key(val ink: Int, val scalePx: Int, val amount: Float)

    private val tiles = HashMap<Key, Bitmap>()

    /** A shader of [t]'s tile at [density]. */
    @Synchronized
    fun shader(t: CapEffect.Texture, density: Float): Shader {
        val key = Key(t.ink, max(2, (t.scaleDp * density).toInt()), t.amount.coerceIn(0f, 1f))
        val tile = tiles.getOrPut(key) { render(key) }
        return BitmapShader(tile, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
    }

    private fun render(key: Key): Bitmap {
        val s = key.scalePx.toFloat()
        val rgb = key.ink and 0x00FFFFFF
        val inkAlpha = (key.ink ushr 24) / 255f
        val px = IntArray(TILE * TILE)
        for (y in 0 until TILE) for (x in 0 until TILE) {
            val a = (DeckTextures.cloud(x / s, y / s, SEED) * key.amount * inkAlpha * 255f).toInt().coerceIn(0, 255)
            px[y * TILE + x] = (a shl 24) or rgb
        }
        return Bitmap.createBitmap(px, TILE, TILE, Bitmap.Config.ARGB_8888)
    }

    private const val SEED = 7
}
