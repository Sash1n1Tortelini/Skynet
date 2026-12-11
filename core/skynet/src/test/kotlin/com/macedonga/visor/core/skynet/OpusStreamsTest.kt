package com.macedonga.visor.core.skynet

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpusStreamsTest {
    private fun frame(size: Int, seed: Int) = ByteArray(size) { (seed * 31 + it * 7).toByte() }

    @Test
    fun theFirstOfTwoStreamsAsAPlainPacket() {
        // As Gen 1 sends it: 0x48 (SILK wideband 20 ms, one frame), the first frame's length, the frame, then the
        // second stream's packet: 0x48 and its frame.
        val first = frame(42, 1)
        val second = frame(42, 2)
        val record = byteArrayOf(0x48, 42) + first + byteArrayOf(0x48) + second
        assertArrayEquals(byteArrayOf(0x48) + first, OpusStreams.firstOfTwo(record))
    }

    @Test
    fun aLongFirstFrameTakesTwoLengthBytes() {
        // 300 = 252 + 4 * 12: written as 252 + (300 - 252) % 4 = 252, then (300 - 252) / 4 = 12.
        val first = frame(300, 3)
        val record = byteArrayOf(0x48, 252.toByte(), 12) + first + byteArrayOf(0x48, 9, 9)
        assertEquals(301, OpusStreams.firstOfTwo(record)!!.size)
        assertArrayEquals(byteArrayOf(0x48) + first, OpusStreams.firstOfTwo(record))
    }

    @Test
    fun onePlainPacketIsNotTwo() {
        // Its second byte read as a length points past the end, or at a byte that is no packet of the same kind.
        assertNull(OpusStreams.firstOfTwo(byteArrayOf(0x48, 120) + frame(60, 4)))
        val plain = byteArrayOf(0x48, 10) + ByteArray(10) + byteArrayOf(0x70) + ByteArray(20)
        assertNull(OpusStreams.firstOfTwo(plain))
        // Two frames in one packet (code 1) are not the glasses' two streams.
        assertNull(OpusStreams.firstOfTwo(byteArrayOf(0x49, 4, 1, 2, 3, 4, 0x48, 1)))
        assertNull(OpusStreams.firstOfTwo(byteArrayOf(0x48, 0, 0x48)))
    }
}
