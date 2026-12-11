package com.macedonga.visor.core.skynet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LooksTest {

    @Test fun threeLandscapeFramesFitSideBySide() {
        val s = Looks.strip(List(3) { 1440 to 1080 }, 1568)
        assertTrue(s.width <= 1568)
        assertEquals(3, s.frames.size)
        assertEquals(0, s.frames[0].x)
        assertEquals(s.frames[0].width + Looks.GAP, s.frames[1].x)
        assertEquals(s.frames[2].x + s.frames[2].width, s.width)
        // 4:3 kept.
        assertEquals(s.frames[0].width * 3 / 4, s.height, 1)
    }

    @Test fun portraitFramesToo() {
        val s = Looks.strip(List(3) { 1080 to 1440 }, 1568)
        assertTrue(s.width <= 1568 && s.height <= 1568)
        assertEquals(s.frames[0].width * 4 / 3, s.height, 2)
    }

    @Test fun smallFramesAreNotEnlarged() {
        val s = Looks.strip(listOf(320 to 240, 320 to 240), 1568)
        assertEquals(240, s.height)
        assertEquals(320 + Looks.GAP + 320, s.width)
    }

    @Test fun framesOfDifferentSizesShareTheSmallestHeight() {
        val s = Looks.strip(listOf(640 to 480, 1280 to 960), 4000)
        assertEquals(480, s.height)
        assertEquals(listOf(640, 640), s.frames.map { it.width })
    }

    @Test fun oneTallFrameKeepsWithinTheLimit() {
        val s = Looks.strip(listOf(1000 to 3000), 1568)
        assertEquals(1568, s.height)
        assertEquals(522, s.frames[0].width)
    }

    private fun assertEquals(expected: Int, actual: Int, delta: Int) =
        assertTrue("expected $expected ± $delta, got $actual", kotlin.math.abs(expected - actual) <= delta)
}
