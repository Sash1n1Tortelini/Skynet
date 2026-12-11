package com.macedonga.visor.core.skynet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OggOpusTest {
    private class Page(val flags: Int, val granule: Long, val sequence: Int, val packets: List<ByteArray>)

    /** Reads the pages back, checking each one's checksum the way a player does. */
    private fun pages(file: ByteArray): List<Page> {
        val pages = ArrayList<Page>()
        var at = 0
        while (at < file.size) {
            assertEquals("OggS", String(file, at, 4))
            val b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
            val flags = file[at + 5].toInt()
            val granule = b.getLong(at + 6)
            val sequence = b.getInt(at + 18)
            val crc = b.getInt(at + 22)
            val segments = file[at + 26].toInt() and 0xFF
            val lacing = (0 until segments).map { file[at + 27 + it].toInt() and 0xFF }
            val size = 27 + segments + lacing.sum()
            val copy = file.copyOfRange(at, at + size).also { for (i in 22..25) it[i] = 0 }
            assertEquals("page $sequence checksum", OggOpus.crc(copy), crc)
            val packets = ArrayList<ByteArray>()
            var body = at + 27 + segments
            var current = 0
            for (l in lacing) {
                current += l
                if (l < 255) {
                    packets += file.copyOfRange(body, body + current)
                    body += current
                    current = 0
                }
            }
            pages += Page(flags, granule, sequence, packets)
            at += size
        }
        return pages
    }

    // A SILK wideband 20 ms mono packet starts with TOC 0x48 (config 9, code 0).
    private fun silk20(size: Int, fill: Int) = ByteArray(size) { if (it == 0) 0x48 else fill.toByte() }

    @Test
    fun crcMatchesOggsReference() {
        // Ogg's CRC-32 (polynomial 0x04C11DB7, from 0, nothing inverted): "123456789" gives 0x89A1897F.
        assertEquals(0x89A1897F.toInt(), OggOpus.crc("123456789".toByteArray()))
    }

    @Test
    fun headersThenAudioWithTheRightTime() {
        val packets = List(120) { silk20(40 + it % 7, it) }
        val pages = pages(OggOpus.mux(packets)!!)
        assertEquals("OpusHead", String(pages[0].packets.single(), 0, 8))
        assertEquals(0x02, pages[0].flags)
        val head = ByteBuffer.wrap(pages[0].packets.single()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1, head.get(9).toInt())
        assertEquals(16_000, head.getInt(12))
        assertEquals("OpusTags", String(pages[1].packets.single(), 0, 8))
        val audio = pages.drop(2)
        assertEquals(packets.size, audio.sumOf { it.packets.size })
        assertTrue(audio.flatMap { it.packets }.zip(packets).all { (a, b) -> a.contentEquals(b) })
        // 120 packets of 20 ms: 2.4 s, 115,200 samples at 48 kHz.
        assertEquals(115_200L, audio.last().granule)
        assertEquals(0x04, audio.last().flags)
        assertEquals((0 until pages.size).toList(), pages.map { it.sequence })
    }

    @Test
    fun packetsLongerThanASegment() {
        val big = silk20(600, 7)
        val pages = pages(OggOpus.mux(listOf(big, silk20(255, 3), silk20(10, 1)))!!)
        val audio = pages.drop(2).flatMap { it.packets }
        assertEquals(listOf(600, 255, 10), audio.map { it.size })
        assertTrue(audio[0].contentEquals(big))
    }

    @Test
    fun bigPacketsSpreadOverPages() {
        // 40 packets of 2,000 bytes need 8 segments each: 320 would not fit in one page of 255.
        val packets = List(40) { silk20(2_000, it) }
        val pages = pages(OggOpus.mux(packets)!!)
        assertTrue(pages.size > 3)
        assertEquals(packets.size, pages.drop(2).sumOf { it.packets.size })
        assertEquals(40L * 960, pages.last().granule)
    }

    @Test
    fun nothingToSend() {
        assertNull(OggOpus.mux(emptyList()))
        assertNull(OggOpus.mux(listOf(ByteArray(0))))
    }

    @Test
    fun packetLengths() {
        assertEquals(960, OggOpus.samples48k(byteArrayOf(0x48)))
        // Code 1: two frames.
        assertEquals(1920, OggOpus.samples48k(byteArrayOf(0x49, 0)))
        // Code 3 with three frames of CELT 2.5 ms.
        assertEquals(360, OggOpus.samples48k(byteArrayOf((16 shl 3 or 3).toByte(), 3)))
        assertEquals(0, OggOpus.samples48k(ByteArray(0)))
    }

    @Test
    fun describesTheCodec() {
        assertEquals("SILK wideband 20 ms mono", OggOpus.describe(0x48))
        assertEquals("CELT fullband 20 ms stereo", OggOpus.describe(31 shl 3 or 4))
        assertEquals("hybrid super-wideband 10 ms mono", OggOpus.describe(12 shl 3))
        assertEquals("CELT narrowband 2.5 ms mono", OggOpus.describe(16 shl 3))
    }

    @Test
    fun loudnessForTheLog() {
        assertEquals("no samples", Speech.level(ShortArray(0)))
        val quiet = ShortArray(1600) { if (it % 2 == 0) 1000 else -1000 }
        assertEquals("peak 1000 of 32768, 0.0% at full scale, loudness -30 dBFS", Speech.level(quiet))
        val clipped = ShortArray(100) { if (it < 10) Short.MIN_VALUE else 0 }
        assertTrue(Speech.level(clipped), Speech.level(clipped).startsWith("peak 32768 of 32768, 10.0% at full scale"))
    }
}
