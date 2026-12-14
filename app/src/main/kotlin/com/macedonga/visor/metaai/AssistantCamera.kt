package com.macedonga.visor.metaai

import com.macedonga.visor.core.assistant.AssistantConfigStore
import com.macedonga.visor.core.assistant.CameraAction
import com.macedonga.visor.core.assistant.LiveAiCamera
import com.macedonga.visor.core.assistant.VOICE_PHOTOS_OFF
import com.macedonga.visor.core.connection.CAMERA_VIDEO_STARTED
import com.macedonga.visor.core.connection.GlassesConnection
import com.macedonga.visor.core.connection.Shutter
import com.macedonga.visor.core.connection.VideoKind
import com.macedonga.visor.core.media.GlassesConfig
import com.macedonga.visor.core.media.LivePhase
import com.macedonga.visor.core.media.LiveStream
import com.macedonga.visor.core.media.MediaImport
import com.macedonga.visor.core.session.LinkState
import com.macedonga.visor.core.skynet.NoPhoto
import com.macedonga.visor.core.skynet.Photo
import com.macedonga.visor.outside.ROBUSTA
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/** The glasses' camera for the assistant: the Live AI stream, and the photos and videos asked by voice. */
@Singleton
class AssistantCamera @Inject constructor(
    private val live: LiveStream,
    private val shutter: Shutter,
    private val config: AssistantConfigStore,
    private val glassesConfig: GlassesConfig,
    private val connection: GlassesConnection,
    private val media: MediaImport,
) : LiveAiCamera {

    // A Live view already running is the camera; only a stream Live AI opened is Live AI's to close.
    override fun on() = live.startLiveAi()

    override fun off() {
        if (live.forLiveAi) live.stop()
    }

    override val frames: Flow<Boolean> = live.status.map { it.phase == LivePhase.RUNNING }.distinctUntilChanged()

    /**
     * Skynet: the photo for a question about what the wearer sees, for glasses that ignore ev73 (Gen 1). Taken like
     * "take a photo", then its small JPEG, which the glasses push over Bluetooth on their own or send when asked. No
     * Wi-Fi, one photo. It is then deleted from the glasses and never imported: the diary keeps the JPEG with the
     * question, nothing lands in the gallery. The glasses ignore the shutter unless Meta's Robusta switch is on, which
     * [com.macedonga.visor.outside.DeveloperMode] keeps on while "Use the camera" is.
     */
    suspend fun look(): ByteArray? {
        check(connection.state.value.link == LinkState.READY) { "the glasses are not connected" }
        check(connection.state.value.device?.camera != CAMERA_VIDEO_STARTED) { "the glasses are recording a video" }
        val settings = glassesConfig.state.value
        val switch = Photo.switch(
            read = settings.params.isNotEmpty(), unreadable = settings.unserved,
            present = ROBUSTA in settings.params, on = settings.values[ROBUSTA] == true,
        )
        Photo.whyNoShutter(switch)?.let { error(it) }
        val knownCaptures = media.captures.value.mapTo(HashSet()) { it.handle }
        // A listing can fetch older captures' previews too: only one for no capture known before counts.
        val knownPreviews = media.previews.value.keys + media.captures.value.flatMap { c -> c.assets.map { it.id } }.toSet()
        // Done with the preview: deleting the photo before then could cut its transfer.
        val looked = CompletableDeferred<Unit>()
        return coroutineScope {
            // Watching before the shutter, so a quick photo is not missed.
            val pushed = async(start = CoroutineStart.UNDISPATCHED) {
                media.previews.map { p -> p.entries.firstOrNull { Photo.isNewPreview(it.key, knownPreviews) }?.value }.filterNotNull().first()
            }
            val listed = async(start = CoroutineStart.UNDISPATCHED) {
                media.previewOf(questionPhoto(knownCaptures).first(), Photo.PREVIEW_MS)
            }
            try {
                if (!shutter.photo()) throw NoPhoto(condition())
                // Only for the model to look at: once its preview is here (or the question gave up on it), off the glasses
                // and kept out of every import, whatever happens to the answer.
                cleanup.launch {
                    looked.await()
                    val photo = withTimeoutOrNull(Photo.CLEANUP_LIST_MS) {
                        coroutineScope {
                            val nudge = launch {
                                delay(Photo.NUDGE_MS)
                                media.refresh()
                            }
                            questionPhoto(knownCaptures).first().also { nudge.cancel() }
                        }
                    }
                    if (photo != null) media.discard(photo.handle)
                }
                // The list catches up on its own; nudge it once if it is slow.
                val nudge = launch {
                    delay(Photo.NUDGE_MS)
                    media.refresh()
                }
                val file = select {
                    pushed.onAwait { it }
                    listed.onAwait { it }
                }
                nudge.cancel()
                file?.readBytes()
            } finally {
                pushed.cancel()
                listed.cancel()
                looked.complete(Unit)
            }
        }
    }

    /** Skynet: what the glasses say of themselves now, for the reason of a photo they did not take. */
    private fun condition(): Photo.Condition {
        val device = connection.state.value.device
        return Photo.Condition(
            batteryPercent = device?.battery?.percent?.toInt(),
            charging = device?.battery?.charging,
            worn = device?.worn,
            captureLightOk = device?.led?.privacyLedOk,
            tooHot = device?.thermal?.let { it.throttling || it.health in TOO_HOT },
            freeMb = device?.storage?.freeMb,
        )
    }

    // Outlives the question, so the photo is deleted even when the answer has moved on.
    private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun questionPhoto(knownBefore: Set<String>) = media.captures
        .map { list -> list.firstOrNull { Photo.isTheQuestionPhoto(it.handle, knownBefore, it.still != null, it.isVideo) } }
        .filterNotNull()

    suspend fun act(action: CameraAction): Boolean = when (action) {
        CameraAction.TAKE_PHOTO -> {
            // The switch as the wearer left it, and the glasses told so: a value from before it went off does not count.
            check(config.config.value.voicePhotos) { VOICE_PHOTOS_OFF }
            check(glassesConfig.state.value.values[ROBUSTA] == true) { "the glasses are not set up for voice photos yet; try again in a minute" }
            shutter.photo()
        }
        CameraAction.RECORD_VIDEO, CameraAction.RECORD_HYPERLAPSE -> {
            check(!shutter.recording.first()) { "a video is already recording; stop it before starting another" }
            shutter.video(if (action == CameraAction.RECORD_HYPERLAPSE) VideoKind.HYPERLAPSE else VideoKind.VIDEO)
        }
        CameraAction.STOP_RECORDING -> {
            // Away, or before the glasses said what the camera does, stop() would answer "stopped" unasked.
            val state = connection.state.value
            check(state.link == LinkState.READY) { "the glasses are not connected" }
            check(state.device?.camera != null) { "the glasses have not said whether they are recording" }
            shutter.stop()
        }
    }

    private companion object {
        // The glasses' thermal health from which they stop what heats them.
        val TOO_HOT = setOf("SEVERE", "CRITICAL", "SHUTDOWN")
    }
}
