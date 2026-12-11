package com.macedonga.visor.core.skynet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class MicFramesTest {
    // SILK wideband 20 ms packets (TOC 0x48) of sizes like the glasses send, 70 to 95 bytes.
    private val packets = List(200) { i -> ByteArray(70 + (i * 7) % 26) { if (it == 0) 0x48 else (i + it).toByte() } }

    private fun stream(packets: List<ByteArray>): ByteArray {
        val b = ByteBuffer.allocate(packets.sumOf { 4 + it.size })
        for (p in packets) b.putInt(p.size).put(p)
        return b.array()
    }

    private fun MicFrames.feedAll(bytes: ByteArray, chunk: Int): List<ByteArray> =
        bytes.toList().chunked(chunk).flatMap { feed(it.toByteArray()) }

    @Test
    fun recordsCutAtEveryChunkComeOutWhole() {
        // Gen 1 cuts the stream every 1,024 bytes, mostly in the middle of a record.
        for (size in listOf(1_024, 100, 7, 3)) {
            val frames = MicFrames()
            val out = frames.feedAll(stream(packets), size)
            assertEquals("chunks of $size", packets.size, out.size)
            assertTrue(out.zip(packets).all { (a, b) -> a.contentEquals(b) })
            assertEquals(0, frames.resyncs)
        }
    }

    @Test
    fun findsTheNextRecordAfterJunk() {
        val bytes = stream(packets.take(50)) + byteArrayOf(0x7F, 0x12, 0x55, 0x01, 0x02) + stream(packets.drop(50))
        val frames = MicFrames()
        val out = frames.feedAll(bytes, 1_024)
        assertEquals(packets.size, out.size)
        assertTrue(out.zip(packets).all { (a, b) -> a.contentEquals(b) })
        assertEquals(1, frames.resyncs)
        assertEquals(5, frames.skipped)
    }

    @Test
    fun tellsAStreamThatStartsWithARecord() {
        val frames = MicFrames()
        assertTrue(frames.startsWithRecord(stream(packets).copyOf(1_024)))
        // The timed records of follow-ups and Live AI start with a little-endian length.
        val timed = ByteBuffer.allocate(32).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(28).putInt(1234).array()
        assertFalse(frames.startsWithRecord(timed))
        assertFalse(frames.startsWithRecord(byteArrayOf(0, 0, 0)))
    }

    @Test
    fun aRecordThatNeverEndsIsDropped() {
        val frames = MicFrames()
        // A length of 1,400 with only part of its packet, then a fresh stream.
        val head = ByteBuffer.allocate(4).putInt(1_400).array() + ByteArray(1_000) { 0x48 }
        frames.feed(head)
        val out = frames.feedAll(ByteArray(600) { 1 } + stream(packets.take(10)), 1_024)
        assertTrue(out.size >= 9)
        assertTrue(out.takeLast(9).zip(packets.subList(1, 10)).all { (a, b) -> a.contentEquals(b) })
    }
}
