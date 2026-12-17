package com.github.dm17ryk.smartaikeyboard.ime

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.PersistableBundle
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputContentInfo
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.InputStream
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClipPicturesTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val uri = ClipPictureFixture.uri

    @After
    fun resetHistory() {
        ClipStore::class.java.getDeclaredField("book").apply { isAccessible = true }.set(null, null)
        // Each retry test uses its own copy time, so the once-per-process retry set needs no reset.
        ClipStore.settling.clear()
    }

    @Test
    fun `text, image, mixed and private copies never coerce a URI to text`() {
        assertEquals(PrimaryCopy("caption", null, false), PrimaryCopy.read(ClipData.newPlainText("", "caption")))
        val clip = ClipData("", arrayOf("image/png", "text/plain"), ClipData.Item(uri))
        assertEquals(PrimaryCopy(null, uri, false), PrimaryCopy.read(clip))
        clip.addItem(ClipData.Item("caption"))
        assertEquals(PrimaryCopy("caption", uri, false), PrimaryCopy.read(clip))
        val mixed = ClipData("", arrayOf("image/*"), ClipData.Item("caption", null, uri))
        assertEquals(PrimaryCopy("caption", uri, false), PrimaryCopy.read(mixed))
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        assertEquals(PrimaryCopy("caption", null, true), PrimaryCopy.read(clip))
        assertNull(PrimaryCopy.read(ClipData.newRawUri("", uri)).picture)
        assertNull(PrimaryCopy.read(ClipData("", arrayOf("image/png"), ClipData.Item(Uri.parse("file:///test")))).picture)
    }

    private fun capture(at: Long = 1): ClipImage {
        shadowOf(app.contentResolver).registerInputStream(uri, ClipPictureFixture.png().inputStream())
        val result = ClipPictures.capture(app, uri, at)
        val files = File(app.filesDir, ClipPictures.DIR).listFiles().orEmpty()
        return checkNotNull(result) { "Import failed, ${files.size} files left, temporary=${files.count { it.extension == "part" }}" }
    }

    @Test
    fun `copy preserves bytes and limits the preview to 256 pixels`() {
        val image = capture()
        assertEquals(960, image.width)
        assertEquals(640, image.height)
        assertEquals("image/png", image.mime)
        assertEquals(256, ClipPictures.cached(image)!!.width)
        val original = ClipPictures.file(app, image)
        assertEquals(File(app.filesDir, "clips"), original.parentFile)
        assertEquals(original.length(), image.bytes)
        assertArrayEquals(ClipPictureFixture.png(), original.readBytes())
    }

    @Test
    fun `oversize, corrupt and revoked streams leave no files`() {
        val resolver = shadowOf(app.contentResolver)
        val large = ByteArray(ClipImage.MAX_BYTES.toInt() + 1)
        ClipPictureFixture.png().copyInto(large)
        val revoked = object : InputStream() {
            override fun read(): Int = throw SecurityException()
        }
        for (stream in listOf(large.inputStream(), "broken".byteInputStream(), revoked)) {
            resolver.registerInputStream(uri, stream)
            var failed = false
            assertNull(ClipPictures.capture(app, uri, 1) { failed = true })
            // Only a read error may pass and be tried again; too big or not a picture stays dropped.
            assertEquals(stream === revoked, failed)
            val remaining = File(app.filesDir, ClipPictures.DIR).listFiles().orEmpty()
            assertTrue("left ${remaining.size} files after ${stream.javaClass.simpleName}", remaining.isEmpty())
        }
    }

    @Test
    fun `a picture whose read failed is tried again`() {
        val book = ClipBook(object : ClipStorage {
            override fun read(): String? = null
            override fun write(text: String) {}
            override fun delete() {}
        })
        assertTrue(book.markPicture(5))
        assertFalse(book.markPicture(5))
        book.unmarkPicture(4)
        assertFalse(book.markPicture(5))
        book.unmarkPicture(5)
        assertTrue(book.markPicture(5))
    }

    /** A source whose grant is gone: every read fails; [reads] counts the attempts. */
    private fun revokedSource(): AtomicInteger {
        val reads = AtomicInteger()
        shadowOf(app.contentResolver).registerInputStream(uri, object : InputStream() {
            override fun read(): Int {
                reads.incrementAndGet()
                throw SecurityException()
            }
        })
        return reads
    }

    /** Waits until every capture has settled, then runs what they posted to the main thread. */
    private fun settle() {
        idleUntil("captures settled") { ClipStore.settling.isEmpty() }
        ClipStore.drainSaves()
        idle()
    }

    /** Asks the store to capture [at], then checks the source was read [expected] times in all. */
    private fun attempt(at: Long, reads: AtomicInteger, expected: Int) {
        ClipStore.capture(app, uri, at, keepable = true) {}
        settle()
        assertEquals(expected, reads.get())
    }

    @Test
    fun `a failed read is tried once more, not on every open`() {
        val reads = revokedSource()
        resetHistory()
        ClipStore.items(app)
        attempt(701, reads, 1)
        attempt(701, reads, 2) // the one more try
        attempt(701, reads, 2) // still broken: left alone
    }

    @Test
    fun `a read that fails after Clear does not bring the cleared picture back`() {
        val reads = revokedSource()
        resetHistory()
        ClipStore.items(app)
        ClipStore.capture(app, uri, 801, keepable = true) {}
        ClipStore.clear(app)
        settle()
        assertEquals(1, reads.get())
        attempt(801, reads, 1)
    }

    @Test
    fun `a mark from before a restart ends the grace`() {
        val picture = File(File(app.filesDir, ClipPictures.DIR).apply { mkdirs() }, "3".repeat(32) + ".png")
        picture.writeText("x")
        val mark = File(picture.path + ClipPictures.HANDED_OUT)
        mark.writeText("5000")
        assertEquals(0L, ClipPictures.graceLeft(picture, now = 1000))
        assertFalse(mark.exists())
        mark.writeText("5000")
        assertEquals(ClipPictures.GRACE_MS - 1000, ClipPictures.graceLeft(picture, now = 6000))
        picture.delete()
        mark.delete()
    }

    @Test
    @Config(shadows = [HostClipPaths::class], instrumentedPackages = ["androidx.core.content"])
    fun `a picture handed to an app keeps its file for a while after its card goes`() {
        Robolectric.buildContentProvider(ClipPictureProvider::class.java).create()
        resetHistory()
        ClipStore.items(app)
        val image = capture()
        ClipStore.update(app) { ClipHistory.add(it, image) }
        assertTrue(ClipPictures.copy(app, image))
        val picture = ClipPictures.file(app, image)
        assertTrue(ClipPictures.graceLeft(picture) > 0)
        ClipStore.update(app) { ClipHistory.delete(it, it.single { item -> item.image == image }) }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))
        ClipStore.drainSaves()
        assertTrue("the app may still read it", ClipPictures.file(app, image).exists())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ClipPictures.GRACE_MS))
        idleUntil("handed-out picture removed after the grace time") { !ClipPictures.file(app, image).exists() }
        assertEquals(0L, ClipPictures.graceLeft(picture))
        assertFalse("the hand-out mark goes too", File(picture.path + ClipPictures.HANDED_OUT).exists())
    }

    @Test
    @Config(shadows = [HostClipPaths::class], instrumentedPackages = ["androidx.core.content"])
    fun `the grace outlives the keyboard being stopped`() {
        Robolectric.buildContentProvider(ClipPictureProvider::class.java).create()
        val image = capture()
        assertTrue(ClipPictures.copy(app, image))
        val picture = ClipPictures.file(app, image)
        // Old enough that the next load's sweep counts it as left over, and not in the saved history.
        picture.setLastModified(System.currentTimeMillis() - 60_000)
        File(picture.path + ClipPictures.HANDED_OUT).setLastModified(System.currentTimeMillis() - 60_000)
        // Left over the same way but never handed out: the same sweep takes it, so the sweep did run.
        val other = File(picture.parentFile, "4".repeat(32) + ".png").apply {
            writeText("x")
            setLastModified(System.currentTimeMillis() - 60_000)
        }
        resetHistory() // a new process: nothing in memory
        ClipStore.items(app)
        ClipStore.drainSaves()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))
        ClipStore.drainSaves()
        idle()
        assertFalse("the sweep ran", other.exists())
        assertTrue("the app that got it may still read it", picture.exists())
    }

    @Test
    fun `a load's sweep removes left-over files but never a picture being copied`() {
        val dir = File(app.filesDir, ClipPictures.DIR).apply { mkdirs() }
        val leftover = File(dir, "0".repeat(32) + ".png").apply { writeText("x"); setLastModified(System.currentTimeMillis() - 60_000) }
        val interrupted = File(dir, "1".repeat(32) + ".part").apply { writeText("x"); setLastModified(System.currentTimeMillis() - 60_000) }
        // Written just now, as a copy in progress is when the sweep is asked for: its file time is new.
        val copying = File(dir, "2".repeat(32) + ".part").apply { writeText("x") }
        // An older copy whose capture has not settled yet (a late sweep, after a failed first load).
        val settling = "5".repeat(32)
        val unsettled = File(dir, "$settling.png").apply { writeText("x"); setLastModified(System.currentTimeMillis() - 60_000) }
        resetHistory()
        ClipStore.settling.add(settling)
        try {
            ClipStore.items(app) // loads the history and asks for a sweep
            ClipStore.drainSaves()
            idle()
            assertFalse("a left-over picture is swept", leftover.exists())
            assertFalse("an interrupted copy is swept", interrupted.exists())
            assertTrue("a copy in progress is not swept", copying.exists())
            assertTrue("a capture not yet in the history is not swept", unsettled.exists())
        } finally {
            ClipStore.settling.remove(settling)
            copying.delete()
            unsettled.delete()
        }
    }

    @Test
    fun `oldest unpinned picture goes first even with pinned pictures and older text`() {
        fun image(i: Int) = ClipImage(i.toString().padStart(32, '0'), "image/png", 10, 20, ClipImage.MAX_BYTES, i.toLong())
        var cards = listOf(ClipItem("old", 0))
        for (i in 1..5) cards = ClipHistory.add(cards, image(i))
        cards = ClipHistory.setPin(cards, cards.first { it.image == image(1) }, true, 6)
        cards = ClipHistory.add(cards, image(6))
        assertEquals(listOf(6L, 5L, 4L, 3L, 1L), cards.mapNotNull { it.image?.copiedAt })
        assertEquals("old", cards.last().text)
        assertTrue(cards.single { it.pinned }.image == image(1))
        val pinned = cards.map { it.copy(pinned = true) }
        assertEquals(pinned, ClipHistory.add(pinned, image(7)))
        assertEquals(cards, ClipHistory.add(cards, image(7).copy(bytes = ClipImage.MAX_BYTES + 1)))
    }

    @Test
    fun `pins survive clear and expiry, unpin restarts the clock, delete removes just one file`() {
        resetHistory()
        ClipStore.items(app)
        val images = (1L..4L).map { capture(it) }
        ClipStore.update(app) { images.fold(it, ClipHistory::add) }
        val first = ClipStore.items(app).single { it.image == images[0] }
        ClipStore.update(app) { ClipHistory.setPin(it, first, true, 5) }
        ClipStore.prune(app, 12, 10)
        fun gone(index: Int) = !ClipPictures.file(app, images[index]).exists()
        idleUntil("expired picture removed") { gone(1) }
        assertFalse(gone(0))
        assertFalse(gone(2))
        ClipStore.update(app) { ClipHistory.delete(it, it.first { item -> item.image == images[2] }) }
        idleUntil("deleted picture removed") { gone(2) }
        assertFalse(gone(3))
        ClipStore.clear(app)
        idleUntil("cleared picture removed") { gone(3) }
        assertFalse(gone(0))
        ClipStore.update(app) { ClipHistory.setPin(it, first, false, 50) }
        ClipStore.prune(app, 59, 10)
        assertEquals(1, ClipStore.items(app).size)
        ClipStore.prune(app, 60, 10)
        idleUntil("unpinned picture expired") { gone(0) }
    }

    @Test
    fun `legacy store loads and a missing image drops only that card`() {
        val file = File(app.filesDir, "clipboard/history")
        file.parentFile!!.mkdirs()
        val old = "@42:4\n!42:4\n42\t1\ttext\n"
        file.writeText(old)
        resetHistory()
        val text = ClipItem("text", 42, true)
        assertEquals(listOf(text), ClipStore.items(app))
        val image = capture()
        val card = ClipItem("", 1, image = image)
        file.writeText(old + ClipHistory.encode(listOf(card)))
        resetHistory()
        assertEquals(listOf(text, card), ClipStore.items(app))
        assertEquals("42:4", ClipStore.dismissed(app))
        ClipPictures.file(app, image).delete()
        resetHistory()
        assertEquals(listOf(text), ClipStore.items(app))
        assertTrue(ClipHistory.decode(ClipHistory.encode(listOf(card)).replace(image.id, "../other")).isEmpty())
    }

    @Test
    @Config(shadows = [HostClipPaths::class], instrumentedPackages = ["androidx.core.content"])
    fun `exact or wildcard editors get a private read grant and fallback republishes only on request`() {
        Robolectric.buildContentProvider(ClipPictureProvider::class.java).create()
        val image = capture()
        val info = EditorInfo()
        val received = mutableListOf<InputContentInfo>()
        var accept = true
        val connection = object : BaseInputConnection(View(app), true) {
            override fun commitContent(inputContentInfo: InputContentInfo, flags: Int, opts: Bundle?): Boolean {
                assertEquals(InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, flags)
                received.add(inputContentInfo)
                return accept
            }
        }
        for (mime in listOf("image/*", "image/png")) {
            EditorInfoCompat.setContentMimeTypes(info, arrayOf(mime))
            assertTrue(ClipPictures.commit(app, image, info, connection))
            val content = received.last()
            assertEquals(app.packageName + ".clips", content.contentUri.authority)
            assertTrue(content.description.hasMimeType("image/png"))
            assertNotEquals(uri, content.contentUri)
        }
        accept = false
        assertFalse(ClipPictures.commit(app, image, info, connection))
        EditorInfoCompat.setContentMimeTypes(info, arrayOf("image/jpeg"))
        assertFalse(ClipPictures.commit(app, image, info, connection))
        assertEquals(3, received.size)
        assertTrue(ClipPictures.copy(app, image))
        val clip = app.getSystemService(ClipboardManager::class.java).primaryClip!!
        assertEquals(received.first().contentUri, clip.getItemAt(0).uri)
        assertTrue(clip.description.hasMimeType("image/png"))
        ClipPictures.delete(app, image)
        assertFalse(ClipPictures.copy(app, image))
        assertFalse(ClipPictures.commit(app, image, EditorInfo().apply { contentMimeTypes = arrayOf("image/*") }, connection))
    }
}
