package com.macedonga.visor.core.skynet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogFoldTest {
    private val reaching = "Link: reaching the glasses [CONNECTING]"
    private val warning = "Warning: the glasses did not answer"
    private val lost = "Link: lost them, trying again [LOST]"
    private val reason = "Reason: the glasses did not answer"
    private val failed = "Connect failed: nothing answered: asleep, in the case or out of range [NO_ANSWER]"
    private val verdict = "Verdict: nothing answered, so nothing is known about the key [LINK_DOWN]"
    private val aTry = listOf(reaching, warning, lost, reason, failed, verdict)

    @Test
    fun aNightOfTriesFoldsToAFewLines() {
        val fold = RetryFold()
        // The link drops, then every try fails the same way.
        val kept = mutableListOf<String>()
        var count: String? = null
        fun feed(line: String, time: String) {
            when (val out = fold.take(line, time)) {
                RetryFold.Line.Keep -> kept += line
                RetryFold.Line.Skip -> Unit
                is RetryFold.Line.Count -> count = out.text
            }
        }
        listOf(lost, reason, warning, verdict).forEach { feed(it, "03:08") }
        aTry.forEach { feed(it, "03:16") }
        repeat(165) { n -> aTry.forEach { feed(it, if (n == 164) "08:50" else "04:00") } }
        // The drop and the first failed try are there, up to its failure; nothing of the 165 after is.
        assertEquals(listOf(lost, reason, warning, verdict) + aTry.dropLast(1), kept)
        assertEquals("Link: still no answer: 165 more tries went the same way, from 04:00 to 08:50", count)
    }

    @Test
    fun oneMoreTryIsCountedInTheSingular() {
        val fold = RetryFold()
        aTry.forEach { fold.take(it, "03:16") }
        val out = aTry.map { fold.take(it, "03:17") }
        assertEquals(RetryFold.Line.Count("Link: still no answer: 1 more try went the same way, from 03:17 to 03:17"), out[4])
        assertEquals(5, out.count { it == RetryFold.Line.Skip })
    }

    @Test
    fun aDifferentFailureIsNews() {
        val fold = RetryFold()
        repeat(3) { aTry.forEach { fold.take(it, "03:16") } }
        assertEquals(RetryFold.Line.Keep, fold.take("Connect failed: the glasses refused the key [REFUSED]", "03:20"))
    }

    @Test
    fun anythingElseInTheLogEndsTheRun() {
        val fold = RetryFold()
        repeat(3) { aTry.forEach { fold.take(it, "03:16") } }
        // The glasses answer: the handshake, then their messages.
        assertEquals(RetryFold.Line.Keep, fold.take("Link: ready [READY]", "09:00"))
        assertEquals(RetryFold.Line.Keep, fold.take("Link handshake: 412 ms", "09:00"))
        assertEquals(RetryFold.Line.Keep, fold.take("Message from service 4, type 0, 4 bytes", "09:00"))
        // The next loss and its first failed try are logged whole again, and the count starts over.
        assertTrue(aTry.all { fold.take(it, "12:00") == RetryFold.Line.Keep })
        val again = aTry.map { fold.take(it, "12:01") }
        assertEquals(RetryFold.Line.Count("Link: still no answer: 1 more try went the same way, from 12:01 to 12:01"), again[4])
    }

    @Test
    fun aConnectedLinkFoldsNothingAway() {
        val fold = RetryFold()
        // No try has failed: the same warning twice is two warnings.
        assertEquals(RetryFold.Line.Keep, fold.take("Warning: the photo did not arrive", "10:00"))
        assertEquals(RetryFold.Line.Keep, fold.take("Warning: the photo did not arrive", "10:01"))
    }

    @Test
    fun theChargeIsNotedEveryFivePointsWithItsRate() {
        val trail = ChargeTrail()
        val start = 1_000_000_000L
        assertNull(trail.note(95, false, start))
        assertNull(trail.note(93, false, start + 20 * 60_000))
        // 13 December: 95% to 87% in 80 minutes, 6 points an hour.
        assertEquals("Battery: 87%, down 8 points in 1 h 20 min (6 an hour)", trail.note(87, false, start + 80 * 60_000))
        assertNull(trail.note(86, false, start + 90 * 60_000))
    }

    @Test
    fun aDrainLikeACallsShowsAsOne() {
        val trail = ChargeTrail()
        assertNull(trail.note(100, false, 0))
        assertEquals("Battery: 95%, down 5 points in 11 min (27 an hour)", trail.note(95, false, 11 * 60_000))
    }

    @Test
    fun chargingAndTimeAwayAreTold() {
        val trail = ChargeTrail()
        assertNull(trail.note(82, true, 0))
        assertEquals("Battery: 87%, up 5 points in 5 min, charging", trail.note(87, true, 5 * 60_000))
        // Back after a night away: the first reading says what it cost.
        assertEquals("Battery: 12%, down 75 points in 9 h 30 min (8 an hour)", trail.note(12, false, 575 * 60_000))
        assertEquals("Battery: 7%, down 5 points in under a minute", trail.note(7, false, 575 * 60_000 + 20_000))
    }
}
