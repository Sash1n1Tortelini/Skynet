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
    fun cameraUseKeepsTheSwitchOn() {
        assertTrue(Photo.needsSwitch(camera = true, voicePhotos = false))
        assertTrue(Photo.needsSwitch(camera = false, voicePhotos = true))
        assertFalse(Photo.needsSwitch(camera = false, voicePhotos = false))
    }

    @Test
    fun switchState() {
        assertEquals(Photo.Switch.ON, Photo.switch(read = true, unreadable = false, present = true, on = true))
        assertEquals(Photo.Switch.OFF, Photo.switch(read = true, unreadable = false, present = true, on = false))
        assertEquals(Photo.Switch.MISSING, Photo.switch(read = true, unreadable = false, present = false, on = false))
        assertEquals(Photo.Switch.NOT_READ, Photo.switch(read = false, unreadable = false, present = false, on = false))
        assertEquals(Photo.Switch.UNREADABLE, Photo.switch(read = false, unreadable = true, present = false, on = false))
        // A value saved from an earlier write does not count while the settings themselves were never read.
        assertEquals(Photo.Switch.NOT_READ, Photo.switch(read = false, unreadable = false, present = false, on = true))
        // Settings read before the glasses stopped serving reports still hold.
        assertEquals(Photo.Switch.ON, Photo.switch(read = true, unreadable = true, present = true, on = true))
    }

    @Test
    fun onlyAnOnSwitchLetsTheShutterTry() {
        assertEquals(null, Photo.whyNoShutter(Photo.Switch.ON))
        for (s in Photo.Switch.entries - Photo.Switch.ON) {
            val why = Photo.whyNoShutter(s)
            assertTrue("$s needs a reason", !why.isNullOrBlank())
        }
    }

    @Test
    fun aRefusalNamesWhatTheGlassesReport() {
        val why = Photo.whyNoPhoto(Photo.Condition(batteryPercent = 80, captureLightOk = false, freeMb = 4000), spokeNotice = true)
        assertTrue(why, "capture light" in why)
        assertTrue(why, "said why in their own voice" in why)
        assertTrue(why, "battery" !in why && "storage" !in why)
    }

    @Test
    fun aLowBatteryCountsOnlyOffTheCharger() {
        assertTrue("battery is low (7%)" in Photo.whyNoPhoto(Photo.Condition(batteryPercent = 7, charging = false), spokeNotice = false))
        assertTrue("battery" !in Photo.whyNoPhoto(Photo.Condition(batteryPercent = 7, charging = true), spokeNotice = false))
    }

    @Test
    fun fullStorageIsNamedWithWhatIsLeft() {
        assertTrue("storage is nearly full (12 MB free)" in Photo.whyNoPhoto(Photo.Condition(freeMb = 12), spokeNotice = false))
    }

    @Test
    fun aSpokenNoticeWithNothingElseAsksTheWearerToListen() {
        // 14 Dec: the glasses played voicenotif_92281129 a second after the shutter and took no photo.
        val why = Photo.whyNoPhoto(Photo.Condition(batteryPercent = 64, charging = false, captureLightOk = true, tooHot = false, freeMb = 20_000), spokeNotice = true)
        assertTrue(why, "refused" in why && "listen for what they say" in why)
        assertTrue(Photo.isSpokenNotice("voicenotif_92281129"))
        assertFalse(Photo.isSpokenNotice("3c209503-5c9d-4c5d-9112-bfbd17655a8c"))
    }

    @Test
    fun silenceWithNothingKnownPointsToARestart() {
        val why = Photo.whyNoPhoto(Photo.Condition(), spokeNotice = false)
        assertTrue(why, "did not answer" in why && "restarting" in why)
        assertEquals("nothing known", Photo.Condition().line())
    }

    @Test
    fun theLogLineSaysOnlyWhatIsKnown() {
        assertEquals("battery 64% and charging, worn, 20000 MB free", Photo.Condition(batteryPercent = 64, charging = true, worn = true, freeMb = 20_000).line())
    }

    @Test
    fun waitsFitTheGlassesBudget() {
        // ev73's short wait plus the shutter leave the model and the voice their time before the glasses give up.
        assertTrue(Photo.EV73_WAIT_MS + Photo.SHUTTER_WAIT_MS <= Photo.GLASSES_BUDGET_MS)
        assertTrue(Photo.PREVIEW_MS < Photo.SHUTTER_WAIT_MS)
    }
}
