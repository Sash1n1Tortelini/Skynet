package com.macedonga.visor.core.skynet

/**
 * Skynet: a photo first; another when it is not clear enough; a short clip, a few photos in a row, only when one photo
 * cannot show what the wearer asks about. The glasses cannot send video to the phone quickly, so a clip is photos.
 */
object Looks {

    /** Photos one question may take: the first and two more. */
    const val MAX_LOOKS = 3

    /** Photos in a clip, taken one after another as fast as the glasses allow. */
    const val CLIP_FRAMES = 3

    /** How long a question may take from when it was asked, once it looks again or takes a clip. */
    const val SLOW_BUDGET_MS = 45_000L

    /** Pixels between a clip's frames. */
    const val GAP = 8

    private const val EPSILON = 1e-6

    /** Where a frame goes in a clip's picture. */
    data class Frame(val x: Int, val width: Int)

    /** A clip's picture: its size and where each frame goes. */
    data class Strip(val width: Int, val height: Int, val frames: List<Frame>)

    /**
     * Frames of [sizes] (width to height) side by side at one height, left to right in the order taken, with [GAP]
     * between them, the whole picture at most [maxSide] on its long side.
     */
    fun strip(sizes: List<Pair<Int, Int>>, maxSide: Int): Strip {
        require(sizes.isNotEmpty() && sizes.all { it.first > 0 && it.second > 0 }) { "no frames" }
        val tall = sizes.minOf { it.second }
        val widths = sizes.map { (w, h) -> w.toDouble() * tall / h }
        val gaps = GAP * (sizes.size - 1)
        val scale = minOf(1.0, (maxSide - gaps) / widths.sum(), maxSide.toDouble() / tall)
        // A hair more before cutting to whole pixels, so 1567.9999 is 1568.
        val height = (tall * scale + EPSILON).toInt().coerceAtLeast(1)
        var x = 0
        val frames = widths.map { w ->
            val fw = (w * scale + EPSILON).toInt().coerceAtLeast(1)
            Frame(x, fw).also { x += fw + GAP }
        }
        return Strip(x - GAP, height, frames)
    }
}
