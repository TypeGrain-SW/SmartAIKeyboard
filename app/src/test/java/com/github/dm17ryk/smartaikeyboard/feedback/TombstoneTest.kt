package com.github.dm17ryk.smartaikeyboard.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class TombstoneTest {

    /** Writes protobuf fields, the way the system writes a tombstone. */
    private class Proto {
        private val out = ByteArrayOutputStream()

        private fun varint(value: Long) {
            var v = value
            while (v and 0x7fL.inv() != 0L) {
                out.write(((v and 0x7f) or 0x80).toInt())
                v = v ushr 7
            }
            out.write(v.toInt())
        }

        fun number(field: Int, value: Long) = apply { varint((field shl 3).toLong()); varint(value) }
        fun bytes(field: Int, value: ByteArray) = apply { varint((field shl 3 or 2).toLong()); varint(value.size.toLong()); out.write(value) }
        fun text(field: Int, value: String) = bytes(field, value.toByteArray())
        fun message(field: Int, value: Proto) = bytes(field, value.build())
        fun fixed64(field: Int) = apply { varint((field shl 3 or 1).toLong()); out.write(ByteArray(8)) }
        fun build(): ByteArray = out.toByteArray()
    }

    private fun frame(relPc: Long, function: String, offset: Long, file: String) = Proto()
        .number(1, relPc).number(2, relPc + 0x7000_0000L).number(3, 0x7fff_0000L)
        .text(4, function).number(5, offset).text(6, file).text(8, "a1b2c3")

    private fun thread(id: Int, name: String, vararg frames: Proto) = Proto().apply {
        number(1, id.toLong())
        text(2, name)
        frames.forEach { message(4, it) }
    }

    private fun threadEntry(id: Int, thread: Proto) = Proto().number(1, id.toLong()).message(2, thread)

    private val lib = "/data/app/~~x==/com.typegrain.keyboard-y==/lib/arm64/libllama.so"

    private fun tombstone(): ByteArray = Proto()
        .number(1, 1) // arch
        .text(2, "google/x/y:16/AB/1:user/release-keys")
        .number(5, 4321) // pid
        .number(6, 4330) // tid of the crashing thread
        .text(9, "com.typegrain.keyboard:llm") // command line: left out
        .message(10, Proto().number(1, 11).text(2, "SIGSEGV").number(3, 1).text(4, "SEGV_MAPERR").number(8, 1).number(9, 0x10))
        .text(14, "abort: typed words would be here") // abort message: left out
        .message(16, threadEntry(4321, thread(4321, "main", frame(0x1000, "main_loop", 8, "/system/lib64/libc.so"))))
        .message(16, threadEntry(4330, thread(4330, "llm-worker", frame(0x4e1a4, "llama_decode", 36, lib), frame(0x2000, "", 0, lib))))
        .message(18, Proto().text(1, "main").text(2, "log line with private text")) // log buffers: left out
        .build()

    @Test
    fun `the crashing thread's frames are read, as debuggerd prints them`() {
        assertEquals(
            "signal SIGSEGV (SEGV_MAPERR), fault address 0x10\n" +
                "crashing thread\n" +
                "    #00 pc 000000000004e1a4  $lib (llama_decode+36)\n" +
                "    #01 pc 0000000000002000  $lib",
            Tombstone.trace(tombstone()),
        )
    }

    @Test
    fun `a null-pointer crash shows fault address 0x0, though the zero address field is left out`() {
        val signal = Proto().number(1, 11).text(2, "SIGSEGV").number(3, 1).text(4, "SEGV_MAPERR").number(8, 1)
        val bytes = Proto().number(6, 7).message(10, signal)
            .message(16, threadEntry(7, thread(7, "t", frame(0x10, "f", 0, "/lib.so")))).build()
        assertTrue(Tombstone.trace(bytes).startsWith("signal SIGSEGV (SEGV_MAPERR), fault address 0x0\n"))
    }

    @Test
    fun `a signal without a fault address shows none`() {
        val signal = Proto().number(1, 6).text(2, "SIGABRT")
        val bytes = Proto().number(6, 7).message(10, signal)
            .message(16, threadEntry(7, thread(7, "t", frame(0x10, "f", 0, "/lib.so")))).build()
        assertTrue(Tombstone.trace(bytes).startsWith("signal SIGABRT\n"))
    }

    @Test
    fun `nothing but code and addresses is kept`() {
        val trace = Tombstone.trace(tombstone())
        assertFalse(trace.contains("typed words"))
        assertFalse(trace.contains("private text"))
        assertFalse(trace.contains("llm-worker"))
        assertFalse(trace.contains("release-keys"))
        assertFalse(trace.contains("main_loop")) // another thread
    }

    @Test
    fun `fixed-size fields are skipped`() {
        val bytes = Proto().fixed64(30).number(6, 7).message(16, threadEntry(7, thread(7, "t", frame(0x10, "f", 0, "/lib.so")))).build()
        assertEquals("crashing thread\n    #00 pc 0000000000000010  /lib.so (f)", Tombstone.trace(bytes))
    }

    @Test
    fun `a tombstone cut short is read as far as it goes`() {
        val whole = tombstone()
        val cut = whole.copyOf(whole.size - 20) // the log buffers, written last, are cut
        assertTrue(Tombstone.trace(cut).contains("#00 pc 000000000004e1a4"))
    }

    @Test
    fun `bytes that are not a tombstone give no trace`() {
        assertEquals("", Tombstone.trace(ByteArray(0)))
        assertEquals("", Tombstone.trace("----- pid 1 at 2026 -----\n\"main\" prio=5".toByteArray()))
        assertEquals("", Tombstone.trace(byteArrayOf(0x0b, 0x01))) // wire type 3 (groups) is not read
    }

    @Test
    fun `very deep stacks keep the top frames and count the rest`() {
        val frames = Array(Tombstone.MAX_FRAMES + 5) { frame(it.toLong(), "f$it", 0, "/lib.so") }
        val bytes = Proto().number(6, 1).message(16, threadEntry(1, thread(1, "t", *frames))).build()
        val trace = Tombstone.trace(bytes)
        assertEquals(Tombstone.MAX_FRAMES, trace.lines().count { it.trimStart().startsWith("#") })
        assertTrue(trace.endsWith("    ... 5 more"))
        assertTrue(trace.length <= Tombstone.MAX_CHARS + "\n... (cut)".length)
    }

    @Test
    fun `the native trace puts the frames under the signal`() {
        assertEquals(
            "Native crash in the llm process, signal 11 (SIGSEGV)\ncrashing thread\n    #00 pc 0000000000000010  /lib.so",
            CrashReport.nativeTrace(11, "llm", "crashing thread\n    #00 pc 0000000000000010  /lib.so"),
        )
    }
}
