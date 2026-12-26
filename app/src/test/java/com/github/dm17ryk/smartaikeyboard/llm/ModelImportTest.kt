package com.github.dm17ryk.smartaikeyboard.llm

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/** Adding a model from a picked file (#327), with tiny GGUF files written here. */
@RunWith(RobolectricTestRunner::class)
class ModelImportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var registry: ModelRegistry
    private val roomy = ModelImport.Phone(freeBytes = 100L shl 30, totalRamBytes = 8L shl 30)

    @Before
    fun setUp() {
        context.getSharedPreferences(ModelStore.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        registry = ModelRegistry(context)
        registry.userDir.deleteRecursively()
    }

    private fun add(bytes: ByteArray, phone: ModelImport.Phone = roomy, cancelled: () -> Boolean = { false }) =
        ModelImport.fromStream(registry, "Qwen2.5-0.5B-Instruct-Q4_K_M.gguf", bytes.size.toLong(), "file: qwen.gguf", phone, { ByteArrayInputStream(bytes) }, cancelled = cancelled)

    @Test
    fun `a chat model is copied in, hashed and listed`() {
        val bytes = model(template = "<|im_start|>{{ role }}<|im_end|>")
        val result = add(bytes)
        assertTrue(result.toString(), result is ModelImport.Result.Added)
        val entry = (result as ModelImport.Result.Added).entry
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals(sha, entry.sha256)
        assertEquals(ModelEntry.userId(sha), entry.id)
        assertEquals("Tiny Qwen", entry.name)
        assertEquals("Q4_K_M", entry.quantisation)
        assertEquals(ChatFormat.CHATML, entry.format)
        assertEquals(bytes.size.toLong(), entry.sizeBytes)
        assertEquals(2048L, entry.contextLength)
        assertTrue(registry.file(entry).readBytes().contentEquals(bytes))
        assertFalse(File(registry.userDir, ModelImport.PARTIAL).exists())
        assertEquals(listOf(ModelEntry.DEFAULT, entry), registry.all())
    }

    @Test
    fun `a model without a usable template is refused and nothing is copied`() {
        val result = add(model(template = null))
        assertEquals(ModelImport.Result.Failed(ModelProblem.NoTemplate), result)
        assertEquals(listOf(ModelEntry.DEFAULT), registry.all())
        assertTrue(registry.userDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun `a file that is not a model is refused`() {
        assertEquals(ModelImport.Result.Failed(ModelProblem.NotGguf), add("hello, not a model".toByteArray()))
    }

    @Test
    fun `a file too big for the storage or the memory is refused before copying`() {
        val bytes = model(template = "[INST]")
        val full = add(bytes, ModelImport.Phone(freeBytes = 10, totalRamBytes = 8L shl 30))
        assertTrue(full.toString(), (full as ModelImport.Result.Failed).problem is ModelProblem.NoSpace)
        val small = add(bytes, ModelImport.Phone(freeBytes = 100L shl 30, totalRamBytes = 100))
        assertTrue(small.toString(), (small as ModelImport.Result.Failed).problem is ModelProblem.TooBig)
        assertTrue(registry.userDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun `a file of unknown size stops copying before it eats the storage reserve`() {
        val bytes = model(template = "[INST]")
        val tight = ModelImport.Phone(freeBytes = ModelLimits.SPARE_BYTES + 100, totalRamBytes = 8L shl 30)
        val result = ModelImport.fromStream(registry, "x.gguf", -1, "file: x.gguf", tight, { ByteArrayInputStream(bytes) })
        assertEquals(ModelImport.Result.Failed(ModelProblem.NoRoom), result)
        assertTrue(registry.userDir.listFiles().isNullOrEmpty())
        assertEquals(listOf(ModelEntry.DEFAULT), registry.all())
    }

    @Test
    fun `the same file twice is listed once`() {
        val bytes = model(template = "[INST]")
        add(bytes)
        assertEquals(ModelImport.Result.Failed(ModelProblem.Already), add(bytes))
        assertEquals(2, registry.all().size)
    }

    @Test
    fun `a cancelled copy leaves nothing behind`() {
        assertEquals(ModelImport.Result.Cancelled, add(model(template = "[INST]"), cancelled = { true }))
        assertTrue(registry.userDir.listFiles().isNullOrEmpty())
        assertEquals(1, registry.all().size)
    }

    @Test
    fun `a finished download is checked and listed under its own name`() {
        registry.userDir.mkdirs()
        val file = File(registry.userDir, "download-1.part").apply { writeBytes(model(template = "<|start_header_id|>x<|end_header_id|>")) }
        val result = ModelImport.fromFile(registry, file, "Llama-3.2-1B-Instruct-Q8_0.gguf", "https://example.org/x.gguf", 8L shl 30)
        val entry = (result as ModelImport.Result.Added).entry
        assertEquals(ChatFormat.LLAMA3, entry.format)
        assertFalse(file.exists())
        assertTrue(registry.file(entry).exists())
        // A broken one is deleted.
        val broken = File(registry.userDir, "download-2.part").apply { writeBytes(ByteArray(10)) }
        assertTrue(ModelImport.fromFile(registry, broken, "x.gguf", "x", 8L shl 30) is ModelImport.Result.Failed)
        assertFalse(broken.exists())
    }

    /** A GGUF header for a small model, then some bytes standing in for the weights. */
    private fun model(template: String?): ByteArray {
        val kv = ByteArrayOutputStream()
        var count = 0
        fun le(v: Long, n: Int) = repeat(n) { kv.write(((v ushr (8 * it)) and 0xff).toInt()) }
        fun str(s: String) { val b = s.toByteArray(); le(b.size.toLong(), 8); kv.write(b) }
        fun string(k: String, v: String) { count++; str(k); le(8, 4); str(v) }
        string("general.architecture", "qwen2")
        string("general.name", "Tiny Qwen")
        count++; str("qwen2.context_length"); le(4, 4); le(2048, 4)
        template?.let { string("tokenizer.chat_template", it) }
        val out = ByteArrayOutputStream()
        fun head(v: Long, n: Int) = repeat(n) { out.write(((v ushr (8 * it)) and 0xff).toInt()) }
        out.write("GGUF".toByteArray())
        head(3, 4)
        head(1, 8)
        head(count.toLong(), 8)
        out.write(kv.toByteArray())
        out.write(ByteArray(4096) { (it * 31).toByte() })
        return out.toByteArray()
    }
}
