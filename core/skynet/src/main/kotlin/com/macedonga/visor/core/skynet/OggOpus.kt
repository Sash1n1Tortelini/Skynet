package com.macedonga.visor.core.skynet

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The glasses' own Opus packets in an Ogg file, as speech-to-text services take it. The phone then decodes nothing:
 * the service hears the microphone exactly as the glasses sent it.
 */
object OggOpus {
    private const val SERIAL = 0x534B594E // "SKYN"
    private const val PACKETS_PER_PAGE = 50

    /** One Ogg Opus file of [packets], mono, recorded at [inputRate]. Null when there are none. */
    fun mux(packets: List<ByteArray>, inputRate: Int = 16_000): ByteArray? {
        val audio = packets.filter { it.isNotEmpty() }
        if (audio.isEmpty()) return null
        val out = ByteArrayOutputStream()
        var sequence = 0
        val head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusHead".toByteArray()).put(1).put(1).putShort(0).putInt(inputRate).putShort(0).put(0).array()
        out.write(page(listOf(head), granule = 0, sequence = sequence++, flags = 0x02))
        val vendor = "Skynet".toByteArray()
        val tags = ByteBuffer.allocate(8 + 4 + vendor.size + 4).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusTags".toByteArray()).putInt(vendor.size).put(vendor).putInt(0).array()
        out.write(page(listOf(tags), granule = 0, sequence = sequence++, flags = 0))
        // Pages of up to 50 packets, each page within Ogg's 255 segments.
        val pages = ArrayList<List<ByteArray>>()
        var current = ArrayList<ByteArray>()
        var segments = 0
        for (p in audio) {
            val needs = p.size / 255 + 1
            if (current.isNotEmpty() && (current.size == PACKETS_PER_PAGE || segments + needs > 255)) {
                pages += current
                current = ArrayList()
                segments = 0
            }
            current += p
            segments += needs
        }
        pages += current
        var granule = 0L
        pages.forEachIndexed { i, packets ->
            granule += packets.sumOf { samples48k(it).toLong() }
            out.write(page(packets, granule, sequence++, flags = if (i == pages.lastIndex) 0x04 else 0))
        }
        return out.toByteArray()
    }

    /** How many 48 kHz samples one Opus packet holds, from its table-of-contents byte (RFC 6716, 3.1). */
    fun samples48k(packet: ByteArray): Int {
        if (packet.isEmpty()) return 0
        val toc = packet[0].toInt() and 0xFF
        val config = toc shr 3
        val frame = when {
            config < 12 -> intArrayOf(480, 960, 1920, 2880)[config and 3]
            config < 16 -> intArrayOf(480, 960)[config and 1]
            else -> intArrayOf(120, 240, 480, 960)[config and 3]
        }
        val frames = when (toc and 3) {
            0 -> 1
            1, 2 -> 2
            else -> if (packet.size > 1) packet[1].toInt() and 0x3F else 1
        }
        return frame * frames
    }

    /** What a packet's table-of-contents byte says, such as "SILK wideband 20 ms mono", for the event log. */
    fun describe(toc: Int): String {
        val config = (toc and 0xFF) shr 3
        val mode = when {
            config < 12 -> "SILK"
            config < 16 -> "hybrid"
            else -> "CELT"
        }
        val band = when {
            config < 4 -> "narrowband"
            config < 8 -> "mediumband"
            config < 12 -> "wideband"
            config < 14 -> "super-wideband"
            config < 16 -> "fullband"
            config < 20 -> "narrowband"
            config < 24 -> "wideband"
            config < 28 -> "super-wideband"
            else -> "fullband"
        }
        val ms = samples48k(byteArrayOf((toc and 0xFC).toByte())) / 48.0
        val frame = if (ms % 1.0 == 0.0) "${ms.toInt()} ms" else "$ms ms"
        return "$mode $band $frame ${if (toc and 4 != 0) "stereo" else "mono"}"
    }

    private fun page(packets: List<ByteArray>, granule: Long, sequence: Int, flags: Int): ByteArray {
        val lacing = ArrayList<Int>()
        for (p in packets) {
            var left = p.size
            while (left >= 255) {
                lacing += 255
                left -= 255
            }
            lacing += left
        }
        require(lacing.size <= 255) { "too many segments for one page" }
        val body = packets.sumOf { it.size }
        val b = ByteBuffer.allocate(27 + lacing.size + body).order(ByteOrder.LITTLE_ENDIAN)
        b.put("OggS".toByteArray()).put(0).put(flags.toByte()).putLong(granule).putInt(SERIAL).putInt(sequence).putInt(0)
        b.put(lacing.size.toByte())
        for (l in lacing) b.put(l.toByte())
        for (p in packets) b.put(p)
        val bytes = b.array()
        val crc = crc(bytes)
        ByteBuffer.wrap(bytes, 22, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(crc)
        return bytes
    }

    private val TABLE = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) { r = if (r and 0x80000000.toInt() != 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
        r
    }

    /** Ogg's page checksum: CRC-32 with polynomial 0x04C11DB7, no reflection, starting from 0. */
    internal fun crc(bytes: ByteArray): Int {
        var c = 0
        for (x in bytes) c = (c shl 8) xor TABLE[((c ushr 24) xor (x.toInt() and 0xFF)) and 0xFF]
        return c
    }
}
