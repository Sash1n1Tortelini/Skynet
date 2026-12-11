package com.macedonga.visor.core.skynet

/**
 * The glasses' length-first microphone stream put back together: records of `[u32 BE length][Opus packet]`, which
 * the link cuts into chunks of its own size (1,024 bytes from Ray-Ban Meta Gen 1) wherever a chunk ends, often in
 * the middle of a record. Each chunk is read after what the one before left over, so every packet comes out whole.
 * After bytes that are no record, it finds the next one: a length that fits, before a packet of the same kind.
 */
class MicFrames(private val maxPacket: Int = MAX_PACKET) {
    private var pending = ByteArray(0)
    private var lastToc = -1

    /** Records found again after bytes that were no record. */
    var resyncs = 0
        private set

    /** Bytes skipped for that. */
    var skipped = 0
        private set

    /** Whether [chunk], the first of a stream, starts with a length-first record. */
    fun startsWithRecord(chunk: ByteArray): Boolean =
        chunk.size >= 5 && lengthAt(chunk, 0).let { it in 1..maxPacket && it <= chunk.size - 4 }

    /** One chunk as it came; the packets it completes, in order. */
    fun feed(chunk: ByteArray): List<ByteArray> {
        val buf = if (pending.isEmpty()) chunk else pending + chunk
        val out = ArrayList<ByteArray>()
        var at = 0
        while (buf.size - at >= 4) {
            val n = lengthAt(buf, at)
            if (n !in 1..maxPacket) {
                val next = nextRecord(buf, at + 1)
                if (next < 0) {
                    // Nothing that looks like a record yet: keep the last bytes, where a length may begin.
                    val keep = maxOf(at, buf.size - 4)
                    skipped += keep - at
                    at = keep
                    break
                }
                resyncs++
                skipped += next - at
                at = next
                continue
            }
            if (buf.size - at < 4 + n) break
            val packet = buf.copyOfRange(at + 4, at + 4 + n)
            lastToc = packet[0].toInt() and 0xFC
            out += packet
            at += 4 + n
        }
        pending = buf.copyOfRange(at, buf.size)
        // A record that never completes is not waited for forever.
        if (pending.size > 4 + maxPacket) {
            skipped += pending.size
            pending = ByteArray(0)
        }
        return out
    }

    private fun nextRecord(buf: ByteArray, from: Int): Int {
        for (p in from..buf.size - 5) {
            val n = lengthAt(buf, p)
            if (n !in 1..maxPacket) continue
            if (lastToc < 0 || (buf[p + 4].toInt() and 0xFC) == lastToc) return p
        }
        return -1
    }

    private fun lengthAt(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or
            ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)

    companion object {
        /** No Opus packet is longer: 1,275 bytes a frame, and the glasses send one 20 ms frame a packet. */
        const val MAX_PACKET = 1_500
    }
}
