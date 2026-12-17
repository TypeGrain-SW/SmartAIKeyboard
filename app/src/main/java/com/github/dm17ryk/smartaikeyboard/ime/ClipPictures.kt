package com.github.dm17ryk.smartaikeyboard.ime

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import java.io.File
import java.util.UUID

/** A separate provider keeps the picture grant independent of the log-sharing provider. */
class ClipPictureProvider : FileProvider()

/** The URI is only for the immediate read. Never coerce it to text or keep it in the history. */
internal data class PrimaryCopy(val text: CharSequence?, val picture: Uri?, val sensitive: Boolean) {
    companion object {
        fun read(clip: ClipData?): PrimaryCopy {
            if (clip == null || clip.itemCount == 0) return PrimaryCopy(null, null, false)
            val description = clip.description
            // ClipDescription.EXTRA_IS_SENSITIVE by value, also on Android before 13.
            val sensitive = description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true
            val items = (0 until clip.itemCount).map { clip.getItemAt(it) }
            val picture = if (!sensitive && description.hasMimeType("image/*")) {
                items.firstNotNullOfOrNull { it.uri?.takeIf { uri -> uri.scheme == ContentResolver.SCHEME_CONTENT } }
            } else null
            return PrimaryCopy(items.firstNotNullOfOrNull { it.text }, picture, sensitive)
        }
    }
}

/** The only persistent bytes are the original, including animation. Rebuild a cold preview by sampling. */
internal object ClipPictures {
    const val DIR = "clips"
    private const val SIDE = 256
    private val previews = LruCache<String, Bitmap>(16)

    /**
     * How long a picture handed to another app (pasted, or put on the clipboard by Copy picture) keeps
     * its file after its card is deleted or expires: the app may read the URI only when it sends.
     */
    const val GRACE_MS = 15 * 60_000L

    /**
     * Beside a picture handed to an app, a small file holds when it was handed out (the time since the
     * phone started), so the grace survives the keyboard's process being stopped.
     */
    const val HANDED_OUT = ".out"

    fun file(context: Context, image: ClipImage) = File(File(context.filesDir, DIR), image.filename)

    private fun marker(picture: File) = File(picture.parentFile, picture.name + HANDED_OUT)

    /**
     * Written whole and renamed into place, so a grace check on the save thread never reads half a mark
     * (and lets the picture go early). A few bytes, on the main thread right after the hand-out.
     */
    private fun handedOut(context: Context, image: ClipImage) {
        val picture = file(context, image)
        val mark = marker(picture)
        val temp = File(mark.path + ".part")
        try {
            temp.writeText(SystemClock.elapsedRealtime().toString())
            // Its card was deleted meanwhile: no mark for a picture that is gone.
            if (!picture.exists() || !temp.renameTo(mark)) temp.delete()
            // Deleted between the check and the rename (the delete takes the picture, then its mark).
            else if (!picture.exists()) mark.delete()
        } catch (_: java.io.IOException) {
            // Without the mark the file just goes with its card, as before the grace.
            temp.delete()
        }
    }

    /**
     * How long [picture] must still be kept for an app that got it ([GRACE_MS]); 0 when it may go now,
     * and then its mark goes too. Reads a file: call off the main thread.
     */
    fun graceLeft(picture: File, now: Long = SystemClock.elapsedRealtime()): Long {
        val mark = marker(picture)
        val at = try {
            mark.readText().trim().toLongOrNull()
        } catch (_: java.io.IOException) {
            null
        } ?: return 0L
        // A time after now: the phone restarted since, and the app that got it with it.
        val left = if (at > now) 0L else at + GRACE_MS - now
        if (left > 0) return left
        mark.delete()
        return 0L
    }

    /**
     * On the capture worker. A provider may report no length, lie about it or lose its grant mid-read.
     * [failed] runs when the read failed for a reason that may pass (an I/O or permission error), so the
     * copy can be tried again; a copy that is too big, not a picture or too large to decode is not kept.
     */
    fun capture(context: Context, uri: Uri, at: Long, id: String = newId(), failed: () -> Unit = {}): ClipImage? {
        val dir = File(context.filesDir, DIR)
        val temp = File(dir, "$id.part")
        try {
            dir.mkdirs()
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var size = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        size += count
                        if (size > ClipImage.MAX_BYTES) return null
                        output.write(buffer, 0, count)
                    }
                }
            } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            temp.inputStream().use { BitmapFactory.decodeStream(it.buffered(), null, bounds) }
            val mime = bounds.outMimeType ?: return null
            if (mime !in ClipImage.extensions || bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val image = ClipImage(id, mime, bounds.outWidth, bounds.outHeight, temp.length(), at)
            val preview = decode(temp, image) ?: return null
            if (!temp.renameTo(file(context, image))) return null
            previews.put(id, preview)
            return image
        } catch (_: Exception) {
            // A provider's exception can contain a private URI.
            failed()
            return null
        } catch (_: OutOfMemoryError) {
            // A hostile picture can defeat the sampling; losing one preview must not end the keyboard.
            // Not tried again: the same picture would run out of memory each time the keyboard opens.
            return null
        } finally {
            temp.delete()
        }
    }

    /** The name of a picture's files before the extension: `<id>.part` while copying, then `<id>.png`. */
    fun newId(): String = UUID.randomUUID().toString().replace("-", "")

    /** The [newId] a picture file or its hand-out mark belongs to. */
    fun idOf(file: File): String = file.name.substringBefore('.')

    private fun decode(file: File, image: ClipImage): Bitmap? {
        val options = BitmapFactory.Options().apply { inSampleSize = 1 }
        val longest = maxOf(image.width, image.height)
        while (longest / options.inSampleSize >= SIDE * 2) options.inSampleSize *= 2
        val bitmap = file.inputStream().use { BitmapFactory.decodeStream(it.buffered(), null, options) } ?: return null
        val side = maxOf(bitmap.width, bitmap.height)
        if (side <= SIDE) return bitmap
        return Bitmap.createScaledBitmap(
            bitmap, maxOf(1, bitmap.width * SIDE / side), maxOf(1, bitmap.height * SIDE / side), true,
        )
    }

    fun cached(image: ClipImage): Bitmap? = previews.get(image.id)

    fun preview(context: Context, image: ClipImage): Bitmap? = try {
        cached(image) ?: decode(file(context, image), image)?.also { previews.put(image.id, it) }
    } catch (_: java.io.IOException) {
        null // the card expired while the preview was queued
    } catch (_: OutOfMemoryError) {
        null
    }

    fun delete(context: Context, image: ClipImage) {
        previews.remove(image.id)
        val picture = file(context, image)
        picture.delete()
        marker(picture).delete()
    }

    fun authority(context: Context) = context.packageName + ".clips"

    private fun uri(context: Context, image: ClipImage): Uri {
        val file = file(context, image)
        check(file.isFile)
        return FileProvider.getUriForFile(context, authority(context), file)
    }

    fun commit(context: Context, image: ClipImage, editor: EditorInfo, connection: InputConnection): Boolean {
        return try {
            if (EditorInfoCompat.getContentMimeTypes(editor).none { it == "image/*" || it == image.mime }) {
                return false
            }
            val description = ClipDescription("", arrayOf(image.mime))
            val content = InputContentInfoCompat(uri(context, image), description, null)
            connection.finishComposingText()
            InputConnectionCompat.commitContent(
                connection, editor, content, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null,
            ).also { if (it) handedOut(context, image) }
        } catch (_: RuntimeException) {
            false
        }
    }

    /** ClipboardManager grants readers temporary access to a content URI on the primary clip. */
    fun copy(context: Context, image: ClipImage): Boolean = try {
        val data = ClipData.newUri(context.contentResolver, "", uri(context, image))
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(data)
        handedOut(context, image)
        true
    } catch (_: RuntimeException) {
        false
    }
}
