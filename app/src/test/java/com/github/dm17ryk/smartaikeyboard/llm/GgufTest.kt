package com.github.dm17ryk.smartaikeyboard.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** The GGUF header (#327), from small files written here: the weights are never needed. */
class GgufTest {

    @Test
    fun `reads the architecture, name, quantisation, context and chat template`() {
        val bytes = gguf {
            str("general.architecture", "qwen2")
            str("general.name", "Qwen2.5 0.5B Instruct")
            u32("general.file_type", 15)
            u32("qwen2.context_length", 32768)
            // A vocabulary in the way, as in every real file: skipped, not kept.
            strArray("tokenizer.ggml.tokens", listOf("a", "b", "<|im_start|>"))
            f32Array("tokenizer.ggml.scores", 3)
            str("tokenizer.chat_template", "{% for m in messages %}<|im_start|>{{ m.role }}{% endfor %}")
        }
        val info = Gguf.read(ByteArrayInputStream(bytes))
        assertEquals(3, info.version)
        assertEquals("qwen2", info.architecture)
        assertEquals("Qwen2.5 0.5B Instruct", info.name)
        assertEquals(15, info.fileType)
        assertEquals(32768L, info.contextLength)
        assertTrue(info.chatTemplate!!.contains("<|im_start|>"))
        assertEquals("Q4_K_M", Gguf.quantisation(info.fileType, "x.gguf"))
        assertEquals(ChatFormat.CHATML, ChatFormat.forTemplate(info.architecture, info.chatTemplate))
    }

    @Test
    fun `a file without a template or name reads with them missing`() {
        val info = Gguf.read(ByteArrayInputStream(gguf { str("general.architecture", "llama"); u64("llama.context_length", 4096) }))
        assertNull(info.name)
        assertNull(info.chatTemplate)
        assertEquals(-1, info.fileType)
        assertEquals(4096L, info.contextLength)
        assertNull(ChatFormat.forTemplate(info.architecture, info.chatTemplate))
    }

    @Test
    fun `refuses what is not a GGUF model`() {
        val e = assertThrows(GgufException::class.java) { Gguf.read(ByteArrayInputStream("PK\u0003\u0004 a zip file".toByteArray())) }
        assertEquals(ModelProblem.NotGguf, e.problem)
        assertThrows(GgufException::class.java) { Gguf.read(ByteArrayInputStream(ByteArray(0))) }
    }

    @Test
    fun `refuses a cut-off or damaged header`() {
        val whole = gguf { str("general.architecture", "llama"); str("tokenizer.chat_template", "[INST]") }
        val e = assertThrows(GgufException::class.java) { Gguf.read(ByteArrayInputStream(whole.copyOf(whole.size - 3))) }
        assertEquals(ModelProblem.Damaged, e.problem)
        // A string length no file has.
        val huge = gguf { raw { le(1L shl 40, 8) } }
        assertThrows(GgufException::class.java) { Gguf.read(ByteArrayInputStream(huge)) }
        // An unknown value type.
        val badType = gguf { raw { key("x"); le(99, 4) } }
        assertThrows(GgufException::class.java) { Gguf.read(ByteArrayInputStream(badType)) }
    }

    @Test
    fun `refuses an old version and a file without an architecture`() {
        val v1 = gguf(version = 1) { str("general.architecture", "llama") }
        assertEquals(ModelProblem.OldGguf(1), assertThrows(GgufException::class.java) { Gguf.read(ByteArrayInputStream(v1)) }.problem)
        val noArch = gguf { str("general.name", "x") }
        assertEquals(ModelProblem.NoArchitecture, assertThrows(GgufException::class.java) { Gguf.read(ByteArrayInputStream(noArch)) }.problem)
    }

    @Test
    fun `the quantisation falls back to the file name`() {
        assertEquals("Q4_0", Gguf.quantisation(2, "whatever.gguf"))
        assertEquals("Q5_K_S", Gguf.quantisation(-1, "Llama-3.2-1B-Instruct-q5_k_s.gguf"))
        assertEquals("IQ4_XS", Gguf.quantisation(-1, "model.IQ4_XS.gguf"))
        assertEquals("Q8_0", Gguf.quantisation(-1, "phi-3-mini-Q8_0.gguf"))
        assertEquals("unknown", Gguf.quantisation(-1, "model.gguf"))
    }

    /** Writes a GGUF header: magic, [version], one tensor, then the keys [build] adds. */
    private fun gguf(version: Int = 3, build: Kv.() -> Unit): ByteArray {
        val kv = Kv().apply(build)
        val out = ByteArrayOutputStream()
        fun le(v: Long, n: Int) = repeat(n) { out.write(((v ushr (8 * it)) and 0xff).toInt()) }
        out.write("GGUF".toByteArray())
        le(version.toLong(), 4)
        le(1, 8)
        le(kv.count.toLong(), 8)
        out.write(kv.out.toByteArray())
        return out.toByteArray()
    }

    private class Kv {
        val out = ByteArrayOutputStream()
        var count = 0

        fun le(v: Long, n: Int) = repeat(n) { out.write(((v ushr (8 * it)) and 0xff).toInt()) }
        private fun string(s: String) {
            val b = s.toByteArray()
            le(b.size.toLong(), 8)
            out.write(b)
        }

        fun key(k: String) {
            count++
            string(k)
        }

        fun raw(write: Kv.() -> Unit) {
            count++
            write()
        }

        fun str(k: String, v: String) { key(k); le(8, 4); string(v) }
        fun u32(k: String, v: Int) { key(k); le(4, 4); le(v.toLong(), 4) }
        fun u64(k: String, v: Long) { key(k); le(10, 4); le(v, 8) }
        fun strArray(k: String, v: List<String>) { key(k); le(9, 4); le(8, 4); le(v.size.toLong(), 8); v.forEach { string(it) } }
        fun f32Array(k: String, n: Int) { key(k); le(9, 4); le(6, 4); le(n.toLong(), 8); repeat(n) { le(0, 4) } }
    }
}
