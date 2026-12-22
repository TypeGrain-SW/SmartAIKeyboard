package com.github.dm17ryk.smartaikeyboard.sound

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer

/** The length of an Opus packet from its first bytes (#702; RFC 6716, 3.1 and 3.2), at 48 kHz. */
class OpusPacketTest {

    private fun samples(config: Int, code: Int, second: Int = 0): Int {
        val bytes = byteArrayOf(((config shl 3) or code).toByte(), second.toByte(), 0)
        return OpusPacket.samples(ByteBuffer.wrap(bytes), bytes.size)
    }

    @Test
    fun `one frame is as long as its kind says`() {
        assertEquals(listOf(480, 960, 1920, 2880), (0..3).map { samples(it, 0) })
        assertEquals(listOf(480, 960, 1920, 2880), (8..11).map { samples(it, 0) })
        assertEquals(listOf(480, 960, 480, 960), (12..15).map { samples(it, 0) })
        assertEquals(listOf(120, 240, 480, 960), (28..31).map { samples(it, 0) })
    }

    @Test
    fun `a packet may hold two frames, or as many as its second byte says`() {
        assertEquals(1920, samples(31, 1))
        assertEquals(1920, samples(31, 2))
        assertEquals(3 * 960, samples(31, 3, second = 0xC0 or 3))
        assertEquals("nothing in an empty packet", 0, OpusPacket.samples(ByteBuffer.allocate(1), 0))
        assertEquals("cut off before the count", 0, OpusPacket.samples(ByteBuffer.wrap(byteArrayOf(0xFF.toByte())), 1))
    }
}
