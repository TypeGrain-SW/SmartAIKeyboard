package com.github.dm17ryk.smartaikeyboard.ime

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.net.Uri
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream

/** A repeatable, non-private clipboard picture shared by the service and screenshot tests. */
internal object ClipPictureFixture {
    val uri: Uri = Uri.parse("content://fixture/picture")

    fun png(): ByteArray {
        val bitmap = Bitmap.createBitmap(960, 640, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, 530f, 0xff5363be.toInt(), 0xffffa37a.toInt(), Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
        paint.shader = null
        paint.color = 0xffffdc83.toInt()
        canvas.drawCircle(630f, 228f, 116f, paint)
        fun ridge(color: Long, vararg heights: Int) {
            paint.color = color.toInt()
            canvas.drawPath(Path().apply {
                moveTo(0f, 640f)
                heights.forEachIndexed { i, y -> lineTo(960f * i / heights.lastIndex, y.toFloat()) }
                lineTo(960f, 640f)
                close()
            }, paint)
        }
        ridge(0xff704f9a, 352, 250, 410, 325, 403, 276, 380)
        ridge(0xff283462, 364, 475, 319, 509, 410, 305)
        ridge(0xff102343, 425, 535, 572, 484, 442)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    fun set(context: Context, clip: ClipData = ClipData("", arrayOf("image/png"), ClipData.Item(uri))) {
        shadowOf(context.contentResolver).registerInputStream(uri, png().inputStream())
        val manager = context.getSystemService(ClipboardManager::class.java)
        manager.setPrimaryClip(clip)
        // Use the keyboard's clock, as in ClipChipServiceTest.
        ClipDescription::class.java.getDeclaredMethod("setTimestamp", Long::class.javaPrimitiveType)
            .invoke(manager.primaryClip!!.description, System.currentTimeMillis() - 1000)
    }
}
