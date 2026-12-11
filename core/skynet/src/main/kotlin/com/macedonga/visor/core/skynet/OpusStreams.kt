package com.macedonga.visor.core.skynet

/**
 * Ray-Ban Meta Gen 1 puts two Opus streams in each microphone packet, as Opus multistream does (RFC 7845 5.1.1;
 * RFC 6716 appendix B): the first self-delimited, its length after its table-of-contents byte, the second plain after
 * it. Decoded as one packet, the two make loud noise; each alone is clean speech. Skynet hears the first.
 */
object OpusStreams {
    /** How many packets must all hold two streams before a stream is read as two. */
    const val PROBE = 3

    /**
     * The first stream of [packet] as a plain Opus packet, when [packet] is a self-delimited single frame (code 0)
     * followed by a second packet of the same kind; null when it is not two streams.
     */
    fun firstOfTwo(packet: ByteArray): ByteArray? {
        if (packet.size < 4) return null
        val toc = packet[0].toInt() and 0xFF
        if ((toc and 3) != 0) return null
        val b1 = packet[1].toInt() and 0xFF
        val (length, head) = when {
            b1 < 252 -> b1 to 2
            packet.size > 2 -> (b1 + 4 * (packet[2].toInt() and 0xFF)) to 3
            else -> return null
        }
        val second = head + length
        // The second stream needs its own table of contents and at least a byte, and is coded the same way.
        if (length == 0 || second + 2 > packet.size) return null
        if ((packet[second].toInt() and 0xF8) != (toc and 0xF8)) return null
        return ByteArray(1 + length).also {
            it[0] = toc.toByte()
            packet.copyInto(it, 1, head, second)
        }
    }
}
