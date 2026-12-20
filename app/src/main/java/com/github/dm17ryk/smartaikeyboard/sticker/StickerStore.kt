package com.github.dm17ryk.smartaikeyboard.sticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.ui.theme.PhotoEffects
import java.io.File
import java.io.IOException
import kotlin.random.Random

/**
 * The user's stickers (#541): PNG files with see-through edges in one private folder. They are cut
 * from the user's own pictures (faces included), so the folder is left out of Android backup and
 * device transfer (see backup_rules.xml) and never reaches debug logs; only counts are logged.
 *
 * An id is the save time in base 36 and a random tail, only `a-z` and `0-9`: ids sort by age,
 * and no id can point outside the folder.
 */
object StickerStore {
    /** The folder under the app's files that holds the stickers. */
    const val DIR = "stickers"
    private const val EXT = ".png"
    private val ID = Regex("[a-z0-9]{1,40}")
    private const val TIME_DIGITS = 10
    private const val TAIL_DIGITS = 4
    private const val TAIL_RANGE = 36 * 36 * 36 * 36
    private var lastTime = 0L

    fun dir(ctx: Context): File = File(ctx.filesDir, DIR)

    /** The file of sticker [id], or null when [id] is not one of ours. */
    fun file(ctx: Context, id: String): File? = if (ID.matches(id)) File(dir(ctx), id + EXT) else null

    /** The ids of all stickers, newest first. */
    fun list(ctx: Context): List<String> =
        dir(ctx).listFiles()
            ?.filter { it.isFile && it.name.endsWith(EXT) }
            ?.map { it.name.removeSuffix(EXT) }
            ?.filter { ID.matches(it) }
            ?.sortedDescending()
            .orEmpty()

    /** Saves [sticker] as a new sticker and returns its id, or null if it could not be written. Slow. */
    fun save(ctx: Context, sticker: Bitmap): String? {
        val id = newId()
        val target = file(ctx, id) ?: return null
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, target.name + ".part")
        val written = try {
            part.outputStream().use { sticker.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: IOException) {
            DebugLog.event("sticker_save_failed", "error" to e.javaClass.simpleName)
            false
        }
        // Written whole first, then put in place: nothing ever reads half a sticker.
        if (!written || !part.renameTo(target)) {
            part.delete()
            return null
        }
        DebugLog.event("sticker_saved", "count" to list(ctx).size)
        return id
    }

    /** Sticker [id] at no more than about [maxSide] pixels on its longest side, or null. Slow. */
    fun load(ctx: Context, id: String, maxSide: Int): Bitmap? {
        val f = file(ctx, id)?.takeIf { it.isFile } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = PhotoEffects.sampleSize(bounds.outWidth, bounds.outHeight, maxSide) }
        val raw = BitmapFactory.decodeFile(f.path, opts) ?: return null
        val (w, h) = PhotoEffects.fitWithin(raw.width, raw.height, maxSide)
        if (w == raw.width && h == raw.height) return raw
        return Bitmap.createScaledBitmap(raw, w, h, true).also { if (it !== raw) raw.recycle() }
    }

    /** Deletes sticker [id]; false when there was no such sticker. */
    fun delete(ctx: Context, id: String): Boolean {
        val f = file(ctx, id)?.takeIf { it.isFile } ?: return false
        return f.delete()
    }

    @Synchronized
    private fun newId(): String {
        // Never the same time twice, so the newest sticker always sorts first.
        val now = maxOf(System.currentTimeMillis(), lastTime + 1)
        lastTime = now
        val time = now.toString(36).padStart(TIME_DIGITS, '0')
        val tail = Random.nextInt(TAIL_RANGE).toString(36).padStart(TAIL_DIGITS, '0')
        return time + tail
    }
}
