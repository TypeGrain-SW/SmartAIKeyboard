package com.github.dm17ryk.smartaikeyboard.llm

import java.io.EOFException
import java.io.InputStream

/**
 * What a GGUF file's header says about the model (#327): read from its key-value block only, which
 * comes before the weights, so a multi-gigabyte file is checked in a fraction of a second and before
 * it is copied. Format: github.com/ggml-org/ggml/blob/master/docs/gguf.md (little endian).
 */
data class GgufInfo(
    val version: Int,
    val tensorCount: Long,
    /** `general.architecture`: llama, qwen2, gemma3, phi3... */
    val architecture: String,
    /** `general.name`, when the file has one. */
    val name: String?,
    /** `general.file_type` as a llama.cpp file type (2 is Q4_0...), or -1 when the file does not say. */
    val fileType: Int,
    /** `<architecture>.context_length`: the longest context it was trained for; 0 when unknown. */
    val contextLength: Long,
    /** `tokenizer.chat_template`: the Jinja template that writes a conversation for it. */
    val chatTemplate: String?,
)

object Gguf {
    /** "GGUF" read as a little-endian uint32. */
    private const val MAGIC = 0x46554747

    /** Strings longer than this are not names or templates: the file is damaged. */
    private const val MAX_STRING = 16L shl 20
    /** Far more keys and array items than any real model has (a vocabulary is about 260,000 tokens). */
    private const val MAX_KEYS = 1L shl 20
    private const val MAX_ITEMS = 1L shl 26

    private const val T_UINT8 = 0
    private const val T_INT8 = 1
    private const val T_UINT16 = 2
    private const val T_INT16 = 3
    private const val T_UINT32 = 4
    private const val T_INT32 = 5
    private const val T_FLOAT32 = 6
    private const val T_BOOL = 7
    private const val T_STRING = 8
    private const val T_ARRAY = 9
    private const val T_UINT64 = 10
    private const val T_INT64 = 11
    private const val T_FLOAT64 = 12

    /**
     * Reads the header from [input] (left after the key-value block; not closed). Throws
     * [GgufException] with its [ModelProblem] when it is not a GGUF file, an old or damaged one.
     */
    fun read(input: InputStream): GgufInfo {
        val r = Reader(input)
        try {
            if (r.u32() != MAGIC) throw GgufException(ModelProblem.NotGguf)
            val version = r.u32()
            // Version 1 counted with 32 bits and is long gone; llama.cpp reads 2 and 3.
            if (version !in 2..3) throw GgufException(ModelProblem.OldGguf(version))
            val tensors = r.u64()
            val keys = r.u64()
            if (tensors !in 1..MAX_KEYS || keys !in 0..MAX_KEYS) throw GgufException(ModelProblem.Damaged)
            val values = HashMap<String, Any>()
            repeat(keys.toInt()) {
                val key = r.string()
                val type = r.u32()
                val value = r.value(type, keep = key in WANTED || key.endsWith(".context_length"))
                if (value != null) values[key] = value
            }
            val arch = values["general.architecture"] as? String
            if (arch.isNullOrBlank()) throw GgufException(ModelProblem.NoArchitecture)
            return GgufInfo(
                version = version,
                tensorCount = tensors,
                architecture = arch,
                name = (values["general.name"] as? String)?.takeIf { it.isNotBlank() },
                fileType = (values["general.file_type"] as? Long)?.toInt() ?: -1,
                contextLength = values["$arch.context_length"] as? Long ?: 0L,
                chatTemplate = values["tokenizer.chat_template"] as? String,
            )
        } catch (e: EOFException) {
            throw GgufException(ModelProblem.Damaged)
        }
    }

    private val WANTED = setOf("general.architecture", "general.name", "general.file_type", "tokenizer.chat_template")

    /**
     * The quantisation's name: from the header's file type, else from the file name (most GGUF files
     * name it, "…-Q4_K_M.gguf"), else [UNKNOWN_QUANT].
     */
    fun quantisation(fileType: Int, fileName: String): String =
        FILE_TYPES[fileType] ?: quantInName(fileName) ?: UNKNOWN_QUANT

    /** The quantisation of a file that names none. */
    const val UNKNOWN_QUANT = "unknown"

    /** The quantisation a file's name gives ("…-Q4_K_M.gguf" is "Q4_K_M"), or null when it names none. */
    fun quantInName(fileName: String): String? = QUANT_IN_NAME.find(fileName)?.value?.uppercase()

    /** llama.cpp's llama_ftype numbers (include/llama.h). */
    private val FILE_TYPES = mapOf(
        0 to "F32", 1 to "F16", 2 to "Q4_0", 3 to "Q4_1", 7 to "Q8_0", 8 to "Q5_0", 9 to "Q5_1",
        10 to "Q2_K", 11 to "Q3_K_S", 12 to "Q3_K_M", 13 to "Q3_K_L", 14 to "Q4_K_S", 15 to "Q4_K_M",
        16 to "Q5_K_S", 17 to "Q5_K_M", 18 to "Q6_K", 19 to "IQ2_XXS", 20 to "IQ2_XS", 21 to "Q2_K_S",
        22 to "IQ3_XS", 23 to "IQ3_XXS", 24 to "IQ1_S", 25 to "IQ4_NL", 26 to "IQ3_S", 27 to "IQ3_M",
        28 to "IQ2_S", 29 to "IQ2_M", 30 to "IQ4_XS", 31 to "IQ1_M", 32 to "BF16", 36 to "TQ1_0",
        37 to "TQ2_0", 38 to "MXFP4",
    )

    private val QUANT_IN_NAME = Regex("(?i)(?<![A-Z0-9])(IQ\\d_[A-Z]+|Q\\d_K_[SML]|Q\\d_K|Q\\d_\\d|BF16|F16|F32|MXFP4)(?![A-Z0-9])")

    private class Reader(private val input: InputStream) {
        private val buf = ByteArray(8)

        private fun fill(n: Int) {
            var off = 0
            while (off < n) {
                val got = input.read(buf, off, n - off)
                if (got < 0) throw EOFException()
                off += got
            }
        }

        private fun le(n: Int): Long {
            fill(n)
            var v = 0L
            for (i in n - 1 downTo 0) v = (v shl 8) or (buf[i].toLong() and 0xff)
            return v
        }

        fun u32(): Int = le(4).toInt()

        /** A uint64 count or size; one with the top bit set is damage, not a real size. */
        fun u64(): Long = le(8).also { if (it < 0) throw GgufException(ModelProblem.Damaged) }

        fun skip(n: Long) {
            var left = n
            while (left > 0) {
                val skipped = input.skip(left)
                if (skipped <= 0) {
                    if (input.read() < 0) throw EOFException()
                    left--
                } else {
                    left -= skipped
                }
            }
        }

        fun string(): String {
            val n = u64()
            if (n > MAX_STRING) throw GgufException(ModelProblem.Damaged)
            val bytes = ByteArray(n.toInt())
            var off = 0
            while (off < bytes.size) {
                val got = input.read(bytes, off, bytes.size - off)
                if (got < 0) throw EOFException()
                off += got
            }
            return String(bytes, Charsets.UTF_8)
        }

        private fun skipString() {
            val n = u64()
            if (n > MAX_STRING) throw GgufException(ModelProblem.Damaged)
            skip(n)
        }

        /** One value of [type]: kept (strings and whole numbers) when [keep], else skipped (null). */
        fun value(type: Int, keep: Boolean): Any? = when (type) {
            T_UINT8, T_INT8, T_BOOL -> le(1).takeIf { keep }
            T_UINT16, T_INT16 -> le(2).takeIf { keep }
            T_UINT32 -> le(4).takeIf { keep }
            T_INT32 -> le(4).toInt().toLong().takeIf { keep }
            T_UINT64, T_INT64 -> le(8).takeIf { keep }
            T_FLOAT32 -> { skip(4); null }
            T_FLOAT64 -> { skip(8); null }
            T_STRING -> if (keep) string() else { skipString(); null }
            T_ARRAY -> { skipArray(); null }
            else -> throw GgufException(ModelProblem.Damaged)
        }

        private fun skipArray() {
            val type = u32()
            val count = u64()
            if (count > MAX_ITEMS) throw GgufException(ModelProblem.Damaged)
            when (type) {
                T_STRING -> repeat(count.toInt()) { skipString() }
                T_ARRAY -> repeat(count.toInt()) { skipArray() }
                else -> skip(count * (SIZES[type] ?: throw GgufException(ModelProblem.Damaged)))
            }
        }

        private companion object {
            val SIZES = mapOf(
                T_UINT8 to 1L, T_INT8 to 1L, T_BOOL to 1L, T_UINT16 to 2L, T_INT16 to 2L, T_UINT32 to 4L,
                T_INT32 to 4L, T_FLOAT32 to 4L, T_UINT64 to 8L, T_INT64 to 8L, T_FLOAT64 to 8L,
            )
        }
    }
}
