package com.macedonga.visor.core.skynet

/** Skynet's photo rules for a question about what the wearer sees. Ray-Ban Meta Gen 1 ignores ev73. */
object Photo {
    /** How long ev73 gets before the shutter takes the photo instead. */
    const val EV73_WAIT_MS = 2_500L

    /** How long the shutter's photo, its listing and its Bluetooth preview may take together. */
    const val SHUTTER_WAIT_MS = 7_500L

    /** When to ask for the capture list again if the new photo is not in it yet. */
    const val NUDGE_MS = 2_500L

    /** How long an asked-for preview may take over Bluetooth. */
    const val PREVIEW_MS = 6_000L

    /**
     * The glasses wait about 20 s for an answer (assistant_on_sn.default_processing_timeout_s); speaking needs 4 s
     * and the model at least 6 s of it. The photo gets the rest.
     */
    const val GLASSES_BUDGET_MS = 20_000L - 4_000L - 6_000L

    /** How the photo for a question is got. */
    enum class Route {
        /** The glasses took one themselves: Visor's wait for it, no second photo (it would not fit the time left). */
        GLASSES_PHOTO,
        /** Visor's way: ev73 and the whole wait. Only without a shutter to fall back on. */
        EV73,
        /** ev73 with a short wait, then the shutter. */
        EV73_THEN_SHUTTER,
        /** Straight to the shutter: ev73 already went unanswered on this link. */
        SHUTTER,
    }

    fun route(glassesCaptured: Boolean, ev73Ignored: Boolean, hasShutter: Boolean): Route = when {
        glassesCaptured -> Route.GLASSES_PHOTO
        !hasShutter -> Route.EV73
        ev73Ignored -> Route.SHUTTER
        else -> Route.EV73_THEN_SHUTTER
    }

    /** After ev73 got nothing: the glasses ignore it when they did not even answer ev74. */
    fun ev73Ignored(ev74Answers: Int): Boolean = ev74Answers == 0

    /**
     * Whether a preview id belongs to the photo just taken: not one this phone had or one of a capture listed
     * before the shutter (a listing fetches older previews too).
     */
    fun isNewPreview(id: String, knownBefore: Set<String>): Boolean = id !in knownBefore

    /**
     * Whether a listed capture is the photo the shutter just took for a question: one not listed before the
     * shutter, and a photo (a full still besides its preview), not a video someone started meanwhile.
     */
    fun isTheQuestionPhoto(handle: String, knownBefore: Set<String>, hasStill: Boolean, isVideo: Boolean): Boolean =
        handle !in knownBefore && hasStill && !isVideo

    /** How long to wait for the question's photo to show up in the list, to delete it from the glasses. */
    const val CLEANUP_LIST_MS = 30_000L

    /**
     * The glasses take a photo for the phone (the shutter) only with Meta's Robusta switch on. Skynet keeps it on
     * while the assistant may use the camera, besides Visor's reasons (Developer mode, voice photos, camera apps).
     */
    fun needsSwitch(camera: Boolean, voicePhotos: Boolean): Boolean = camera || voicePhotos

    /** Where the Robusta switch stands, as Skynet last read or wrote it. */
    enum class Switch {
        ON,
        /** The glasses' settings were never read: Skynet reads them once, a minute or two after they connect. */
        NOT_READ,
        /** The glasses send no settings to read (no light report), so the switch cannot be set. */
        UNREADABLE,
        /** Their firmware has no such switch. */
        MISSING,
        /** Read and off: Skynet turns it on shortly after the glasses connect. */
        OFF,
    }

    fun switch(read: Boolean, unreadable: Boolean, present: Boolean, on: Boolean): Switch = when {
        !read -> if (unreadable) Switch.UNREADABLE else Switch.NOT_READ
        !present -> Switch.MISSING
        on -> Switch.ON
        else -> Switch.OFF
    }

    /** Why the shutter cannot take the photo, for the log and for the answer; null when it can. */
    fun whyNoShutter(switch: Switch): String? = when (switch) {
        Switch.ON -> null
        Switch.NOT_READ, Switch.OFF -> "the glasses are still being set up to take photos for the phone; ask again in a minute"
        Switch.UNREADABLE -> "the glasses do not share their settings, so Skynet cannot let them take photos for the phone"
        Switch.MISSING -> "these glasses have no setting that lets them take photos for the phone"
    }
}
