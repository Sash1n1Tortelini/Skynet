package com.macedonga.visor.core.skynet

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Skynet: keeps tries to reach glasses that do not answer from filling the event log. A night of them is six lines
 * every few minutes, all alike, and the log holds a fixed number of lines: by morning they had pushed out all of the
 * evening before. A run's first failed tries are logged as they are; after that a line the run has had already is
 * left out, and one line counts the tries instead.
 */
class RetryFold {
    sealed class Line {
        /** Log it as it is. */
        object Keep : Line()

        /** Leave it out. */
        object Skip : Line()

        /** Leave it out; [text] counts the tries so far and takes the place of the count before it. */
        data class Count(val text: String) : Line()
    }

    private val seen = HashSet<String>()
    private var failed = false
    private var tries = 0
    private var since = ""

    /** What to do with [line], written at [time] as the wearer reads a clock. */
    @Synchronized
    fun take(line: String, time: String): Line {
        // Anything else in the log means something happened: the next try is news again.
        if (TAGS.none { line.startsWith(it) }) {
            seen.clear()
            failed = false
            tries = 0
            return Line.Keep
        }
        val isTry = line.startsWith(TRY)
        if (seen.add(line)) {
            if (isTry) failed = true
            return Line.Keep
        }
        // Until a try has failed in this run, a line again is not yet a repeat of one.
        if (!failed) return Line.Keep
        if (!isTry) return Line.Skip
        if (tries++ == 0) since = time
        return Line.Count(COUNT + "$tries more ${if (tries == 1) "try" else "tries"} went the same way, from $since to $time")
    }

    companion object {
        /** What a try to reach the glasses writes in the log. */
        val TAGS = listOf("Link: ", "Reason: ", "Warning: ", "Connect failed: ", "Verdict: ")

        /** The line a failed try is counted by. */
        const val TRY = "Connect failed: "

        /** How the counting line starts: the log finds the count before it by this. */
        const val COUNT = "Link: still no answer: "
    }
}

/**
 * Skynet: the glasses' charge for the event log, a line each time it has moved [step] points, with how fast it went.
 * The log otherwise gives the charge only when the glasses connect or a charger changes, which says nothing of where
 * a battery went. The last reading is kept while they are away, so the first line after says what the time away cost.
 */
class ChargeTrail(private val step: Int = 5) {
    private var percent = -1
    private var at = 0L

    /** The line for a charge of [now] percent read at [atMs], or null while it has moved less than the step. */
    @Synchronized
    fun note(now: Int, charging: Boolean, atMs: Long): String? {
        if (percent < 0) {
            percent = now
            at = atMs
            return null
        }
        val moved = now - percent
        if (abs(moved) < step) return null
        val minutes = (atMs - at) / 60_000
        val rate = if (moved < 0 && minutes > 0) " (${(-moved * 60.0 / minutes).roundToInt()} an hour)" else ""
        val line = "Battery: $now%, ${if (moved < 0) "down ${-moved}" else "up $moved"} points in ${span(minutes)}$rate" +
            if (charging) ", charging" else ""
        percent = now
        at = atMs
        return line
    }

    private fun span(minutes: Long): String = when {
        minutes < 1 -> "under a minute"
        minutes < 60 -> "$minutes min"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
}
