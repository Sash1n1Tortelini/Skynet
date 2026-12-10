package com.macedonga.visor.core.skynet

import com.macedonga.visor.core.skynet.Photo.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoTest {
    @Test
    fun firstQuestionTriesEv73ThenShutter() {
        assertEquals(Route.EV73_THEN_SHUTTER, Photo.route(glassesCaptured = false, ev73Ignored = false, hasShutter = true))
    }

    @Test
    fun onceIgnoredGoStraightToShutter() {
        assertEquals(Route.SHUTTER, Photo.route(glassesCaptured = false, ev73Ignored = true, hasShutter = true))
    }

    @Test
    fun glassesOwnPhotoIsAwaited() {
        assertEquals(Route.GLASSES_PHOTO, Photo.route(glassesCaptured = true, ev73Ignored = true, hasShutter = true))
    }

    @Test
    fun withoutShutterVisorsWay() {
        assertEquals(Route.EV73, Photo.route(glassesCaptured = false, ev73Ignored = true, hasShutter = false))
    }

    @Test
    fun ev73IgnoredOnlyWithoutEv74() {
        assertTrue(Photo.ev73Ignored(0))
        assertFalse(Photo.ev73Ignored(1))
    }

    @Test
    fun onlyNewPreviewsCount() {
        val known = setOf("old-preview", "old-capture-asset")
        assertTrue(Photo.isNewPreview("fresh", known))
        assertFalse(Photo.isNewPreview("old-preview", known))
        assertFalse(Photo.isNewPreview("old-capture-asset", known))
    }

    @Test
    fun onlyTheNewStillIsTheQuestionPhoto() {
        val known = setOf("taken-yesterday")
        assertTrue(Photo.isTheQuestionPhoto("just-now", known, hasStill = true, isVideo = false))
        assertFalse(Photo.isTheQuestionPhoto("taken-yesterday", known, hasStill = true, isVideo = false))
        // Listed before its full still is: not yet, or its preview could be mistaken for the HEIC.
        assertFalse(Photo.isTheQuestionPhoto("just-now", known, hasStill = false, isVideo = false))
        // A video started meanwhile is never deleted.
        assertFalse(Photo.isTheQuestionPhoto("video-now", known, hasStill = true, isVideo = true))
    }

    @Test
    fun waitsFitTheGlassesBudget() {
        // ev73's short wait plus the shutter leave the model and the voice their time before the glasses give up.
        assertTrue(Photo.EV73_WAIT_MS + Photo.SHUTTER_WAIT_MS <= Photo.GLASSES_BUDGET_MS)
        assertTrue(Photo.PREVIEW_MS < Photo.SHUTTER_WAIT_MS)
    }
}
