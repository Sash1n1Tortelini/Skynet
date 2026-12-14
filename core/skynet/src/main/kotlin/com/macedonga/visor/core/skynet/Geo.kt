package com.macedonga.visor.core.skynet

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Skynet: where things are relative to the wearer, in metres, degrees and words, Bulgarian or English. */
object Geo {

    data class Point(val lat: Double, val lng: Double)

    /** How close [point] comes to a line: [meters] away, nearest to its segment [segment] (from point [segment]). */
    data class Near(val meters: Double, val segment: Int)

    private const val EARTH_M = 6_371_000.0

    /** Metres between [a] and [b] along the ground. */
    fun distance(a: Point, b: Point): Double {
        val dLat = rad(b.lat - a.lat)
        val dLng = rad(b.lng - a.lng)
        val h = sin(dLat / 2).let { it * it } + cos(rad(a.lat)) * cos(rad(b.lat)) * sin(dLng / 2).let { it * it }
        return 2 * EARTH_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** The compass bearing from [a] to [b], 0 (north) to 360, clockwise. */
    fun bearing(a: Point, b: Point): Double {
        val y = sin(rad(b.lng - a.lng)) * cos(rad(b.lat))
        val x = cos(rad(a.lat)) * sin(rad(b.lat)) - sin(rad(a.lat)) * cos(rad(b.lat)) * cos(rad(b.lng - a.lng))
        return (deg(atan2(y, x)) + 360) % 360
    }

    /** How far [to] is turned from [from], -180 (left) to 180 (right). */
    fun turn(from: Double, to: Double): Double {
        val d = ((to - from) % 360 + 540) % 360 - 180
        return if (d == -180.0) 180.0 else d
    }

    /** [degrees] as one of eight compass points. */
    fun compass(degrees: Double, language: String): String {
        val i = (((degrees % 360 + 360) % 360) / 45).roundToInt() % 8
        return (if (language == "bg") COMPASS_BG else COMPASS_EN)[i]
    }

    /** Where [degrees] lies for someone facing [heading]: ahead, right, behind or left, or between. */
    fun relative(degrees: Double, heading: Double, language: String): String {
        val i = ((turn(heading, degrees) + 360) % 360 / 45).roundToInt() % 8
        return (if (language == "bg") RELATIVE_BG else RELATIVE_EN)[i]
    }

    /** A distance as said: "40 m", "350 m", "1.2 km" (Bulgarian "1,2 км"). */
    fun spoken(meters: Double, language: String): String {
        val bg = language == "bg"
        return when {
            meters < 1_000 -> "${((meters / 10).roundToInt() * 10).coerceAtLeast(10)} ${if (bg) "м" else "m"}"
            else -> {
                val km = (meters / 100).roundToInt() / 10.0
                val text = if (km == km.toInt().toDouble()) km.toInt().toString() else km.toString()
                "${if (bg) text.replace('.', ',') else text} ${if (bg) "км" else "km"}"
            }
        }
    }

    /** Google's encoded polyline as points. */
    fun decode(encoded: String): List<Point> {
        val points = ArrayList<Point>()
        var i = 0
        var lat = 0
        var lng = 0
        while (i < encoded.length) {
            for (k in 0..1) {
                var shift = 0
                var result = 0
                while (true) {
                    if (i >= encoded.length) return points
                    val b = encoded[i++].code - 63
                    result = result or ((b and 0x1f) shl shift)
                    shift += 5
                    if (b < 0x20) break
                }
                val delta = if (result and 1 != 0) (result shr 1).inv() else result shr 1
                if (k == 0) lat += delta else lng += delta
            }
            points += Point(lat / 1e5, lng / 1e5)
        }
        return points
    }

    /** How close [p] comes to [line], and on which of its segments. A single point is its own segment 0. */
    fun nearest(p: Point, line: List<Point>): Near {
        require(line.isNotEmpty()) { "an empty line" }
        if (line.size == 1) return Near(distance(p, line[0]), 0)
        var best = Near(Double.MAX_VALUE, 0)
        for (s in 0 until line.size - 1) {
            val d = toSegment(p, line[s], line[s + 1])
            if (d < best.meters) best = Near(d, s)
        }
        return best
    }

    /** The compass bearing of [line]'s segment [segment]. */
    fun along(line: List<Point>, segment: Int): Double {
        if (line.size < 2) return 0.0
        val s = segment.coerceIn(0, line.size - 2)
        return bearing(line[s], line[s + 1])
    }

    // Metres from p to the segment a-b, flat over a few hundred metres.
    private fun toSegment(p: Point, a: Point, b: Point): Double {
        val k = cos(rad(p.lat))
        val ax = rad(a.lng - p.lng) * k * EARTH_M
        val ay = rad(a.lat - p.lat) * EARTH_M
        val bx = rad(b.lng - p.lng) * k * EARTH_M
        val by = rad(b.lat - p.lat) * EARTH_M
        val dx = bx - ax
        val dy = by - ay
        val len = dx * dx + dy * dy
        val t = if (len == 0.0) 0.0 else (-(ax * dx + ay * dy) / len).coerceIn(0.0, 1.0)
        val x = ax + t * dx
        val y = ay + t * dy
        return sqrt(x * x + y * y)
    }

    /** The bearing walked from [before] to [now], once that is far enough to tell; null otherwise. */
    fun walked(before: Point, now: Point, minMeters: Double = 8.0): Double? =
        if (distance(before, now) >= minMeters) bearing(before, now) else null

    /** Whether [a] and [b] point away from each other by more than [degrees]. */
    fun opposed(a: Double, b: Double, degrees: Double = 120.0): Boolean = abs(turn(a, b)) > degrees

    /**
     * What the model is told about a position taken at [at] when it is not from [now]: the phone's own last one, which
     * the answer must not pass off as where the wearer stands. Empty for one under [CURRENT_MS] old.
     */
    fun aged(at: Long, now: Long): String {
        val minutes = (now - at) / 60_000
        return if (now - at < CURRENT_MS) "" else " The phone could not take a position just now: this is its own last one, " +
            "from $minutes min ago, and the wearer may have moved since. Say so in a few words."
    }

    /** A position this fresh is where the wearer is. */
    const val CURRENT_MS = 2 * 60_000L

    private fun rad(d: Double) = d * PI / 180
    private fun deg(r: Double) = r * 180 / PI

    private val COMPASS_EN = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")
    private val COMPASS_BG = listOf("север", "североизток", "изток", "югоизток", "юг", "югозапад", "запад", "северозапад")
    private val RELATIVE_EN = listOf("ahead", "ahead on the right", "to the right", "behind on the right", "behind", "behind on the left", "to the left", "ahead on the left")
    private val RELATIVE_BG = listOf("напред", "напред вдясно", "вдясно", "отзад вдясно", "отзад", "отзад вляво", "вляво", "напред вляво")
}
