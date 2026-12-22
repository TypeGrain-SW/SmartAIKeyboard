package com.github.dm17ryk.smartaikeyboard.sound

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Writes key sounds as WAV files (16-bit mono PCM), the form the sound player loads. */
object Wav {
    const val HEADER_BYTES = 44
    private const val BYTES_PER_SAMPLE = 2

    /** [samples] in -1..1 (anything beyond is clipped) as a complete WAV file at [rate]. */
    fun encode(samples: FloatArray, rate: Int = SAMPLE_RATE): ByteArray {
        val data = samples.size * BYTES_PER_SAMPLE
        val b = ByteBuffer.allocate(HEADER_BYTES + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1) // PCM, mono
            .putInt(rate).putInt(rate * BYTES_PER_SAMPLE).putShort(BYTES_PER_SAMPLE.toShort()).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        for (s in samples) b.putShort((s.coerceIn(-1f, 1f) * Short.MAX_VALUE).roundToInt().toShort())
        return b.array()
    }

    /**
     * A WAV file as [encode] writes it (16-bit PCM; more channels are mixed down to one), read back as
     * samples in -1..1 and its rate; null for anything else. The user's own sounds (#542) are read back
     * this way to be edited.
     */
    fun decode(bytes: ByteArray): Pcm? {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.size < HEADER_BYTES || !tag(bytes, 0, "RIFF") || !tag(bytes, 8, "WAVE")) return null
        var pos = 12
        var rate = 0
        var channels = 0
        while (pos + 8 <= bytes.size) {
            val size = b.getInt(pos + 4)
            val body = pos + 8
            if (size < 0 || body + size > bytes.size) return null
            when {
                tag(bytes, pos, "fmt ") -> {
                    if (size < 16 || b.getShort(body).toInt() != 1 || b.getShort(body + 14).toInt() != 16) return null
                    channels = b.getShort(body + 2).toInt()
                    rate = b.getInt(body + 4)
                }
                tag(bytes, pos, "data") -> {
                    if (rate <= 0 || channels <= 0) return null
                    val frames = size / (BYTES_PER_SAMPLE * channels)
                    val out = FloatArray(frames) { f ->
                        var sum = 0f
                        for (c in 0 until channels) sum += b.getShort(body + (f * channels + c) * BYTES_PER_SAMPLE)
                        sum / channels / Short.MAX_VALUE
                    }
                    return Pcm(out, rate)
                }
            }
            pos = body + size + (size and 1) // chunks are padded to an even size
        }
        return null
    }

    private fun tag(bytes: ByteArray, at: Int, name: String): Boolean =
        name.indices.all { bytes[at + it] == name[it].code.toByte() }
}

/** Mono sound: [samples] in -1..1 at [rate] samples a second. */
class Pcm(val samples: FloatArray, val rate: Int) {
    val ms: Int get() = if (rate <= 0) 0 else (samples.size * 1000L / rate).toInt()
}
